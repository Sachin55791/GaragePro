package com.garagepro.domain;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

/** Tiny in-memory sliding-window counter (single-node deployments). */
public class SlidingWindowLimiter {
    private final int maxEvents;
    private final long windowMillis;
    private final ConcurrentHashMap<String, Deque<Long>> events = new ConcurrentHashMap<>();

    public SlidingWindowLimiter(int maxEvents, long windowMillis) {
        this.maxEvents = maxEvents;
        this.windowMillis = windowMillis;
    }

    /** Records an event and returns false when the limit for this key is exceeded. */
    public boolean tryAcquire(String key, long nowMillis) {
        Deque<Long> q = events.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && nowMillis - q.peekFirst() > windowMillis) q.pollFirst();
            if (q.size() >= maxEvents) return false;
            q.addLast(nowMillis);
            return true;
        }
    }

    /** True when the key has already used its budget (without recording a new event). */
    public boolean isBlocked(String key, long nowMillis) {
        Deque<Long> q = events.get(key);
        if (q == null) return false;
        synchronized (q) {
            while (!q.isEmpty() && nowMillis - q.peekFirst() > windowMillis) q.pollFirst();
            return q.size() >= maxEvents;
        }
    }

    public void reset(String key) {
        events.remove(key);
    }

    /** Drops idle keys so the map cannot grow without bound. */
    public void purge(long nowMillis) {
        events.entrySet().removeIf(e -> {
            Deque<Long> q = e.getValue();
            synchronized (q) {
                while (!q.isEmpty() && nowMillis - q.peekFirst() > windowMillis) q.pollFirst();
                return q.isEmpty();
            }
        });
    }
}
