package dev.example.ecosystem.storage;

import dev.example.ecosystem.domain.BlockPos;
import dev.example.ecosystem.domain.ChunkRef;
import dev.example.ecosystem.domain.Contribution;
import dev.example.ecosystem.domain.Habitat;
import dev.example.ecosystem.domain.OreState;
import dev.example.ecosystem.domain.OreType;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.ResourceSample;
import dev.example.ecosystem.domain.ResourceState;
import dev.example.worldcore.api.BiomeGroup;
import dev.example.worldcore.api.Database;
import dev.example.worldcore.api.StorageException;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * File-backed H2 storage using a single connection.
 *
 * <p>A single connection is deliberate: all writes come from one storage
 * thread, so a pool would add lifecycle complexity without benefit. Methods are
 * synchronized so startup and shutdown calls cannot overlap a running batch.
 */
public final class H2EcosystemRepository implements EcosystemRepository {

    private static final String UPSERT_STATE =
            "MERGE INTO region_resource "
                    + "(world, rx, rz, resource, quantity, recent_consumption, total_consumed, "
                    + "last_sim) "
                    + "KEY (world, rx, rz, resource) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

    private static final String UPSERT_SAMPLE =
            "MERGE INTO resource_sample "
                    + "(world, rx, rz, resource, ts, quantity, capacity) "
                    + "KEY (world, rx, rz, resource, ts) VALUES (?, ?, ?, ?, ?, ?, ?)";

    private final Database database;

    /** @param databasePath path without extension; H2 appends {@code .mv.db} */
    public H2EcosystemRepository(Path databasePath) throws StorageException {
        try {
            database = Database.open(databasePath, Schema.TABLES);
        } catch (SQLException e) {
            throw new StorageException("Could not open the database: " + e.getMessage(), e);
        }
    }

    @Override
    public synchronized int pinRegionSize(int configured) throws StorageException {
        try {
            int[] stored = {0};
            each("SELECT chunks FROM region_size", rs -> stored[0] = rs.getInt(1));
            if (stored[0] == configured || stored[0] > 0 && hasRegions()) {
                return stored[0];
            }
            run("DELETE FROM region_size");
            run("INSERT INTO region_size (chunks) VALUES (?)", configured);
            return configured;
        } catch (SQLException e) {
            throw new StorageException("Could not read the stored region size", e);
        }
    }

    private boolean hasRegions() throws SQLException {
        boolean[] found = {false};
        for (String table : List.of(
                "region_resource", "ore_state", "habitat", "reserve", "objective")) {
            each("SELECT 1 FROM " + table + " LIMIT 1", rs -> found[0] = true);
        }
        return found[0];
    }

