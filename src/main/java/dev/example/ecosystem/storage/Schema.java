package dev.example.ecosystem.storage;

import java.util.List;

/** The tables of this plugin's database. */
final class Schema {

    static final List<String> TABLES = List.of(
            "CREATE TABLE IF NOT EXISTS region_resource (world VARCHAR(36) NOT NULL, "
                    + "rx INT NOT NULL, rz INT NOT NULL, resource VARCHAR(32) NOT NULL, "
                    + "quantity DOUBLE PRECISION NOT NULL, recent_consumption DOUBLE PRECISION NOT NULL, "
                    + "total_consumed DOUBLE PRECISION NOT NULL, last_sim BIGINT NOT NULL, "
                    + "PRIMARY KEY (world, rx, rz, resource))",
            "CREATE TABLE IF NOT EXISTS resource_sample (world VARCHAR(36) NOT NULL, "
                    + "rx INT NOT NULL, rz INT NOT NULL, resource VARCHAR(32) NOT NULL, ts BIGINT NOT NULL, "
                    + "quantity DOUBLE PRECISION NOT NULL, capacity DOUBLE PRECISION NOT NULL, "
                    + "PRIMARY KEY (world, rx, rz, resource, ts))",
            "CREATE INDEX IF NOT EXISTS idx_sample_ts ON resource_sample (ts)",
            "CREATE TABLE IF NOT EXISTS ore_state (world VARCHAR(36) NOT NULL, rx INT NOT NULL, "
                    + "rz INT NOT NULL, ore VARCHAR(32) NOT NULL, original INT NOT NULL, "
                    + "remaining INT NOT NULL, used INT NOT NULL, pending INT NOT NULL, "
                    + "regen_at BIGINT NOT NULL, PRIMARY KEY (world, rx, rz, ore))",
            "CREATE TABLE IF NOT EXISTS ore_chunk (world VARCHAR(36) NOT NULL, cx INT NOT NULL, "
                    + "cz INT NOT NULL, PRIMARY KEY (world, cx, cz))",
            "CREATE TABLE IF NOT EXISTS placed_block (world VARCHAR(36) NOT NULL, x INT NOT NULL, "
                    + "y INT NOT NULL, z INT NOT NULL, PRIMARY KEY (world, x, y, z))",
            // host is the rock around the ore, which is gone by the time the ore is placed back
            "CREATE TABLE IF NOT EXISTS ore_mined_spot (world VARCHAR(36) NOT NULL, x INT NOT NULL, "
                    + "y INT NOT NULL, z INT NOT NULL, ore VARCHAR(32) NOT NULL, "
                    + "host VARCHAR(16) DEFAULT 'STONE' NOT NULL, PRIMARY KEY (world, x, y, z))",
            "CREATE TABLE IF NOT EXISTS habitat (world VARCHAR(36) NOT NULL, rx INT NOT NULL, "
                    + "rz INT NOT NULL, biome VARCHAR(16) NOT NULL, water DOUBLE PRECISION NOT NULL, "
                    + "PRIMARY KEY (world, rx, rz))",
            "CREATE TABLE IF NOT EXISTS reserve (world VARCHAR(36) NOT NULL, rx INT NOT NULL, "
                    + "rz INT NOT NULL, PRIMARY KEY (world, rx, rz))",
            "CREATE TABLE IF NOT EXISTS objective (world VARCHAR(36) NOT NULL, rx INT NOT NULL, "
                    + "rz INT NOT NULL, resource VARCHAR(32) NOT NULL, target DOUBLE PRECISION NOT NULL, "
                    + "armed BOOLEAN DEFAULT FALSE NOT NULL, paid_at BIGINT DEFAULT 0 NOT NULL, "
                    + "automatic BOOLEAN DEFAULT FALSE NOT NULL, PRIMARY KEY (world, rx, rz, resource))",
            // grass turned to coarse dirt, so it can be turned back
            "CREATE TABLE IF NOT EXISTS bare_ground (world VARCHAR(36) NOT NULL, x INT NOT NULL, "
                    + "y INT NOT NULL, z INT NOT NULL, PRIMARY KEY (world, x, y, z))",
            // the region size that all per-region rows were made with
            "CREATE TABLE IF NOT EXISTS region_size (chunks INT NOT NULL)",
            "CREATE TABLE IF NOT EXISTS player_total (player VARCHAR(36) NOT NULL, "
                    + "resource VARCHAR(32) NOT NULL, harvested DOUBLE PRECISION NOT NULL, "
                    + "restored DOUBLE PRECISION NOT NULL, PRIMARY KEY (player, resource))",
            "CREATE TABLE IF NOT EXISTS planted_sapling (world VARCHAR(36) NOT NULL, x INT NOT NULL, "
                    + "y INT NOT NULL, z INT NOT NULL, player VARCHAR(36) NOT NULL, "
                    + "PRIMARY KEY (world, x, y, z))",
            "CREATE TABLE IF NOT EXISTS goal_help (world VARCHAR(36) NOT NULL, rx INT NOT NULL, "
                    + "rz INT NOT NULL, resource VARCHAR(32) NOT NULL, player VARCHAR(36) NOT NULL, "
                    + "units DOUBLE PRECISION NOT NULL, PRIMARY KEY (world, rx, rz, resource, player))",
            "CREATE TABLE IF NOT EXISTS owed_reward (player VARCHAR(36) NOT NULL, "
                    + "resource VARCHAR(32) NOT NULL, amount INT NOT NULL, PRIMARY KEY (player, resource))",
            // so that a restart does not renew the daily limits on trees, grass and herds
            "CREATE TABLE IF NOT EXISTS daily_limit (world VARCHAR(36) NOT NULL, rx INT NOT NULL, "
                    + "rz INT NOT NULL, resource VARCHAR(32) NOT NULL, started_at BIGINT NOT NULL, "
                    + "used INT NOT NULL, PRIMARY KEY (world, rx, rz, resource))");

    private Schema() {
    }
}
