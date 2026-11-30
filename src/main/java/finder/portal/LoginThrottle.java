package finder.portal;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Slows down password guessing: after {@code maxFailures} failed sign-ins for the same username
 * (or from the same address) within {@code windowMillis}, further attempts are refused until the
 * oldest failure leaves the window. A successful sign-in clears the username's record.
 */
public final class LoginThrottle {
    private final int maxFailures;
    private final long windowMillis;
    private final LongSupplier clock;
    private final Map<String, Deque<Long>> failures = new ConcurrentHashMap<>();

    public LoginThrottle(int maxFailures, long windowMillis, LongSupplier clock) {
        this.maxFailures = maxFailures;
        this.windowMillis = windowMillis;
        this.clock = clock;
    }

    /** Seconds until another attempt is allowed for any of the keys, or 0 when allowed now. */
    public long retryAfterSeconds(String... keys) {
        long now = clock.getAsLong();
        long wait = 0;
        for (String key : keys) {
            Deque<Long> times = failures.get(key);
            if (times == null) {
                continue;
            }
            synchronized (times) {
                prune(times, now);
                if (times.size() >= maxFailures) {
                    wait = Math.max(wait, (times.peekFirst() + windowMillis - now + 999) / 1000);
                }
            }
        }
        return wait;
    }

    public void failed(String... keys) {
        long now = clock.getAsLong();
        for (String key : keys) {
            Deque<Long> times = failures.computeIfAbsent(key, k -> new ArrayDeque<>());
            synchronized (times) {
                prune(times, now);
                times.addLast(now);
            }
        }
    }

    public void succeeded(String key) {
        failures.remove(key);
    }

    private void prune(Deque<Long> times, long now) {
        while (!times.isEmpty() && now - times.peekFirst() >= windowMillis) {
            times.removeFirst();
        }
    }
}
