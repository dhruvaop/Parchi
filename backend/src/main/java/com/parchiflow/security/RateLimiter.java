package com.parchiflow.security;

import com.parchiflow.config.AppProperties;
import java.util.ArrayDeque;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** In-memory sliding-window limiter (single-node MVP). Key = client IP + endpoint. */
@Component
public class RateLimiter {

    private static final long WINDOW_MS = 60_000L;
    private static final int MAX_KEYS = 10_000;

    private final int authLimit;
    private final ConcurrentHashMap<String, ArrayDeque<Long>> hits = new ConcurrentHashMap<>();

    public RateLimiter(AppProperties props) {
        this.authLimit = props.rateLimit() != null ? props.rateLimit().auth() : 10;
    }

    /** Auth endpoints bucket. */
    public long tryAcquire(String key) {
        return tryAcquire(key, authLimit);
    }

    /** @return 0 if the request is allowed, otherwise the number of seconds to wait (Retry-After). */
    public long tryAcquire(String key, int limit) {
        long now = System.currentTimeMillis();
        if (hits.size() > MAX_KEYS) {
            purge(now);
        }
        ArrayDeque<Long> q = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && now - q.peekFirst() >= WINDOW_MS) {
                q.pollFirst();
            }
            if (q.size() >= limit) {
                return Math.max(1L, (q.peekFirst() + WINDOW_MS - now + 999) / 1000);
            }
            q.addLast(now);
            return 0;
        }
    }

    public void reset() {
        hits.clear();
    }

    private void purge(long now) {
        hits.entrySet().removeIf(e -> {
            synchronized (e.getValue()) {
                Long last = e.getValue().peekLast();
                return last == null || now - last >= WINDOW_MS;
            }
        });
    }
}
