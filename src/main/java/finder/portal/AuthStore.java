package finder.portal;

import finder.crawl.AtomicFiles;
import finder.regex.FieldValidator;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Local accounts in a tab-separated file.
 *
 * <p>Passwords are stored as PBKDF2-HMAC-SHA256 hashes with a random 16-byte salt. Accounts from
 * the previous version (salted SHA-256, role "student") still load, are treated as alumni, and are
 * re-hashed with PBKDF2 the next time they sign in. Two accounts are seeded on first start: an
 * alumni demo account and an advisor (admin); their passwords come from configuration, and the old
 * "student/student" and "admin/admin" defaults are disabled if a previous run left them behind.
 */
public final class AuthStore {
    public static final String ALUMNI = "alumni";
    public static final String ADMIN = "admin";
    public static final String LEGACY_STUDENT = "student";
    public static final String DEMO_USER = "alumni";
    public static final String ADVISOR_USER = "advisor";
    public static final int DEFAULT_ITERATIONS = 120_000;

    private static final String HEADER = "# username\trole\tfull_name\temail\tphone\tgraduation\talgorithm\titerations\tsalt\thash\tcreated";
    private static final HexFormat HEX = HexFormat.of();

    private final Path file;
    private final int iterations;
    private final Map<String, Account> accounts = new LinkedHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final byte[] dummySalt = new byte[16];

    public AuthStore(Path file) {
        this(file, DEFAULT_ITERATIONS);
    }

    public AuthStore(Path file, int iterations) {
        this.file = file;
        this.iterations = Math.max(1_000, iterations);
        random.nextBytes(dummySalt);
    }

