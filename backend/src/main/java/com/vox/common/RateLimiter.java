package com.vox.common;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** In-memory sliding-window rate limiter (zero external dependencies). */
@Component
public class RateLimiter {

  private final ConcurrentHashMap<String, Deque<Long>> buckets = new ConcurrentHashMap<>();
  private final Clock clock;

  public RateLimiter() {
    this(Clock.systemUTC());
  }

  public RateLimiter(Clock clock) {
    this.clock = clock;
  }

  public boolean allow(String key, int maxRequests, Duration window) {
    long now = clock.millis();
    long cutoff = now - window.toMillis();
    Deque<Long> timestamps = buckets.computeIfAbsent(key, k -> new ArrayDeque<>());
    synchronized (timestamps) {
      while (!timestamps.isEmpty() && timestamps.peekFirst() <= cutoff) {
        timestamps.pollFirst();
      }
      if (timestamps.size() >= maxRequests) return false;
      timestamps.addLast(now);
      return true;
    }
  }
}
