package finder.crawl;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * How the live UBC crawl gets a ChromeDriver.
 *
 * <ol>
 *   <li>An explicit path wins: the {@code webdriver.chrome.driver} property, then {@code CHROMEDRIVER},
 *       then {@code CHROME_DRIVER_PATH}.</li>
 *   <li>Otherwise, when Google Chrome or Chromium is installed, {@link #resolve()} returns
 *       {@link #SELENIUM_MANAGER}: Selenium (4.6 and later, this build uses 4.27) then finds or downloads
 *       the matching driver itself, so nobody has to install one by hand.</li>
 *   <li>Otherwise null, and the UBC source keeps its HTTP listing-crawl fallback.</li>
 * </ol>
 *
 * {@code -Dfinder.seleniumManager=false} (or {@code FINDER_SELENIUM_MANAGER=false}) turns step 2 off.
 * The offline portal never calls this.
 */
public final class DriverConfig {
    /** Marker for "no explicit driver path: let Selenium Manager pick one". */
    public static final String SELENIUM_MANAGER = "selenium-manager";

    private static final String[] CHROME_NAMES = {"google-chrome", "google-chrome-stable", "chromium", "chromium-browser", "chrome"};
    private static final String[] CHROME_PATHS = {
            "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
            "/Applications/Chromium.app/Contents/MacOS/Chromium",
            "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe",
            "C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe"};

    private DriverConfig() {}

    public static String resolve() {
        String managerSetting = firstNonBlank(System.getProperty("finder.seleniumManager"), System.getenv("FINDER_SELENIUM_MANAGER"));
        boolean managerAllowed = managerSetting == null || !managerSetting.equalsIgnoreCase("false");
        return resolveValue(
                System.getProperty("webdriver.chrome.driver"),
                System.getenv("CHROMEDRIVER"),
                System.getenv("CHROME_DRIVER_PATH"),
                managerAllowed && chromeInstalled());
    }

    /** The explicitly configured driver path, or null. */
    public static String resolveValue(String property, String envChromedriver, String envPath) {
        return firstNonBlank(property, envChromedriver, envPath);
    }

    /** As {@link #resolveValue(String, String, String)}, falling back to Selenium Manager when Chrome is installed. */
    public static String resolveValue(String property, String envChromedriver, String envPath, boolean useSeleniumManager) {
        String chosen = resolveValue(property, envChromedriver, envPath);
        if (chosen != null) {
            return chosen;
        }
        return useSeleniumManager ? SELENIUM_MANAGER : null;
    }

    public static boolean usesSeleniumManager(String resolved) {
        return SELENIUM_MANAGER.equals(resolved);
    }

    /** True when a Chrome or Chromium browser is on the PATH, at a usual install location, or in CHROME_BIN. */
    public static boolean chromeInstalled() {
        String bin = System.getenv("CHROME_BIN");
        if (bin != null && !bin.isBlank() && Files.isExecutable(Path.of(bin.trim()))) {
            return true;
        }
        String path = System.getenv("PATH");
        if (path != null) {
            for (String dir : path.split(java.io.File.pathSeparator)) {
                for (String name : CHROME_NAMES) {
                    if (!dir.isBlank() && (Files.isExecutable(Path.of(dir, name)) || Files.isExecutable(Path.of(dir, name + ".exe")))) {
                        return true;
                    }
                }
            }
        }
        for (String candidate : CHROME_PATHS) {
            if (Files.isExecutable(Path.of(candidate))) {
                return true;
            }
        }
        return false;
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}
