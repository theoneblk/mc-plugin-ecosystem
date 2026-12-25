package dev.example.ecosystem.service;

import dev.example.ecosystem.domain.BlockPos;
import dev.example.ecosystem.domain.Contribution;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.ResourceParams;
import dev.example.ecosystem.storage.ExtraData;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What each player harvested and restored, and who planted which sapling, so
 * a tree is credited to them when it grows. Bukkit-free, main thread only.
 */
public final class ContributionService {

    /** One line of the leaderboard. */
    public record Standing(UUID player, double points) {
    }

    private final Map<UUID, Map<ResourceKind, Contribution>> totals = new HashMap<>();
    private final Map<BlockPos, UUID> saplings = new HashMap<>();

    private final Set<Map.Entry<UUID, ResourceKind>> dirtyTotals = new HashSet<>();
    private final Set<BlockPos> dirtySaplings = new HashSet<>();

    public void restore(ExtraData data) {
        data.contributions().forEach(row -> totals
                .computeIfAbsent(row.player(), k -> new EnumMap<>(ResourceKind.class))
                .put(row.kind(), row.total()));
        data.saplings().forEach(row -> saplings.put(row.pos(), row.planter()));
    }

    public void harvested(UUID player, ResourceKind kind, double units) {
        add(player, kind, units, 0);
    }

    public void restored(UUID player, ResourceKind kind, double units) {
        add(player, kind, 0, units);
    }

    /** Undoes earlier credit, because the repair did not last. */
    public void takenBack(UUID player, ResourceKind kind, double units) {
        totals.computeIfAbsent(player, k -> new EnumMap<>(ResourceKind.class))
                .merge(kind, new Contribution(0, -units),
                        (old, less) -> old.plus(0, less.restored()));
        dirtyTotals.add(Map.entry(player, kind));
    }

    private void add(UUID player, ResourceKind kind, double harvested, double restored) {
        if (harvested <= 0 && restored <= 0) {
            return;
        }
        totals.computeIfAbsent(player, k -> new EnumMap<>(ResourceKind.class))
                .merge(kind, new Contribution(harvested, restored),
                        (old, more) -> old.plus(more.harvested(), more.restored()));
        dirtyTotals.add(Map.entry(player, kind));
    }

    public Contribution total(UUID player, ResourceKind kind) {
        return totals.getOrDefault(player, Map.of()).getOrDefault(kind, Contribution.NONE);
    }

    /** Net restoration over the resources in {@code params}. */
    public double points(UUID player, Map<ResourceKind, ResourceParams> params) {
        double points = 0;
        for (Map.Entry<ResourceKind, ResourceParams> entry : params.entrySet()) {
            points += total(player, entry.getKey()).points(entry.getValue());
        }
        return points;
    }

    /** Players who restored more than they harvested, best first. */
    public List<Standing> top(Map<ResourceKind, ResourceParams> params, int limit) {
        List<Standing> out = new ArrayList<>();
        for (UUID player : totals.keySet()) {
            double points = points(player, params);
            if (points > 0) {
                out.add(new Standing(player, points));
            }
        }
        out.sort(Comparator.comparingDouble(Standing::points).reversed());
        return out.size() <= limit ? out : List.copyOf(out.subList(0, limit));
    }

    public void saplingPlanted(BlockPos pos, UUID planter) {
        saplings.put(pos, planter);
        dirtySaplings.add(pos);
    }

    /**
     * Forgets the saplings at {@code positions}, because they were broken or
     * became a tree. Returns who planted one of them, or null.
     */
    public UUID takeSaplings(Collection<BlockPos> positions) {
        UUID planter = null;
        for (BlockPos pos : positions) {
            UUID found = saplings.remove(pos);
            if (found != null) {
                dirtySaplings.add(pos);
                planter = planter == null ? found : planter;
            }
        }
        return planter;
    }

    public void drain(ExtraData into) {
        dirtyTotals.forEach(id -> into.contributions().add(new ExtraData.PlayerTotal(
                id.getKey(), id.getValue(), total(id.getKey(), id.getValue()))));
        dirtySaplings.forEach(pos -> into.saplings().add(
                new ExtraData.Sapling(pos, saplings.get(pos))));
        dirtyTotals.clear();
        dirtySaplings.clear();
    }

    /** Current values are saved next time, so only what changed matters here. */
    public void requeue(ExtraData failed) {
        failed.contributions().forEach(row ->
                dirtyTotals.add(Map.entry(row.player(), row.kind())));
        failed.saplings().forEach(row -> dirtySaplings.add(row.pos()));
    }
}
