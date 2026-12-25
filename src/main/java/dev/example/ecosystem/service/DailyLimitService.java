package dev.example.ecosystem.service;

import dev.example.ecosystem.domain.RegionKey;
import dev.example.ecosystem.domain.ResourceKind;
import dev.example.ecosystem.storage.ExtraData;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Limits how many physical changes a region receives per day, counted
 * separately for each resource. A day is the 24 hours after a region's first
 * change, not a calendar day. Bukkit-free, main thread only.
 */
public final class DailyLimitService {

    private static final long DAY_MILLIS = 86_400_000L;

    private record Limit(RegionKey region, ResourceKind kind) {
    }

    private record Window(long start, int used) {
    }

    private final Map<Limit, Window> windows = new HashMap<>();
    private final Set<Limit> dirty = new HashSet<>();

    /** Days that ended while the server was off are not used, and deleted on the next save. */
    public void restore(ExtraData data, long now) {
        data.dailyLimits().forEach(row -> windows.put(
                new Limit(row.region(), row.kind()), new Window(row.start(), row.used())));
        removeExpired(now);
    }

    /** How many more changes {@code region} may receive now. */
    public int remaining(RegionKey region, ResourceKind kind, int perDay, long now) {
        Window window = windows.get(new Limit(region, kind));
        if (window == null || expired(window, now)) {
            return perDay;
        }
        return Math.max(0, perDay - window.used());
    }

    public void spend(RegionKey region, ResourceKind kind, int amount, long now) {
        removeExpired(now);
        Limit limit = new Limit(region, kind);
        windows.merge(limit, new Window(now, amount),
                (old, fresh) -> new Window(old.start(), old.used() + amount));
        dirty.add(limit);
    }

    public void drain(ExtraData into, long now) {
        removeExpired(now);
        dirty.forEach(limit -> {
            Window window = windows.get(limit);
            into.dailyLimits().add(new ExtraData.DailyLimit(limit.region(), limit.kind(),
                    window == null ? 0 : window.start(), window == null ? 0 : window.used()));
        });
        dirty.clear();
    }

    /** Current values are saved next time, so only what changed matters here. */
    public void requeue(ExtraData failed) {
        failed.dailyLimits().forEach(row -> dirty.add(new Limit(row.region(), row.kind())));
    }

    private void removeExpired(long now) {
        windows.entrySet().removeIf(entry -> {
            boolean expired = expired(entry.getValue(), now);
            if (expired) {
                dirty.add(entry.getKey());
            }
            return expired;
        });
    }

    /** A start far in the future means the clock was wrong; it must not block a region for long. */
    private static boolean expired(Window window, long now) {
        return Math.abs(now - window.start()) >= DAY_MILLIS;
    }
}
