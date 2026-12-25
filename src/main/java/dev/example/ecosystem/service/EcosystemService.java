package dev.example.ecosystem.service;

import dev.example.ecosystem.domain.EcosystemSettings;
import dev.example.ecosystem.domain.EnvironmentSettings;
import dev.example.ecosystem.domain.Habitat;
import dev.example.ecosystem.domain.HealthPolicy;
import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.Regeneration;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.domain.ResourceParams;
import dev.example.ecosystem.domain.ResourceSample;
import dev.example.ecosystem.domain.ResourceState;
import dev.example.ecosystem.domain.Status;
import dev.example.ecosystem.domain.Trend;
import dev.example.ecosystem.domain.TrendPolicy;
import dev.example.ecosystem.storage.ExtraData;
import dev.example.ecosystem.storage.LoadedData;
import dev.example.ecosystem.storage.PendingWrites;
import dev.example.ecosystem.storage.StoredResource;
import dev.example.ecosystem.storage.StoredSample;
import dev.example.worldcore.api.BiomeGroup;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * In-memory ecosystem state and simulation. Bukkit-free.
 *
 * <p><b>Threading:</b> every method must be called from the server main thread,
 * except that the immutable {@link PendingWrites} produced by {@link #drain}
 * may be handed to another thread. Time is always passed in, so tests can use
 * a fake clock.
 *
 * <p>Regions are created lazily the first time something is harvested there,
 * so the simulation never scans the world.
 */
public final class EcosystemService {

    private static final int HISTORY_POINTS = 11;
    private static final double MILLIS_PER_DAY = 86_400_000.0;

    /** Simulated days a resource may be advanced at once while what it depends on is held still. */
    private static final double DEPENDENCY_STEP_DAYS = 0.25;
    private static final int MAX_DEPENDENCY_STEPS = 100;

    private record ResourceId(RegionKey key, ResourceKind kind) {
    }

    private static final class RegionData {
        final Map<ResourceKind, ResourceState> states = new EnumMap<>(ResourceKind.class);
        final Map<ResourceKind, ArrayDeque<ResourceSample>> samples =
                new EnumMap<>(ResourceKind.class);
        final Map<ResourceKind, Long> lastSample = new EnumMap<>(ResourceKind.class);
        /** Last status seen, to report a crossing once instead of on every sample. */
        final Map<ResourceKind, Status> announced = new EnumMap<>(ResourceKind.class);
    }

    private volatile EcosystemSettings settings;
    private final Map<RegionKey, RegionData> regions = new HashMap<>();
    private final List<RegionKey> order = new ArrayList<>();
    private int cursor = 0;

    private final Set<ResourceId> dirty = new HashSet<>();
    private final List<StoredSample> pendingSamples = new ArrayList<>();

    private EnvironmentSettings environment = EnvironmentSettings.none();
    private final Map<RegionKey, Habitat> habitats = new HashMap<>();
    private final Set<RegionKey> newHabitats = new HashSet<>();

    /** Regions meeting all their objectives, which recover faster. */
    private Set<RegionKey> thriving = Set.of();
    private double thrivingBonus = 1.0;

    /** A region/resource's health just crossed from one status to another. */
    public record RegionCrossing(RegionKey region, ResourceKind kind, Status from, Status to) {
    }

    /** Result of a {@link #tick}: how many regions were advanced, and any status crossings found. */
    public record TickResult(int regionsProcessed, List<RegionCrossing> crossings) {
    }

    public EcosystemService(EcosystemSettings settings) {
        this.settings = settings;
    }

    public EcosystemSettings settings() {
        return settings;
    }

    public void updateSettings(EcosystemSettings newSettings) {
        this.settings = newSettings;
    }

    public void updateEnvironment(EnvironmentSettings fresh) {
        this.environment = fresh;
    }

    /** Replaces the set of regions that grow {@code bonus} times as fast. */
    public void setThriving(Set<RegionKey> regions, double bonus) {
        thriving = Set.copyOf(regions);
        thrivingBonus = bonus;
    }

    public boolean isThriving(RegionKey key) {
        return thrivingBonus > 1.0 && thriving.contains(key);
    }

    public boolean needsHabitat(RegionKey key) {
        return environment.habitatEnabled() && !habitats.containsKey(key);
    }

    public Habitat habitat(RegionKey key) {
        return habitats.get(key);
    }

    /** Stores a survey, keeping each resource at the same health fraction. */
    public void setHabitat(RegionKey key, Habitat habitat) {
        RegionData region = regions.get(key);
        if (region != null) {
            region.states.replaceAll((kind, s) -> {
                double ratio = environment.capacityMultiplier(kind, habitat)
                        / environment.capacityMultiplier(kind, habitats.get(key));
                dirty.add(new ResourceId(key, kind));
                return new ResourceState(s.quantity() * ratio, s.recentConsumption(),
                        s.totalConsumed(), s.lastSimMillis());
            });
        }
        habitats.put(key, habitat);
        newHabitats.add(key);
    }

    /** The regions with a stored habitat. */
    public Set<RegionKey> surveyedRegions() {
        return Set.copyOf(habitats.keySet());
    }

    /** Follows a changed biome in a surveyed region, keeping each resource at the same health fraction. */
    public void setBiome(RegionKey key, BiomeGroup biome) {
        Habitat known = habitats.get(key);
        if (known != null && known.biome() != biome) {
            setHabitat(key, new Habitat(biome, known.water()));
        }
    }

    /** This region's parameters (capacity adjusted for habitat), or null if disabled. */
    private ResourceParams local(RegionKey key, ResourceKind kind) {
        ResourceParams base = settings.params(kind);
        return base == null ? null
                : base.scaled(environment.capacityMultiplier(kind, habitats.get(key)), 1.0);
    }

    public void restoreHabitats(List<ExtraData.HabitatRow> rows) {
        rows.forEach(row -> habitats.put(row.region(), row.habitat()));
    }

    /** Every region that has any state, in no particular order. */
    public Set<RegionKey> trackedRegions() {
        return Set.copyOf(regions.keySet());
    }

    public int regionCount() {
        return regions.size();
    }

    // ---------------------------------------------------------------- startup

    public void restore(LoadedData data) {
        for (StoredResource row : data.states()) {
            RegionData region = region(row.key());
            region.states.put(row.kind(), row.state());
        }
        for (StoredSample row : data.samples()) {
            RegionData region = region(row.key());
            region.samples.computeIfAbsent(row.kind(), k -> new ArrayDeque<>())
                    .addLast(row.sample());
            region.lastSample.merge(row.kind(), row.sample().timestamp(), Math::max);
        }
    }

    // ----------------------------------------------------------------- writes

    /**
     * Records a harvest of {@code units} actions (cost is applied per unit).
     * Returns the status crossing this caused, or null if status is unchanged.
     */
    public RegionCrossing recordHarvest(RegionKey key, ResourceKind kind, double units, long now) {
        ResourceParams params = local(key, kind);
        if (params == null) {
            return null;
        }
        RegionData region = region(key);
        ResourceState state = advanced(region, key, kind, params, now);
        ResourceState harvested = Regeneration.harvest(state, params, units);
        region.states.put(kind, harvested);
        dirty.add(new ResourceId(key, kind));
        return announce(region, key, kind, state, harvested, params);
    }

    /**
     * Records {@code units} of real-world recovery (e.g. a natural animal
     * spawn, a tree growing), capped at capacity. Returns the status crossing
     * this caused, or null (see {@link #recordHarvest}). An untouched region is
     * already full, so nothing is recorded or created for it.
     */
    public RegionCrossing recordRecovery(RegionKey key, ResourceKind kind, double units, long now) {
        ResourceParams params = local(key, kind);
        if (params == null) {
            return null;
        }
        RegionData region = regions.get(key);
        if (region == null || !region.states.containsKey(kind)) {
            return null;
        }
        ResourceState state = advanced(region, key, kind, params, now);
        ResourceState recovered = Regeneration.recover(state, params, units);
        region.states.put(kind, recovered);
        dirty.add(new ResourceId(key, kind));
        return announce(region, key, kind, state, recovered, params);
    }

    /**
     * How many of {@code units} {@link #recordRecovery} would really add now:
     * none in an untouched region, and no more than is missing.
     */
    public double recoverable(RegionKey key, ResourceKind kind, double units, long now) {
        ResourceParams params = local(key, kind);
        RegionData region = regions.get(key);
        ResourceState state = region == null ? null : region.states.get(kind);
        if (params == null || state == null || !(params.harvestCost() > 0)) {
            return 0;
        }
        double missing = params.capacity() - project(key, kind, state, params, now).quantity();
        return Math.max(0, Math.min(units, missing / params.harvestCost()));
    }

    /**
     * How much faster {@code kind} grows here because of healthy regions next
     * door. Untouched regions are healthy.
     */
    public double neighborFactor(RegionKey key, ResourceKind kind) {
        EnvironmentSettings.Neighbors neighbors = environment.neighbors();
        if (!neighbors.affects(kind)) {
            return 1.0;
        }
        int healthy = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if ((dx != 0 || dz != 0) && isHealthy(
                        new RegionKey(key.world(), key.rx() + dx, key.rz() + dz), kind)) {
                    healthy++;
                }
            }
        }
        return neighbors.factor(healthy);
    }

    /** By the last stored state: projecting it would need its own neighbors, and so on. */
    private boolean isHealthy(RegionKey key, ResourceKind kind) {
        RegionData region = regions.get(key);
        ResourceState state = region == null ? null : region.states.get(kind);
        if (state == null) {
            return true;
        }
        ResourceParams params = local(key, kind);
        return params == null || state.quantity() >= params.strainedBelow() * params.capacity();
    }

    /**
     * Compares {@code state}'s status with the last one recorded for this
     * region/resource. Getting better only counts once health is clearly past
     * the threshold, so hovering around it does not repeat the alert.
     *
     * @param before the state before whatever is reported on; its status counts as
     *               the last one if none was recorded since startup
     */
    private RegionCrossing announce(RegionData region, RegionKey key, ResourceKind kind,
                                    ResourceState before, ResourceState state, ResourceParams params) {
        Status previous = region.announced.get(kind);
        if (previous == null) {
            previous = HealthPolicy.classify(before.quantity() / params.capacity(), params);
        }
        Status status = HealthPolicy.classifyAfter(
                previous, state.quantity() / params.capacity(), params);
        region.announced.put(kind, status);
        return previous == status ? null : new RegionCrossing(key, kind, previous, status);
    }

    /** Admin tool: sets current health to {@code fraction} of capacity. */
    public void setFraction(RegionKey key, ResourceKind kind, double fraction, long now) {
        ResourceParams params = local(key, kind);
        if (params == null) {
            return;
        }
        RegionData region = region(key);
        ResourceState state = advanced(region, key, kind, params, now);
        double clamped = Math.max(0.0, Math.min(1.0, fraction));
        ResourceState updated = new ResourceState(
                clamped * params.capacity(), state.recentConsumption(),
                state.totalConsumed(), now);
        region.states.put(kind, updated);
        addSample(region, key, kind, params, updated, now);
        dirty.add(new ResourceId(key, kind));
    }

    // ------------------------------------------------------------- simulation

    /**
     * Advances a bounded batch of regions, round-robin, and records trend
     * samples when due. Also reports any status crossings caused by
     * background regeneration (e.g. a region recovering past a threshold
     * with no harvest to attribute it to).
     */
    public TickResult tick(long now, int batchSize) {
        List<RegionCrossing> crossings = new ArrayList<>();
        if (order.isEmpty() || batchSize <= 0) {
            return new TickResult(0, crossings);
        }
        int count = Math.min(batchSize, order.size());
        for (int i = 0; i < count; i++) {
            if (cursor >= order.size()) {
                cursor = 0;
            }
            RegionKey key = order.get(cursor++);
            stepRegion(key, regions.get(key), now, crossings);
        }
        return new TickResult(count, crossings);
    }

    private void stepRegion(RegionKey key, RegionData region, long now, List<RegionCrossing> crossings) {
        EcosystemSettings current = settings;
        advanceAll(region, key, now);
        for (Map.Entry<ResourceKind, ResourceState> entry : region.states.entrySet()) {
            ResourceKind kind = entry.getKey();
            ResourceState state = entry.getValue();
            ResourceParams params = local(key, kind);
            if (params == null) {
                continue; // resource disabled in config; leave its data untouched
            }
            RegionCrossing crossing = announce(region, key, kind, state, state, params);
            if (crossing != null) {
                crossings.add(crossing);
            }
            // None if the server was off for so long that every stored sample expired.
            Long last = region.lastSample.get(kind);
            if (last == null || now - last >= current.sampleIntervalMillis()) {
                addSample(region, key, kind, params, state, now);
                // Persist the state together with its sample, so the stored
                // (quantity, time) pair stays close to the truth.
                dirty.add(new ResourceId(key, kind));
            }
            trimSamples(region, kind, now);
        }
    }

    // --------------------------------------------------------------- queries

    /** Projected health fraction; pristine (untracked) regions are at 1.0. */
    public double fraction(RegionKey key, ResourceKind kind, long now) {
        ResourceParams params = local(key, kind);
        if (params == null) {
            return 1.0;
        }
        RegionData region = regions.get(key);
        ResourceState state = region == null ? null : region.states.get(kind);
        if (state == null) {
            return 1.0;
        }
        return project(key, kind, state, params, now).quantity() / params.capacity();
    }

    /**
     * How long until health reaches {@code target} if nothing more happens here.
     * Empty if that takes longer than the simulation looks ahead in one go
     * (max-catchup-days), for example because the resource does not regrow by itself.
     */
    public OptionalLong millisUntil(RegionKey key, ResourceKind kind, double target, long now) {
        long low = 0;
        long high = (long) (MILLIS_PER_DAY
                * Math.min(365, settings.maxCatchupDays() / settings.timeScale()));
        if (fraction(key, kind, now + high) < target) {
            return OptionalLong.empty();
        }
        while (high - low > 60_000) {
            long middle = (low + high) / 2;
            if (fraction(key, kind, now + middle) < target) {
                low = middle;
            } else {
                high = middle;
            }
        }
        return OptionalLong.of(high);
    }

    /** A tracked region whose {@code kind} is short of its capacity. */
    public record Deficit(RegionKey region, double amount, double fraction) {
    }

    /**
     * Tracked regions short of capacity for {@code kind}, for physical
     * regeneration (e.g. planting saplings). Does not modify any state.
     *
     * @param wanted regions to look at; the others are not even projected
     */
    public List<Deficit> deficits(ResourceKind kind, long now, Predicate<RegionKey> wanted) {
        List<Deficit> out = new ArrayList<>();
        for (Map.Entry<RegionKey, RegionData> entry : regions.entrySet()) {
            RegionKey key = entry.getKey();
            ResourceState state = entry.getValue().states.get(kind);
            if (state == null || !wanted.test(key)) {
                continue;
            }
            ResourceParams params = local(key, kind);
            if (params == null) {
                continue;
            }
            double projected = project(key, kind, state, params, now).quantity();
            double amount = params.capacity() - projected;
            if (amount > 0) {
                out.add(new Deficit(key, amount, projected / params.capacity()));
            }
        }
        return out;
    }

    /** Builds the dashboard for a region without modifying any state. */
    public RegionView view(RegionKey key, long now) {
        EcosystemSettings current = settings;
        RegionData region = regions.get(key);
        List<ResourceView> out = new ArrayList<>();

        for (Map.Entry<ResourceKind, ResourceParams> entry : current.resources().entrySet()) {
            ResourceKind kind = entry.getKey();
            ResourceParams params = local(key, kind);

            ResourceState stored = region == null ? null : region.states.get(kind);
            boolean tracked = stored != null;
            ResourceState base = tracked ? stored : ResourceState.full(params, now);
            ResourceState projected = project(key, kind, base, params, now);
            double capacity = params.capacity();

            double fraction = projected.quantity() / capacity;
            Status status = HealthPolicy.classify(fraction, params);

            List<ResourceSample> samples = region == null
                    ? List.of()
                    : List.copyOf(region.samples.getOrDefault(kind, new ArrayDeque<>()));
            Trend trend = tracked ? trendOf(samples, fraction, now) : Trend.STABLE;
            boolean recovering = trend == Trend.RISING && status != Status.HEALTHY;

            out.add(new ResourceView(
                    kind, projected.quantity(), capacity, fraction, status,
                    trend, recovering, projected.recentConsumption(),
                    projected.totalConsumed(), history(samples, fraction), tracked));
        }
        return new RegionView(key, out);
    }

    /**
     * The least healthy region/resource pairs, worst first.
     *
     * @param only the resource to look at, or null for all
     */
    public List<RegionSummary> worst(long now, int limit, ResourceKind only) {
        EcosystemSettings current = settings;
        List<RegionSummary> all = new ArrayList<>();
        for (Map.Entry<RegionKey, RegionData> region : regions.entrySet()) {
            for (Map.Entry<ResourceKind, ResourceState> state : region.getValue().states.entrySet()) {
                ResourceParams params = local(region.getKey(), state.getKey());
                if (params == null || (only != null && state.getKey() != only)) {
                    continue;
                }
                double fraction = project(region.getKey(), state.getKey(), state.getValue(), params, now)
                        .quantity()
                        / params.capacity();
                all.add(new RegionSummary(region.getKey(), state.getKey(), fraction,
                        HealthPolicy.classify(fraction, params)));
            }
        }
        all.sort(Comparator.comparingDouble(RegionSummary::fraction));
        return all.size() <= limit ? all : new ArrayList<>(all.subList(0, limit));
    }

    // ------------------------------------------------------------ persistence

    /** Takes everything that needs saving and clears the pending set. */
    public PendingWrites drain(long now) {
        List<StoredResource> states = new ArrayList<>(dirty.size());
        for (ResourceId id : dirty) {
            RegionData region = regions.get(id.key());
            ResourceState state = region == null ? null : region.states.get(id.kind());
            if (state != null) {
                states.add(new StoredResource(id.key(), id.kind(), state));
            }
        }
        PendingWrites writes = new PendingWrites(
                states, pendingSamples, now - settings.retentionMillis(), ExtraData.empty());
        newHabitats.forEach(key -> writes.extra().habitats()
                .add(new ExtraData.HabitatRow(key, habitats.get(key))));
        newHabitats.clear();
        dirty.clear();
        pendingSamples.clear();
        return writes;
    }

    /** Puts a batch that failed to save back into the pending set. */
    public void requeue(PendingWrites writes) {
        for (StoredResource row : writes.states()) {
            if (regions.containsKey(row.key())) {
                dirty.add(new ResourceId(row.key(), row.kind()));
            }
        }
        pendingSamples.addAll(writes.samples());
        writes.extra().habitats().forEach(row -> newHabitats.add(row.region()));
    }

    // --------------------------------------------------------------- internal

    private RegionData region(RegionKey key) {
        RegionData region = regions.get(key);
        if (region == null) {
            region = new RegionData();
            regions.put(key, region);
            order.add(key);
        }
        return region;
    }

    /** Gets the state advanced to now (creating a full one if new) and stores it. */
    private ResourceState advanced(
            RegionData region, RegionKey key, ResourceKind kind, ResourceParams params, long now) {
        ResourceState state = region.states.get(kind);
        if (state == null) {
            state = ResourceState.full(params, now);
            region.states.put(kind, state);
            addSample(region, key, kind, params, state, now);
            dirty.add(new ResourceId(key, kind));
            return state;
        }
        if (dependencySteps(state, now) > 1) {
            advanceAll(region, key, now);
            return region.states.get(kind);
        }
        ResourceState next = project(key, kind, state, params, now);
        region.states.put(kind, next);
        return next;
    }

    /**
     * Advances every enabled resource of a region, all from the same earlier
     * moment: storing them one by one would show the later ones a future value
     * of what they depend on.
     */
    private void advanceAll(RegionData region, RegionKey key, long now) {
        Map<ResourceKind, ResourceState> next = new EnumMap<>(region.states);
        next.replaceAll((kind, state) -> {
            ResourceParams params = local(key, kind);
            return params == null ? state : project(key, kind, state, params, now);
        });
        region.states.putAll(next);
    }

    /** How many steps to split the time since {@code state} into; 1 for a normal tick. */
    private int dependencySteps(ResourceState state, long now) {
        double days = Math.min(settings.maxCatchupDays(),
                (now - state.lastSimMillis()) / MILLIS_PER_DAY * settings.timeScale());
        return (int) Math.max(1, Math.min(MAX_DEPENDENCY_STEPS,
                Math.ceil(days / DEPENDENCY_STEP_DAYS)));
    }

    /**
     * The state at {@code now}. After a long gap (the server was off) a resource
     * that depends on others is advanced in steps, so it sees them recover
     * meanwhile instead of suffering all that time from how they once were.
     */
    private ResourceState project(RegionKey key, ResourceKind kind, ResourceState state,
                                  ResourceParams params, long now) {
        double maxDays = settings.maxCatchupDays();
        RegionData region = regions.get(key);
        Function<ResourceKind, ResourceState> stored =
                on -> region == null ? null : region.states.get(on);
        boolean dependent = region != null && environment.dependencies().stream()
                .anyMatch(d -> d.resource() == kind);
        int steps = dependent ? dependencySteps(state, now) : 1;

        ResourceState next = state;
        if (steps == 1) {
            next = grow(key, kind, state, params, now, maxDays, stored);
        } else {
            long start = state.lastSimMillis();
            double stepMillis = (double) (now - start) / steps;
            for (int i = 1; i <= steps; i++) {
                double halfway = i - 0.5;
                long middle = start + (long) (stepMillis * halfway);
                long end = i == steps ? now : start + (long) (stepMillis * i);
                next = grow(key, kind, next, params, end, maxDays / steps, on -> {
                    ResourceState source = stored.apply(on);
                    ResourceParams sourceParams = local(key, on);
                    return source == null || sourceParams == null ? null
                            : grow(key, on, source, sourceParams, middle,
                                    maxDays * halfway / steps, stored);
                });
            }
        }
        // The capacity may have been lowered in config.yml since the state was stored.
        return next.quantity() <= params.capacity() ? next
                : new ResourceState(params.capacity(), next.recentConsumption(),
                        next.totalConsumed(), next.lastSimMillis());
    }

    /** One closed-form step, with what {@code kind} depends on held at {@code sources}. */
    private ResourceState grow(RegionKey key, ResourceKind kind, ResourceState state,
                               ResourceParams params, long now, double maxDays,
                               Function<ResourceKind, ResourceState> sources) {
        double capacity = 1.0;
        double rate = thriving.contains(key) ? thrivingBonus : 1.0;
        // Skipped where it cannot matter: nothing grows without a rate of its own.
        if (params.regenRatePerDay() > 0 && now > state.lastSimMillis()) {
            rate *= neighborFactor(key, kind);
        }
        for (EnvironmentSettings.Dependency d : environment.dependencies()) {
            if (d.resource() != kind) {
                continue;
            }
            ResourceState source = sources.apply(d.on());
            ResourceParams sourceParams = local(key, d.on());
            if (source == null || sourceParams == null) {
                continue;
            }
            double health = Math.min(1.0, source.quantity() / sourceParams.capacity());
            double factor = 1.0 - d.strength() * (1.0 - health);
            if (d.effect() == EnvironmentSettings.Effect.CAPACITY) {
                capacity *= factor;
            } else {
                rate *= factor;
            }
        }
        return Regeneration.advance(state, params.scaled(capacity, rate), now,
                settings.timeScale(), maxDays, settings.consumptionHalfLifeHours());
    }

    private void addSample(
            RegionData region, RegionKey key, ResourceKind kind,
            ResourceParams params, ResourceState state, long now) {
        ResourceSample sample = new ResourceSample(now, state.quantity(), params.capacity());
        region.samples.computeIfAbsent(kind, k -> new ArrayDeque<>()).addLast(sample);
        region.lastSample.put(kind, now);
        pendingSamples.add(new StoredSample(key, kind, sample));
    }

    private void trimSamples(RegionData region, ResourceKind kind, long now) {
        ArrayDeque<ResourceSample> deque = region.samples.get(kind);
        if (deque == null) {
            return;
        }
        long cutoff = now - settings.retentionMillis();
        while (!deque.isEmpty() && deque.peekFirst().timestamp() < cutoff) {
            deque.removeFirst();
        }
    }

    /**
     * Compares the current health with the earliest sample inside the trend
     * window. If that sample is younger than half the window there is not
     * enough history to say anything.
     */
    private Trend trendOf(List<ResourceSample> samples, double currentFraction, long now) {
        long window = settings.trendWindowMillis();
        ResourceSample baseline = null;
        for (ResourceSample sample : samples) {
            if (sample.timestamp() >= now - window) {
                baseline = sample;
                break;
            }
        }
        if (baseline == null || now - baseline.timestamp() < window / 2) {
            return Trend.UNKNOWN;
        }
        return TrendPolicy.classify(baseline.fraction(), currentFraction,
                settings.trendThreshold());
    }

    private static List<Double> history(List<ResourceSample> samples, double currentFraction) {
        int from = Math.max(0, samples.size() - (HISTORY_POINTS - 1));
        List<Double> out = new ArrayList<>();
        for (ResourceSample sample : samples.subList(from, samples.size())) {
            out.add(sample.fraction());
        }
        out.add(currentFraction);
        return out;
    }
}