    public synchronized void load() throws IOException {
        accounts.clear();
        if (file == null || Files.notExists(file)) {
            return;
        }
        int lineNumber = 0;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            lineNumber++;
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] parts = line.split("\t", -1);
            Account account = null;
            if (parts.length == 4) {
                account = new Account(parts[0], role(parts[1]), parts[0], "", "", "", "sha256", 1, parts[2], parts[3], "");
            } else if (parts.length == 11) {
                try {
                    account = new Account(parts[0], role(parts[1]), parts[2], parts[3], parts[4], parts[5], parts[6],
                            Integer.parseInt(parts[7]), parts[8], parts[9], parts[10]);
                } catch (NumberFormatException ex) {
                    account = null;
                }
            }
            if (account == null || account.username().isBlank()) {
                System.err.println("Skipping malformed account line " + lineNumber + " in " + file.getFileName());
                continue;
            }
            accounts.put(key(account.username()), account);
        }
    }

    /** Creates the demo alumni and advisor accounts if missing, and disables the old default passwords. */
    public synchronized void ensureSeed(String demoPassword, String advisorPassword) throws IOException {
        boolean changed = false;
        for (String legacy : List.of(LEGACY_STUDENT, ADMIN)) {
            Account existing = accounts.get(legacy);
            if (existing != null && verify(existing, legacy)) {
                accounts.remove(legacy);
                System.err.println("Disabled the legacy '" + legacy + "' account that still used its default password.");
                changed = true;
            }
        }
        if (!accounts.containsKey(DEMO_USER)) {
            accounts.put(DEMO_USER, create(DEMO_USER, ALUMNI, "Demo Alumnus", "alumni@example.com", "5192533000",
                    "2024-04", demoPassword));
            changed = true;
        }
        if (!accounts.containsKey(ADVISOR_USER)) {
            accounts.put(ADVISOR_USER, create(ADVISOR_USER, ADMIN, "Graduate Advisor", "advisor@example.com", "",
                    "", advisorPassword));
            changed = true;
        }
        if (changed) {
            save();
        }
    }

    /** Returns the user when the password matches, otherwise null. Takes the same time for unknown users. */
    public synchronized User login(String username, String password) {
        if (username == null || password == null || password.isEmpty() || password.length() > 200) {
            return null;
        }
        Account account = accounts.get(key(username));
        if (account == null) {
            pbkdf2(password, dummySalt, iterations);
            return null;
        }
        if (!verify(account, password)) {
            return null;
        }
        if (!"pbkdf2".equals(account.algorithm()) || account.iterations() < iterations) {
            Account upgraded = withPassword(account, password);
            accounts.put(key(account.username()), upgraded);
            try {
                save();
            } catch (IOException ex) {
                accounts.put(key(account.username()), account);
                System.err.println("Could not upgrade the password hash for " + account.username() + ": " + ex.getMessage());
            }
        }
        return account.user();
    }

    public synchronized User user(String username) {
        Account account = username == null ? null : accounts.get(key(username));
        return account == null ? null : account.user();
    }

    public synchronized int size() {
        return accounts.size();
    }

    /**
     * Registers an alumni account from the sign-up form. Every field is checked with the regex
     * validators first; the returned map is keyed by field name and empty on success.
     */
    public synchronized Registration register(Map<String, String> form, LocalDate today) throws IOException {
        Map<String, String> errors = new LinkedHashMap<>(FieldValidator.validateSignup(form, today));
        String username = form.getOrDefault("username", "").trim();
        if (!errors.containsKey("username") && accounts.containsKey(key(username))) {
            errors.put("username", "That username is already taken.");
        }
        String email = form.getOrDefault("email", "").trim();
        if (!errors.containsKey("email")) {
            for (Account account : accounts.values()) {
                if (account.email().equalsIgnoreCase(email)) {
                    errors.put("email", "An account already uses that email.");
                    break;
                }
            }
        }
        if (!errors.isEmpty()) {
            return new Registration(null, errors);
        }
        Account account = create(username, ALUMNI, form.get("fullName").trim(), email,
                FieldValidator.normalizePhone(form.getOrDefault("phone", "")), form.get("graduation").trim(),
                form.get("password"));
        accounts.put(key(username), account);
        try {
            save();
        } catch (IOException ex) {
            accounts.remove(key(username));
            throw ex;
        }
        return new Registration(account.user(), Map.of());
    }

    private Account create(String username, String role, String fullName, String email, String phone,
                           String graduation, String password) {
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        return new Account(username, role, clean(fullName), clean(email), clean(phone), clean(graduation), "pbkdf2",
                iterations, HEX.formatHex(salt), HEX.formatHex(pbkdf2(password, salt, iterations)),
                LocalDateTime.now(ZoneOffset.UTC).withNano(0).toString());
    }

    private Account withPassword(Account account, String password) {
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        return new Account(account.username(), account.role(), account.fullName(), account.email(), account.phone(),
                account.graduation(), "pbkdf2", iterations, HEX.formatHex(salt),
                HEX.formatHex(pbkdf2(password, salt, iterations)), account.created());
    }

    private static boolean verify(Account account, String password) {
        byte[] salt;
        byte[] expected;
        try {
            salt = HEX.parseHex(account.saltHex());
            expected = HEX.parseHex(account.hashHex());
        } catch (IllegalArgumentException ex) {
            return false;
        }
        byte[] actual = "pbkdf2".equals(account.algorithm())
                ? pbkdf2(password, salt, account.iterations())
                : sha256(salt, password);
        return expected.length > 0 && MessageDigest.isEqual(expected, actual);
    }

    static byte[] pbkdf2(String password, byte[] salt, int iterations) {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("PBKDF2WithHmacSHA256 is not available in this JDK", ex);
        } finally {
            spec.clearPassword();
        }
    }

    private static byte[] sha256(byte[] salt, String password) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt);
            digest.update(password.getBytes(StandardCharsets.UTF_8));
            return digest.digest();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }

    private void save() throws IOException {
        if (file == null) {
            return;
        }
        StringBuilder body = new StringBuilder(HEADER).append('\n');
        for (Account account : accounts.values()) {
            body.append(String.join("\t", account.username(), account.role(), account.fullName(), account.email(),
                    account.phone(), account.graduation(), account.algorithm(), Integer.toString(account.iterations()),
                    account.saltHex(), account.hashHex(), account.created())).append('\n');
        }
        AtomicFiles.write(file, body.toString());
    }

    private static String role(String raw) {
        return ADMIN.equals(raw) ? ADMIN : ALUMNI;
    }

    private static String key(String username) {
        return username.trim().toLowerCase(Locale.ROOT);
    }

    private static String clean(String value) {
        return value == null ? "" : value.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
    }

    public record User(String username, String role, String fullName, String email, String phone, String graduation) {
        public boolean isAdmin() {
            return ADMIN.equals(role);
        }

        public String displayName() {
            return fullName == null || fullName.isBlank() ? username : fullName;
        }

        public String firstName() {
            String name = displayName().trim();
            int space = name.indexOf(' ');
            return space > 0 ? name.substring(0, space) : name;
        }
    }

    public record Registration(User user, Map<String, String> errors) {
        public boolean ok() {
            return user != null;
        }
    }

    private record Account(String username, String role, String fullName, String email, String phone,
                           String graduation, String algorithm, int iterations, String saltHex, String hashHex,
                           String created) {
        User user() {
            return new User(username, role, fullName, email, phone, graduation);
        }
    }
}
