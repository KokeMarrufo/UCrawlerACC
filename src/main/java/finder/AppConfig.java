package finder;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Every runtime setting in one place. Each value is read from a JVM system property first,
 * then an environment variable, then a default, so nothing depends on one machine's paths:
 *
 * <pre>
 * setting              -D property              environment variable       default
 * data folder          finder.data              FINDER_DATA                data
 * page snapshots       finder.pages             FINDER_PAGES               &lt;data&gt;/pages
 * portal host          portal.host              PORTAL_HOST                127.0.0.1 (0.0.0.0 to share on a LAN)
 * portal port          portal.port              PORTAL_PORT                8747
 * session idle minutes portal.sessionMinutes    PORTAL_SESSION_MINUTES     30
 * admin password       finder.adminPassword     FINDER_ADMIN_PASSWORD      Advisor#2026
 * demo alumni password finder.demoPassword      FINDER_DEMO_PASSWORD       Alumni#2026
 * crawl delay (ms)     finder.crawlDelay        FINDER_CRAWL_DELAY_MS      700
 * crawl page limit     finder.maxPages          FINDER_MAX_PAGES           400
 * ChromeDriver (UBC)   webdriver.chrome.driver  CHROMEDRIVER / CHROME_DRIVER_PATH  Selenium Manager if Chrome is installed
 * Selenium Manager     finder.seleniumManager   FINDER_SELENIUM_MANAGER    true
 * demo applications    finder.seedDemo          FINDER_SEED_DEMO           true
 * </pre>
 */
public final class AppConfig {
    /** Deadlines, "days left" and every time shown in the portal use the course's time zone. */
    public static final ZoneId ZONE = ZoneId.of("America/Toronto");
    public static final String DEFAULT_ADMIN_PASSWORD = "Advisor#2026";
    public static final String DEFAULT_DEMO_PASSWORD = "Alumni#2026";

    private AppConfig() {}

    /** Today's date in {@link #ZONE}, whatever the server's own time zone is. */
    public static LocalDate today() {
        return LocalDate.now(ZONE);
    }

    public static Path dataDir() {
        return Path.of(value("finder.data", "FINDER_DATA", "data"));
    }

    public static Path pagesDir() {
        String override = value("finder.pages", "FINDER_PAGES", "");
        return override.isBlank() ? dataDir().resolve("pages") : Path.of(override);
    }

    public static String host() {
        return value("portal.host", "PORTAL_HOST", "127.0.0.1");
    }

    public static int port() {
        return intValue("portal.port", "PORTAL_PORT", 8747, 0, 65_535);
    }

    public static int sessionMinutes() {
        return intValue("portal.sessionMinutes", "PORTAL_SESSION_MINUTES", 30, 1, 24 * 60);
    }

    public static String adminPassword() {
        return value("finder.adminPassword", "FINDER_ADMIN_PASSWORD", DEFAULT_ADMIN_PASSWORD);
    }

    public static String demoPassword() {
        return value("finder.demoPassword", "FINDER_DEMO_PASSWORD", DEFAULT_DEMO_PASSWORD);
    }

    public static long crawlDelayMillis() {
        return intValue("finder.crawlDelay", "FINDER_CRAWL_DELAY_MS", 700, 0, 60_000);
    }

    /** Seed three demo applications (one copied) on start so the advisor desk shows the overlap check. */
    public static boolean seedDemoApplications() {
        return !"false".equalsIgnoreCase(value("finder.seedDemo", "FINDER_SEED_DEMO", "true"));
    }

    public static int maxPages() {
        return intValue("finder.maxPages", "FINDER_MAX_PAGES", 400, 1, 10_000);
    }

    static String value(String property, String env, String fallback) {
        String fromProperty = System.getProperty(property);
        if (fromProperty != null && !fromProperty.isBlank()) {
            return fromProperty.trim();
        }
        String fromEnv = System.getenv(env);
        if (fromEnv != null && !fromEnv.isBlank()) {
            return fromEnv.trim();
        }
        return fallback;
    }

    /** A malformed or out-of-range number falls back to the default with a warning instead of crashing startup. */
    static int intValue(String property, String env, int fallback, int min, int max) {
        String raw = value(property, env, Integer.toString(fallback));
        try {
            int parsed = Integer.parseInt(raw);
            if (parsed < min || parsed > max) {
                System.err.println("Ignoring " + property + "=" + raw + " (allowed " + min + ".." + max + "); using " + fallback);
                return fallback;
            }
            return parsed;
        } catch (NumberFormatException ex) {
            System.err.println("Ignoring " + property + "=" + raw + " (not a number); using " + fallback);
            return fallback;
        }
    }
}
