package dev.example.ecosystem.service;

import dev.example.ecosystem.domain.RegionArea;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.storage.ExtraData;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Protected reserves and "keep this resource above X" objectives. Main thread only. */
public final class ConservationService {

    private final Set<RegionKey> reserves = new HashSet<>();
    /**
     * Regions auto-reserved around a world's spawn, derived from the vanilla
     * spawn-protection radius. Recomputed on startup and reload, never
     * persisted, and kept separate from manual reserves so toggling one does
     * not affect the other.
     */
    private List<RegionArea> autoReserves = List.of();

    /**
     * @param armed  health has been below target since the last payout, so
     *               reaching the target is an achievement
     * @param paidAt when this objective last paid out, or 0
     * @param automatic started by Ecosystem itself. Such a goal is over once reached and then
     *                  only kept, unarmed, so the next one waits for the cooldown.
     */
    private record Goal(double target, boolean armed, long paidAt, boolean automatic) {
        boolean isOver() {
            return automatic && !armed;
        }
    }

    /** An objective as others see it. */
    public record Objective(double target, boolean automatic) {
    }

    private final Map<RegionKey, Map<ResourceKind, Goal>> objectives = new HashMap<>();
    private final Map<RegionKey, Boolean> reserveChanges = new HashMap<>();
    private final Set<Map.Entry<RegionKey, ResourceKind>> objectiveChanges = new HashSet<>();

    public void restore(ExtraData data) {
        data.reserves().forEach(row -> reserves.add(row.region()));
        data.objectives().forEach(row -> objectives
                .computeIfAbsent(row.region(), k -> new EnumMap<>(ResourceKind.class))
                .put(row.kind(), new Goal(row.target(), row.armed(), row.paidAt(),
                        row.automatic())));
    }

    /** Worlds that hold a manual reserve, an objective or an auto reserve. */
    public Set<UUID> worlds() {
        Set<UUID> out = new HashSet<>();
        reserves.forEach(region -> out.add(region.world()));
        objectives.keySet().forEach(region -> out.add(region.world()));
        autoReserves.forEach(area -> out.add(area.world()));
        return out;
    }

    public boolean isReserve(RegionKey region) {
        return reserves.contains(region) || isAutoReserve(region);
    }

    /**
     * Protected only because it is around spawn. Such regions are usually
     * built up, so nothing is physically regrown there, unlike in a reserve
     * someone chose to protect.
     */
    public boolean blocksRegrowth(RegionKey region) {
        return isAutoReserve(region) && !reserves.contains(region);
    }

    private boolean isAutoReserve(RegionKey region) {
        return autoReserves.stream().anyMatch(area -> area.contains(region));
    }

    public void setReserve(RegionKey region, boolean protect) {
        if (protect ? reserves.add(region) : reserves.remove(region)) {
            reserveChanges.put(region, protect);
        }
    }

    /** Replaces the auto-reserved set wholesale; called on startup and reload. */
    public void setAutoReserves(List<RegionArea> areas) {
        autoReserves = List.copyOf(areas);
    }

    /** @param target health fraction to keep, or null to clear */
    public void setObjective(RegionKey region, ResourceKind kind, Double target) {
        Map<ResourceKind, Goal> map =
                objectives.computeIfAbsent(region, k -> new EnumMap<>(ResourceKind.class));
        if (target == null) {
            map.remove(kind);
            if (map.isEmpty()) {
                objectives.remove(region);
            }
        } else {
            Goal old = map.get(kind);
            // Keep the payout time, so changing the target cannot skip the cooldown.
            map.put(kind, new Goal(target, false, old == null ? 0 : old.paidAt(), false));
        }
        objectiveChanges.add(Map.entry(region, kind));
    }

    public Map<ResourceKind, Objective> objectives(RegionKey region) {
        Map<ResourceKind, Objective> out = new EnumMap<>(ResourceKind.class);
        objectives.getOrDefault(region, Map.of()).forEach((kind, goal) -> {
            if (!goal.isOver()) {
                out.put(kind, new Objective(goal.target(), goal.automatic()));
            }
        });
        return out;
    }

    /** Whether help with {@code kind} counts towards an objective right now. */
    public boolean isWorkedOn(RegionKey region, ResourceKind kind) {
        Goal goal = objectives.getOrDefault(region, Map.of()).get(kind);
        return goal != null && goal.armed();
    }

    /**
     * Starts an automatic objective, unless there already is an objective or
     * the last automatic one was reached too recently.
     */
    public boolean startAutomatic(
            RegionKey region, ResourceKind kind, double target, long now, long cooldownMillis) {
        Map<ResourceKind, Goal> map =
                objectives.computeIfAbsent(region, k -> new EnumMap<>(ResourceKind.class));
        Goal old = map.get(kind);
        if (old != null && (!old.isOver() || coolingDown(old, now, cooldownMillis))) {
            return false;
        }
        update(region, kind, new Goal(target, true, old == null ? 0 : old.paidAt(), true));
        return true;
    }

    public Set<RegionKey> regionsWithObjectives() {
        return Set.copyOf(objectives.keySet());
    }

    /**
     * Whether an objective was just reached and may pay out. Also notices when
     * health is below target, which is what makes a later payout possible.
     */
    public boolean isPayable(
            RegionKey region, ResourceKind kind, double fraction, long now, long cooldownMillis) {
        Goal goal = objectives.getOrDefault(region, Map.of()).get(kind);
        if (goal == null || goal.isOver()) {
            return false;
        }
        if (fraction < goal.target()) {
            if (!goal.armed()) {
                update(region, kind, new Goal(goal.target(), true, goal.paidAt(), false));
            }
            return false;
        }
        return goal.armed() && (goal.paidAt() == 0 || !coolingDown(goal, now, cooldownMillis));
    }

    /** A payout far in the future means the clock was wrong; it must not block a goal for long. */
    private static boolean coolingDown(Goal goal, long now, long cooldownMillis) {
        return Math.abs(now - goal.paidAt()) < cooldownMillis;
    }

    /** Records a payout; the next one needs health to drop below target first. */
    public void paid(RegionKey region, ResourceKind kind, long now) {
        Goal goal = objectives.get(region).get(kind);
        update(region, kind, new Goal(goal.target(), false, now, goal.automatic()));
    }

    private void update(RegionKey region, ResourceKind kind, Goal goal) {
        objectives.get(region).put(kind, goal);
        objectiveChanges.add(Map.entry(region, kind));
    }

    public void drain(ExtraData into) {
        reserveChanges.forEach((region, present) ->
                into.reserves().add(new ExtraData.Reserve(region, present)));
        objectiveChanges.forEach(c -> {
            Goal goal = objectives.getOrDefault(c.getKey(), Map.of()).get(c.getValue());
            into.objectives().add(goal == null
                    ? new ExtraData.Objective(c.getKey(), c.getValue(), null, false, 0, false)
                    : new ExtraData.Objective(c.getKey(), c.getValue(),
                            goal.target(), goal.armed(), goal.paidAt(), goal.automatic()));
        });
        reserveChanges.clear();
        objectiveChanges.clear();
    }

    public void requeue(ExtraData failed) {
        failed.reserves().forEach(r -> reserveChanges.putIfAbsent(r.region(), r.present()));
        failed.objectives().forEach(o ->
                objectiveChanges.add(Map.entry(o.region(), o.kind())));
    }
}
