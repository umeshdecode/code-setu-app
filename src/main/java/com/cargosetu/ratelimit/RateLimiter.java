package com.cargosetu.ratelimit;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory sliding-window limiter for public endpoints (availability check, OTP send).
 * Counts are per server instance and reset on restart, which is enough for one backend.
 */
@Component
public class RateLimiter {

    private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();
    private final Clock clock;

    public RateLimiter() {
        this(Clock.systemUTC());
    }

    RateLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * Records a hit for {@code key} if fewer than {@code max} happened within {@code window}.
     *
     * @return true when allowed, false when the limit is reached (nothing recorded)
     */
    public boolean tryAcquire(String key, int max, Duration window) {
        long now = clock.millis();
        long from = now - window.toMillis();
        Deque<Long> q = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && q.peekFirst() <= from) q.pollFirst();
            if (q.size() >= max) return false;
            q.addLast(now);
        }
        if (hits.size() > 50_000) prune(from);
        return true;
    }

    private void prune(long from) {
        for (Iterator<Map.Entry<String, Deque<Long>>> it = hits.entrySet().iterator(); it.hasNext(); ) {
            Deque<Long> q = it.next().getValue();
            synchronized (q) {
                if (q.isEmpty() || q.peekLast() <= from) it.remove();
            }
        }
    }

    /** Client IP, taking the first X-Forwarded-For entry when behind a proxy such as Caddy. */
    public static String clientIp(jakarta.servlet.http.HttpServletRequest request) {
        String fwd = request.getHeader("X-Forwarded-For");
        if (fwd != null && !fwd.isBlank()) return fwd.split(",")[0].trim();
        return request.getRemoteAddr();
    }
}
