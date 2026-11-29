package finder.portal;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Server-side sessions.
 *
 * <ul>
 *   <li>Ids are 256-bit random values; a new id is issued at every sign-in, so an id seen before
 *       sign-in is never the signed-in session.</li>
 *   <li>A session expires after {@code idle} without a request and, regardless of activity,
 *       after {@code absolute}.</li>
 *   <li>Each session carries a CSRF token that every state-changing form must echo back.</li>
 * </ul>
 */
public final class SessionManager {
    private static final Base64.Encoder TOKEN = Base64.getUrlEncoder().withoutPadding();

    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final long idleMillis;
    private final long absoluteMillis;
    private final LongSupplier clock;

    public SessionManager(Duration idle, Duration absolute) {
        this(idle, absolute, System::currentTimeMillis);
    }

    public SessionManager(Duration idle, Duration absolute, LongSupplier clock) {
        this.idleMillis = idle.toMillis();
        this.absoluteMillis = absolute.toMillis();
        this.clock = clock;
    }

    public Session create(AuthStore.User user) {
        purgeExpired();
        long now = clock.getAsLong();
        Session session = new Session(token(), user, token(), now, now);
        sessions.put(session.id(), session);
        return session;
    }

    /** The live session for an id, touching its idle timer; null when unknown or expired. */
    public Session get(String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        Session session = sessions.get(id);
        if (session == null) {
            return null;
        }
        long now = clock.getAsLong();
        if (expired(session, now)) {
            sessions.remove(id, session);
            return null;
        }
        session.touch(now);
        return session;
    }

    public void invalidate(String id) {
        if (id != null) {
            sessions.remove(id);
        }
    }

    /** Ends every session of a user, e.g. after an account change. */
    public void invalidateUser(String username) {
        sessions.values().removeIf(session -> session.user().username().equalsIgnoreCase(username));
    }

    public int size() {
        return sessions.size();
    }

    public long idleMinutes() {
        return idleMillis / 60_000;
    }

    public String token() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return TOKEN.encodeToString(bytes);
    }

    /** Constant-time comparison of a submitted token with the expected one. */
    public static boolean sameToken(String expected, String submitted) {
        if (expected == null || submitted == null || expected.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), submitted.getBytes(StandardCharsets.UTF_8));
    }

    private boolean expired(Session session, long now) {
        return now - session.lastSeen() > idleMillis || now - session.created() > absoluteMillis;
    }

    private void purgeExpired() {
        long now = clock.getAsLong();
        sessions.values().removeIf(session -> expired(session, now));
    }

    public static final class Session {
        private final String id;
        private final AuthStore.User user;
        private final String csrf;
        private final long created;
        private volatile long lastSeen;

        Session(String id, AuthStore.User user, String csrf, long created, long lastSeen) {
            this.id = id;
            this.user = user;
            this.csrf = csrf;
            this.created = created;
            this.lastSeen = lastSeen;
        }

        public String id() {
            return id;
        }

        public AuthStore.User user() {
            return user;
        }

        public String csrf() {
            return csrf;
        }

        public long created() {
            return created;
        }

        public long lastSeen() {
            return lastSeen;
        }

        void touch(long now) {
            lastSeen = now;
        }
    }
}