    @Override
    public synchronized LoadedData loadAll(long sampleCutoff) throws StorageException {
        List<StoredResource> states = new ArrayList<>();
        List<StoredSample> samples = new ArrayList<>();
        try {
            try (PreparedStatement ps = database.connection().prepareStatement(
                    "SELECT world, rx, rz, resource, quantity, recent_consumption, "
                            + "total_consumed, last_sim FROM region_resource");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ResourceKind kind = ResourceKind.fromId(rs.getString(4)).orElse(null);
                    if (kind == null) {
                        continue; // resource no longer supported; keep the row, ignore it
                    }
                    states.add(new StoredResource(
                            key(rs),
                            kind,
                            new ResourceState(rs.getDouble(5), rs.getDouble(6),
                                    rs.getDouble(7), rs.getLong(8))));
                }
            }
            try (PreparedStatement ps = database.connection().prepareStatement(
                    "SELECT world, rx, rz, resource, ts, quantity, capacity "
                            + "FROM resource_sample WHERE ts >= ? ORDER BY ts")) {
                ps.setLong(1, sampleCutoff);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        ResourceKind kind = ResourceKind.fromId(rs.getString(4)).orElse(null);
                        if (kind == null) {
                            continue;
                        }
                        samples.add(new StoredSample(
                                key(rs),
                                kind,
                                new ResourceSample(rs.getLong(5), rs.getDouble(6), rs.getDouble(7))));
                    }
                }
            }
        } catch (SQLException | IllegalArgumentException e) {
            throw new StorageException("Could not read ecosystem data", e);
        }
        return new LoadedData(states, samples);
    }

    @Override
    public synchronized void write(PendingWrites writes) throws StorageException {
        try {
            database.inTransaction(connection -> {
                try (PreparedStatement ps = database.connection().prepareStatement(UPSERT_STATE)) {
                    for (StoredResource row : writes.states()) {
                        bindKey(ps, row.key(), row.kind());
                        ps.setDouble(5, row.state().quantity());
                        ps.setDouble(6, row.state().recentConsumption());
                        ps.setDouble(7, row.state().totalConsumed());
                        ps.setLong(8, row.state().lastSimMillis());
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                try (PreparedStatement ps = database.connection().prepareStatement(UPSERT_SAMPLE)) {
                    for (StoredSample row : writes.samples()) {
                        bindKey(ps, row.key(), row.kind());
                        ps.setLong(5, row.sample().timestamp());
                        ps.setDouble(6, row.sample().quantity());
                        ps.setDouble(7, row.sample().capacity());
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                try (PreparedStatement ps = database.connection().prepareStatement(
                        "DELETE FROM resource_sample WHERE ts < ?")) {
                    ps.setLong(1, writes.pruneBefore());
                    ps.executeUpdate();
                }
                writeExtra(writes.extra());
            });
        } catch (SQLException | RuntimeException e) {
            throw new StorageException("Could not write ecosystem data", e);
        }
    }

    @Override
    public synchronized ExtraData loadExtra() throws StorageException {
        ExtraData data = ExtraData.empty();
        try {
            each("SELECT world, rx, rz, ore, original, remaining, used, pending, regen_at FROM ore_state",
                    rs -> {
                        OreType ore = OreType.fromId(rs.getString(4)).orElse(null);
                        if (ore != null) {
                            data.ores().add(new ExtraData.Ore(key(rs), ore, new OreState(
                                    rs.getInt(5), rs.getInt(6), rs.getInt(7), rs.getInt(8),
                                    rs.getLong(9))));
                        }
                    });
            each("SELECT world, cx, cz FROM ore_chunk", rs -> data.chunks().add(new ChunkRef(
                    UUID.fromString(rs.getString(1)), rs.getInt(2), rs.getInt(3))));
            each("SELECT world, x, y, z FROM placed_block", rs -> data.placed().add(
                    new ExtraData.Placed(new BlockPos(UUID.fromString(rs.getString(1)),
                            rs.getInt(2), rs.getInt(3), rs.getInt(4)), true)));
            each("SELECT world, x, y, z, ore, host FROM ore_mined_spot", rs -> {
                OreType ore = OreType.fromId(rs.getString(5)).orElse(null);
                if (ore != null) {
                    data.minedSpots().add(new ExtraData.MinedSpot(new BlockPos(
                            UUID.fromString(rs.getString(1)), rs.getInt(2), rs.getInt(3),
                            rs.getInt(4)), ore, rs.getString(6), true));
                }
            });
            each("SELECT world, rx, rz, biome, water FROM habitat", rs -> data.habitats().add(
                    new ExtraData.HabitatRow(key(rs), new Habitat(
                            BiomeGroup.valueOf(rs.getString(4)), rs.getDouble(5)))));
            each("SELECT world, rx, rz FROM reserve", rs -> data.reserves().add(
                    new ExtraData.Reserve(key(rs), true)));
            each("SELECT world, rx, rz, resource, target, armed, paid_at, automatic "
                    + "FROM objective", rs -> {
                ResourceKind kind = ResourceKind.fromId(rs.getString(4)).orElse(null);
                if (kind != null) {
                    data.objectives().add(new ExtraData.Objective(key(rs), kind,
                            rs.getDouble(5), rs.getBoolean(6), rs.getLong(7), rs.getBoolean(8)));
                }
            });
            each("SELECT world, x, y, z FROM bare_ground", rs -> data.bareGround().add(
                    new ExtraData.BareGround(new BlockPos(UUID.fromString(rs.getString(1)),
                            rs.getInt(2), rs.getInt(3), rs.getInt(4)), true)));
            each("SELECT player, resource, harvested, restored FROM player_total", rs -> {
                ResourceKind kind = ResourceKind.fromId(rs.getString(2)).orElse(null);
                if (kind != null) {
                    data.contributions().add(new ExtraData.PlayerTotal(
                            UUID.fromString(rs.getString(1)), kind,
                            new Contribution(rs.getDouble(3), rs.getDouble(4))));
                }
            });
            each("SELECT world, rx, rz, resource, player, units FROM goal_help", rs -> {
                ResourceKind kind = ResourceKind.fromId(rs.getString(4)).orElse(null);
                if (kind != null) {
                    data.goalHelp().add(new ExtraData.GoalHelp(key(rs), kind,
                            UUID.fromString(rs.getString(5)), rs.getDouble(6)));
                }
            });
            each("SELECT player, resource, amount FROM owed_reward", rs -> {
                ResourceKind kind = ResourceKind.fromId(rs.getString(2)).orElse(null);
                if (kind != null) {
                    data.owedRewards().add(new ExtraData.OwedReward(
                            UUID.fromString(rs.getString(1)), kind, rs.getInt(3)));
                }
            });
            each("SELECT world, rx, rz, resource, started_at, used FROM daily_limit", rs -> {
                ResourceKind kind = ResourceKind.fromId(rs.getString(4)).orElse(null);
                if (kind != null) {
                    data.dailyLimits().add(new ExtraData.DailyLimit(
                            key(rs), kind, rs.getLong(5), rs.getInt(6)));
                }
            });
            each("SELECT world, x, y, z, player FROM planted_sapling", rs -> data.saplings().add(
                    new ExtraData.Sapling(new BlockPos(UUID.fromString(rs.getString(1)),
                            rs.getInt(2), rs.getInt(3), rs.getInt(4)),
                            UUID.fromString(rs.getString(5)))));
        } catch (SQLException | IllegalArgumentException e) {
            throw new StorageException("Could not read ecosystem data", e);
        }
        return data;
    }

    private interface Row {
        void read(ResultSet rs) throws SQLException;
    }

    private void each(String sql, Row row) throws SQLException {
        try (PreparedStatement ps = database.connection().prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                row.read(rs);
            }
        }
    }

    private void run(String sql, Object... values) throws SQLException {
        try (PreparedStatement ps = database.connection().prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                ps.setObject(i + 1, values[i]);
            }
            ps.executeUpdate();
        }
    }

    private void writeExtra(ExtraData data) throws SQLException {
        for (ExtraData.Ore r : data.ores()) {
            OreState s = r.state();
            run("MERGE INTO ore_state KEY (world, rx, rz, ore) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    r.region().world().toString(), r.region().rx(), r.region().rz(), r.ore().id(),
                    s.original(), s.remaining(), s.used(), s.pending(), s.regenAt());
        }
        for (ChunkRef c : data.chunks()) {
            run("MERGE INTO ore_chunk KEY (world, cx, cz) VALUES (?, ?, ?)",
                    c.world().toString(), c.cx(), c.cz());
        }
        for (ExtraData.Placed p : data.placed()) {
            BlockPos b = p.pos();
            run(p.present()
                            ? "MERGE INTO placed_block KEY (world, x, y, z) VALUES (?, ?, ?, ?)"
                            : "DELETE FROM placed_block WHERE world = ? AND x = ? AND y = ? AND z = ?",
                    b.world().toString(), b.x(), b.y(), b.z());
        }
        for (ExtraData.MinedSpot m : data.minedSpots()) {
            BlockPos b = m.pos();
            if (m.present()) {
                run("MERGE INTO ore_mined_spot KEY (world, x, y, z) VALUES (?, ?, ?, ?, ?, ?)",
                        b.world().toString(), b.x(), b.y(), b.z(), m.ore().id(), m.host());
            } else {
                run("DELETE FROM ore_mined_spot WHERE world = ? AND x = ? AND y = ? AND z = ?",
                        b.world().toString(), b.x(), b.y(), b.z());
            }
        }
        for (ExtraData.BareGround g : data.bareGround()) {
            BlockPos b = g.pos();
            run(g.present()
                            ? "MERGE INTO bare_ground KEY (world, x, y, z) VALUES (?, ?, ?, ?)"
                            : "DELETE FROM bare_ground WHERE world = ? AND x = ? AND y = ? AND z = ?",
                    b.world().toString(), b.x(), b.y(), b.z());
        }
        for (ExtraData.HabitatRow h : data.habitats()) {
            run("MERGE INTO habitat KEY (world, rx, rz) VALUES (?, ?, ?, ?, ?)",
                    h.region().world().toString(), h.region().rx(), h.region().rz(),
                    h.habitat().biome().name(), h.habitat().water());
        }
        for (ExtraData.Reserve r : data.reserves()) {
            run(r.present()
                            ? "MERGE INTO reserve KEY (world, rx, rz) VALUES (?, ?, ?)"
                            : "DELETE FROM reserve WHERE world = ? AND rx = ? AND rz = ?",
                    r.region().world().toString(), r.region().rx(), r.region().rz());
        }
        for (ExtraData.Objective o : data.objectives()) {
            String world = o.region().world().toString();
            if (o.target() == null) {
                run("DELETE FROM objective WHERE world = ? AND rx = ? AND rz = ? AND resource = ?",
                        world, o.region().rx(), o.region().rz(), o.kind().id());
            } else {
                run("MERGE INTO objective (world, rx, rz, resource, target, armed, paid_at, "
                                + "automatic) KEY (world, rx, rz, resource) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                        world, o.region().rx(), o.region().rz(), o.kind().id(), o.target(),
                        o.armed(), o.paidAt(), o.automatic());
            }
        }
        for (ExtraData.GoalHelp h : data.goalHelp()) {
            String world = h.region().world().toString();
            if (h.units() == null) {
                run("DELETE FROM goal_help WHERE world = ? AND rx = ? AND rz = ? "
                                + "AND resource = ? AND player = ?",
                        world, h.region().rx(), h.region().rz(), h.kind().id(),
                        h.player().toString());
            } else {
                run("MERGE INTO goal_help KEY (world, rx, rz, resource, player) "
                                + "VALUES (?, ?, ?, ?, ?, ?)",
                        world, h.region().rx(), h.region().rz(), h.kind().id(),
                        h.player().toString(), h.units());
            }
        }
        for (ExtraData.OwedReward o : data.owedRewards()) {
            if (o.count() == 0) {
                run("DELETE FROM owed_reward WHERE player = ? AND resource = ?",
                        o.player().toString(), o.kind().id());
            } else {
                run("MERGE INTO owed_reward KEY (player, resource) VALUES (?, ?, ?)",
                        o.player().toString(), o.kind().id(), o.count());
            }
        }
        for (ExtraData.DailyLimit d : data.dailyLimits()) {
            String world = d.region().world().toString();
            if (d.used() == 0) {
                run("DELETE FROM daily_limit WHERE world = ? AND rx = ? AND rz = ? AND resource = ?",
                        world, d.region().rx(), d.region().rz(), d.kind().id());
            } else {
                run("MERGE INTO daily_limit KEY (world, rx, rz, resource) VALUES (?, ?, ?, ?, ?, ?)",
                        world, d.region().rx(), d.region().rz(), d.kind().id(),
                        d.start(), d.used());
            }
        }
        for (ExtraData.PlayerTotal t : data.contributions()) {
            run("MERGE INTO player_total KEY (player, resource) VALUES (?, ?, ?, ?)",
                    t.player().toString(), t.kind().id(),
                    t.total().harvested(), t.total().restored());
        }
        for (ExtraData.Sapling s : data.saplings()) {
            BlockPos b = s.pos();
            if (s.planter() == null) {
                run("DELETE FROM planted_sapling WHERE world = ? AND x = ? AND y = ? AND z = ?",
                        b.world().toString(), b.x(), b.y(), b.z());
            } else {
                run("MERGE INTO planted_sapling KEY (world, x, y, z) VALUES (?, ?, ?, ?, ?)",
                        b.world().toString(), b.x(), b.y(), b.z(), s.planter().toString());
            }
        }
    }

    @Override
    public void backUpTo(Path file) throws StorageException {
        try {
            database.backUpTo(file);
        } catch (SQLException e) {
            throw new StorageException("Could not back up to " + file + ": " + e.getMessage(), e);
        }
    }

    @Override
    public synchronized void close() {
        try {
            database.close();
        } catch (SQLException ignored) {
            // best effort
        }
    }

    private static void bindKey(PreparedStatement ps, RegionKey key, ResourceKind kind)
            throws SQLException {
        ps.setString(1, key.world().toString());
        ps.setInt(2, key.rx());
        ps.setInt(3, key.rz());
        ps.setString(4, kind.id());
    }

    private static RegionKey key(ResultSet rs) throws SQLException {
        return new RegionKey(UUID.fromString(rs.getString(1)), rs.getInt(2), rs.getInt(3));
    }
}
