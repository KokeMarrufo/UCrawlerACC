package finder.portal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Accounts, sessions, the sign-in throttle and the application store. */
class PortalStoresTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private static final int FAST = 1_000;

    static Map<String, String> signup(String username, String email) {
        return new HashMap<>(Map.of("fullName", "Ana Gómez", "username", username, "email", email,
                "phone", "(519) 253-3000", "graduation", "2024-04", "password", "Secret123", "confirm", "Secret123"));
    }

    static Map<String, String> application() {
        return new HashMap<>(Map.of("fullName", "Ana Gómez", "email", "ana@example.ca", "phone", "519-253-3000",
                "gpa", "3.70", "startTerm", "Fall 2027", "website", "",
                "statement", "I want to study glaciers because my undergraduate thesis measured ice loss in Ontario."));
    }

    // ---------------------------------------------------------------- accounts

    @Test
    void signupStoresAHashedAlumniAccountAndRejectsDuplicates(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("users.tsv");
        AuthStore auth = new AuthStore(file, FAST);
        AuthStore.Registration ok = auth.register(signup("ana", "ana@example.ca"), TODAY);
        assertTrue(ok.ok(), ok.errors().toString());
        assertEquals(AuthStore.ALUMNI, ok.user().role());
        assertEquals("5192533000", ok.user().phone());
        assertFalse(Files.readString(file).contains("Secret123"), "passwords are never stored in clear text");

        assertEquals("That username is already taken.", auth.register(signup("ANA", "other@example.ca"), TODAY).errors().get("username"));
        assertEquals("An account already uses that email.", auth.register(signup("bob", "Ana@Example.ca"), TODAY).errors().get("email"));
        assertFalse(auth.register(signup("2bad", "bad"), TODAY).ok());

        AuthStore reloaded = new AuthStore(file, FAST);
        reloaded.load();
        assertNotNull(reloaded.login("ana", "Secret123"));
        assertNotNull(reloaded.login("ANA", "Secret123"));
        assertNull(reloaded.login("ana", "Secret124"));
        assertNull(reloaded.login("nobody", "Secret123"));
        assertNull(reloaded.login("ana", ""));
    }

    @Test
    void seedCreatesDemoAccountsAndRetiresDefaultPasswords(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("users.tsv");
        byte[] salt = new byte[] {1, 2, 3, 4};
        String legacyHash = HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(
                concat(salt, "admin".getBytes())));
        String studentHash = HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(
                concat(salt, "changed-pw".getBytes())));
        Files.writeString(file, "admin\tadmin\t01020304\t" + legacyHash + "\nstudent\tstudent\t01020304\t" + studentHash + "\n");
        AuthStore auth = new AuthStore(file, FAST);
        auth.load();
        auth.ensureSeed("Alumni#2026", "Advisor#2026");

        assertNull(auth.user("admin"), "admin/admin is disabled");
        AuthStore.User student = auth.login("student", "changed-pw");
        assertNotNull(student, "a legacy account with a changed password still works");
        assertEquals(AuthStore.ALUMNI, student.role(), "the old student role is now alumni");
        assertTrue(Files.readString(file).contains("student\talumni"), "the legacy hash is upgraded on sign-in");
        assertTrue(auth.login("advisor", "Advisor#2026").isAdmin());
        assertFalse(auth.login("alumni", "Alumni#2026").isAdmin());
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    @Test
    void malformedAccountLinesAreSkipped(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("users.tsv");
        Files.writeString(file, "# header\nbroken line\nx\talumni\tX\tx@e.ca\t\t\tpbkdf2\tNaN\t00\t00\t\n");
        AuthStore auth = new AuthStore(file, FAST);
        auth.load();
        assertEquals(0, auth.size());
    }

    // ---------------------------------------------------------------- sessions

    @Test
    void sessionsExpireAfterIdleAndAbsoluteLimits() {
        AtomicLong now = new AtomicLong(0);
        SessionManager sessions = new SessionManager(Duration.ofMinutes(30), Duration.ofHours(12), now::get);
        AuthStore.User user = new AuthStore.User("ana", AuthStore.ALUMNI, "Ana", "a@e.ca", "", "");
        SessionManager.Session session = sessions.create(user);
        assertNotEquals(session.id(), session.csrf());
        assertTrue(session.id().length() >= 43, "256-bit random id");

        now.set(Duration.ofMinutes(29).toMillis());
        assertNotNull(sessions.get(session.id()), "activity keeps the session alive");
        now.addAndGet(Duration.ofMinutes(29).toMillis());
        assertNotNull(sessions.get(session.id()));
        now.addAndGet(Duration.ofMinutes(31).toMillis());
        assertNull(sessions.get(session.id()), "idle timeout");

        SessionManager.Session busy = sessions.create(user);
        for (int i = 0; i < 30; i++) {
            now.addAndGet(Duration.ofMinutes(25).toMillis());
            if (sessions.get(busy.id()) == null) {
                assertTrue(i * 25 >= 12 * 60 - 25, "expired only near the absolute limit, after " + i * 25 + " minutes");
                return;
            }
        }
        throw new AssertionError("an always-active session must still expire after 12 hours");
    }

    @Test
    void sessionsCanBeEndedAndTokensCompared() {
        SessionManager sessions = new SessionManager(Duration.ofMinutes(30), Duration.ofHours(12));
        AuthStore.User user = new AuthStore.User("ana", AuthStore.ALUMNI, "Ana", "a@e.ca", "", "");
        SessionManager.Session a = sessions.create(user);
        SessionManager.Session b = sessions.create(user);
        sessions.invalidate(a.id());
        assertNull(sessions.get(a.id()));
        sessions.invalidateUser("ANA");
        assertNull(sessions.get(b.id()));
        assertEquals(0, sessions.size());
        assertTrue(SessionManager.sameToken("abc", "abc"));
        assertFalse(SessionManager.sameToken("abc", "abd"));
        assertFalse(SessionManager.sameToken("", ""));
        assertFalse(SessionManager.sameToken("abc", null));
    }

    @Test
    void throttleLocksAUsernameAfterRepeatedFailuresThenReleasesIt() {
        AtomicLong now = new AtomicLong(0);
        LoginThrottle throttle = new LoginThrottle(5, 300_000, now::get);
        for (int i = 0; i < 4; i++) {
            throttle.failed("u:ana", "ip:1");
        }
        assertEquals(0, throttle.retryAfterSeconds("u:ana", "ip:1"));
        throttle.failed("u:ana", "ip:1");
        assertEquals(300, throttle.retryAfterSeconds("u:ana", "ip:1"));
        assertEquals(0, throttle.retryAfterSeconds("u:bob"), "other users are not affected");
        now.set(300_000);
        assertEquals(0, throttle.retryAfterSeconds("u:ana"));
        throttle.failed("u:ana");
        throttle.succeeded("u:ana");
        assertEquals(0, throttle.retryAfterSeconds("u:ana"));
    }

    // ---------------------------------------------------------------- applications

    private static Clock ticking() {
        AtomicLong seconds = new AtomicLong(Instant.parse("2026-11-29T12:00:00Z").getEpochSecond());
        return new Clock() {
            @Override public ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return Instant.ofEpochSecond(seconds.getAndIncrement()); }
        };
    }

    @Test
    void applicationsAreValidatedAndOnePerProgram(@TempDir Path dir) throws Exception {
        ApplicationStore store = new ApplicationStore(dir.resolve("applications.csv"), ticking());
        Map<String, String> bad = application();
        bad.put("gpa", "5.1");
        bad.put("phone", "123");
        ApplicationStore.Outcome invalid = store.submit("ana", "UW0000000001", "windsor", "Master of Ice", bad);
        assertEquals(List.of("phone", "gpa"), List.copyOf(invalid.errors().keySet()));
        assertTrue(store.all().isEmpty());

        ApplicationStore.Outcome first = store.submit("ana", "UW0000000001", "windsor", "Master of Ice", application());
        assertTrue(first.ok());
        assertEquals("APP-00001", first.application().id());
        assertEquals("5192533000", first.application().phone());
        assertEquals("(519) 253-3000", first.application().formattedPhone());

        ApplicationStore.Outcome again = store.submit("ana", "UW0000000001", "windsor", "Master of Ice", application());
        assertFalse(again.ok());
        assertTrue(again.errors().get("form").contains("APP-00001"));
        assertTrue(store.submit("bob", "UW0000000001", "windsor", "Master of Ice", application()).ok(),
                "another alumnus can apply to the same program");

        assertEquals("", store.withdraw("APP-00001", "ana"));
        assertTrue(store.submit("ana", "UW0000000001", "windsor", "Master of Ice", application()).ok(),
                "a withdrawn application no longer blocks a new one");
        assertEquals(List.of("APP-00003", "APP-00001"), store.forUser("ana").stream().map(ApplicationStore.Application::id).toList());
    }

    @Test
    void concurrentDuplicateSubmissionsCreateOneApplication(@TempDir Path dir) throws Exception {
        ApplicationStore store = new ApplicationStore(dir.resolve("applications.csv"));
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Boolean>> tasks = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                tasks.add(() -> store.submit("ana", "UW0000000001", "windsor", "Master of Ice", application()).ok());
            }
            int created = 0;
            for (Future<Boolean> result : pool.invokeAll(tasks)) {
                if (result.get()) {
                    created++;
                }
            }
            assertEquals(1, created);
            assertEquals(1, store.all().size());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void advisorDecisionsFollowTheAllowedSteps(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("applications.csv");
        ApplicationStore store = new ApplicationStore(file, ticking());
        store.submit("ana", "UW0000000001", "windsor", "Master of Ice", application());
        assertEquals("", store.decide("APP-00001", ApplicationStore.UNDER_REVIEW, ""));
        assertEquals("", store.decide("APP-00001", ApplicationStore.ACCEPTED, "Welcome, aboard"));
        assertTrue(store.decide("APP-00001", ApplicationStore.REJECTED, "").contains("cannot be marked"));
        assertTrue(store.withdraw("APP-00001", "ana").contains("Only a submitted"));
        assertEquals("That application does not exist.", store.withdraw("APP-00001", "bob"));
        assertEquals("That application does not exist.", store.decide("APP-09999", ApplicationStore.ACCEPTED, ""));
        assertEquals(1, store.countsByStatus().get(ApplicationStore.ACCEPTED));

        ApplicationStore reloaded = new ApplicationStore(file);
        reloaded.load();
        ApplicationStore.Application saved = reloaded.byId("APP-00001");
        assertEquals(ApplicationStore.ACCEPTED, saved.status());
        assertEquals("Welcome, aboard", saved.note());
        assertTrue(saved.statement().startsWith("I want to study glaciers"));
        assertTrue(reloaded.submit("cy", "UW0000000002", "windsor", "Master of Snow", application()).application().id()
                .equals("APP-00002"), "numbering continues after a reload");
    }

    @Test
    void legacyApplicationFileIsMigrated(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("applications.csv");
        Files.writeString(file, "programId,username,statement,status,createdAt\n"
                + "VGMMDS,student,Old statement,pending,2025-01-01T00:00:00\n"
                + "VGMMDS,student,Bad row,unknown,2025-01-01T00:00:00\n");
        ApplicationStore store = new ApplicationStore(file);
        store.load();
        assertEquals(1, store.all().size());
        assertEquals(ApplicationStore.SUBMITTED, store.all().get(0).status());
        assertTrue(Files.readString(file).startsWith("id,programId"), "the file is rewritten in the new format");
    }
}
