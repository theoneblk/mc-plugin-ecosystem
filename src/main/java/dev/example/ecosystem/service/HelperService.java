package dev.example.ecosystem.service;

import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.storage.ExtraData;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Who helped to reach which objective, and the rewards players have coming.
 * Restoring takes days, so helpers are often offline when it is done.
 * Bukkit-free, main thread only.
 */
public final class HelperService {

    /** Share of all help below which a player gets nothing, so one bone meal is not enough. */
    private static final double MIN_SHARE = 0.05;

    private record Goal(RegionKey region, ResourceKind kind) {
    }

    private record Help(Goal goal, UUID player) {
    }

    private final Map<Goal, Map<UUID, Double>> help = new HashMap<>();
    private final Map<UUID, Map<ResourceKind, Integer>> owed = new HashMap<>();

    private final Set<Help> dirtyHelp = new HashSet<>();
    private final Set<Map.Entry<UUID, ResourceKind>> dirtyOwed = new HashSet<>();

    public void restore(ExtraData data) {
        data.goalHelp().forEach(row -> help
                .computeIfAbsent(new Goal(row.region(), row.kind()), k -> new HashMap<>())
                .put(row.player(), row.units()));
        data.owedRewards().forEach(row -> owed
                .computeIfAbsent(row.player(), k -> new EnumMap<>(ResourceKind.class))
                .put(row.kind(), row.count()));
    }

    /** @param units restored, or negative if harvested */
    public void helped(RegionKey region, ResourceKind kind, UUID player, double units) {
        if (units != 0) {
            Goal goal = new Goal(region, kind);
            help.computeIfAbsent(goal, k -> new HashMap<>()).merge(player, units, Double::sum);
            dirtyHelp.add(new Help(goal, player));
        }
    }

    /** Everyone who did a real part of the work. */
    public Set<UUID> helpers(RegionKey region, ResourceKind kind) {
        Map<UUID, Double> all = help.getOrDefault(new Goal(region, kind), Map.of());
        double total = all.values().stream().filter(units -> units > 0)
                .mapToDouble(Double::doubleValue).sum();
        Set<UUID> out = new HashSet<>();
        all.forEach((player, units) -> {
            if (units > 0 && units >= total * MIN_SHARE) {
                out.add(player);
            }
        });
        return out;
    }

    /** Starts over, because the objective was reached or removed. */
    public void clear(RegionKey region, ResourceKind kind) {
        Goal goal = new Goal(region, kind);
        Map<UUID, Double> removed = help.remove(goal);
        if (removed != null) {
            removed.keySet().forEach(player -> dirtyHelp.add(new Help(goal, player)));
        }
    }

    public void owe(UUID player, ResourceKind kind) {
        owed.computeIfAbsent(player, k -> new EnumMap<>(ResourceKind.class))
                .merge(kind, 1, Integer::sum);
        dirtyOwed.add(Map.entry(player, kind));
    }

    /** The rewards {@code player} has coming, which then count as given. */
    public Map<ResourceKind, Integer> takeOwed(UUID player) {
        Map<ResourceKind, Integer> out = owed.remove(player);
        if (out == null) {
            return Map.of();
        }
        out.keySet().forEach(kind -> dirtyOwed.add(Map.entry(player, kind)));
        return out;
    }

    public void drain(ExtraData into) {
        dirtyHelp.forEach(h -> into.goalHelp().add(new ExtraData.GoalHelp(
                h.goal().region(), h.goal().kind(), h.player(),
                help.getOrDefault(h.goal(), Map.of()).get(h.player()))));
        dirtyOwed.forEach(o -> into.owedRewards().add(new ExtraData.OwedReward(
                o.getKey(), o.getValue(),
                owed.getOrDefault(o.getKey(), Map.of()).getOrDefault(o.getValue(), 0))));
        dirtyHelp.clear();
        dirtyOwed.clear();
    }

    /** Current values are saved next time, so only what changed matters here. */
    public void requeue(ExtraData failed) {
        failed.goalHelp().forEach(row -> dirtyHelp.add(
                new Help(new Goal(row.region(), row.kind()), row.player())));
        failed.owedRewards().forEach(row -> dirtyOwed.add(Map.entry(row.player(), row.kind())));
    }
}
