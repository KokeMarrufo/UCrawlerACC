package finder.sources.alberta;

import finder.crawl.Columns;
import finder.crawl.CrawlReport;
import finder.crawl.DriverConfig;
import finder.crawl.Program;
import org.openqa.selenium.By;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.ElementClickInterceptedException;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.NoSuchSessionException;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The University of Alberta's graduate program finder is a Coveo search page with 24 results per
 * page (about 300 programs). This crawler drives a real Chrome through Selenium to read them:
 * <ol>
 *   <li>open the listing and wait for the first results;</li>
 *   <li>for each value of the <em>Program Type</em> facet (Thesis Based, Course Based, Practicum
 *       Based), tick it, read every page of results by clicking the pager's Next button, then
 *       clear the facet;</li>
 *   <li>read each result card: credential, program type, subject and link, delivery mode labels,
 *       excerpt and faculty.</li>
 * </ol>
 * A program offered both thesis- and course-based appears under both facets; it is kept once and
 * its program types are merged ("Course Based or Thesis Based"), so it gets both tuition rates.
 * The detail pages themselves are plain HTML, so {@link AlbertaSource} fetches those over HTTP.
 *
 * <p>The browser identifies itself with the project's crawler user agent, the same one the HTTP
 * fetcher sends. Alberta's CDN refuses requests from an unnamed headless browser and accepts this
 * named crawler, which its robots.txt allows on these pages.
 *
 * <p>Error handling: each facet runs in its own try block, so one failed facet does not end the
 * crawl; if no facet works, the unfiltered results are read instead; a refused page (HTTP 403)
 * is reported, not retried; the browser is always quit in a {@code finally}.
 */
public final class AlbertaSeleniumCrawler {
    static final String LISTING_URL = "https://www.ualberta.ca/en/graduate-programs/index.html";
    private static final String TYPE_FACET = "@ua__program_type";
    private static final String[] PROGRAM_TYPES = {"Thesis Based", "Course Based", "Practicum Based"};

    private static final By RESULT = By.cssSelector(".CoveoResultList .CoveoResult");
    private static final By NEXT_PAGE = By.cssSelector(".CoveoPager li.coveo-pager-next");
    private static final Pattern TYPE_DASH = Pattern.compile("\\s*[\\u2013\\u2014]\\s*|\\s+-\\s+");

    private AlbertaSeleniumCrawler() {}

    /**
     * Runs the listing crawl and returns one {@link Program} per result card, at most {@code limit}.
     * Never throws for one bad facet or page; those are recorded in {@code report}.
     */
    public static List<Program> crawl(String driverPath, boolean headless, String userAgent, int limit,
                                      AtomicBoolean cancelled, CrawlReport report, Consumer<String> log) {
        int max = Math.max(1, limit);
        if (DriverConfig.usesSeleniumManager(driverPath)) {
            log.accept("Alberta: no ChromeDriver path configured, Selenium Manager will provide one.");
        } else {
            System.setProperty("webdriver.chrome.driver", driverPath);
        }
        List<Program> result = new ArrayList<>();
        Map<String, Program> seen = new HashMap<>();
        WebDriver driver = null;
        try {
            ChromeOptions options = new ChromeOptions();
            if (headless) {
                options.addArguments("--headless=new");
            }
            options.addArguments("--user-agent=" + userAgent);
            driver = new ChromeDriver(options);
            driver.manage().window().setSize(new Dimension(1920, 1080));
            WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(20));

            if (!openListing(driver, wait, report)) {
                return result;
            }
            int facetsRead = 0;
            for (String type : PROGRAM_TYPES) {
                if (result.size() >= max || isCancelled(cancelled)) {
                    break;
                }
                try {
                    selectFacetValue(driver, wait, type);
                    int before = result.size();
                    readAllPages(driver, wait, result, seen, max, cancelled);
                    log.accept("Alberta / " + type + ": " + (result.size() - before) + " new programs");
                    facetsRead++;
                    clearFacet(driver, wait);
                } catch (NoSuchSessionException e) {
                    throw e;
                } catch (WebDriverException e) {
                    report.failure(LISTING_URL, "Program Type = " + type + " failed: " + firstLine(e));
                    if (!openListing(driver, wait, report)) {
                        return result;
                    }
                }
            }
            if (facetsRead == 0 && result.isEmpty() && !isCancelled(cancelled)) {
                report.note("Alberta: no Program Type filter could be applied, so the unfiltered results were read.");
                readAllPages(driver, wait, result, seen, max, cancelled);
            }
            if (result.size() >= max) {
                report.note("Alberta listing stopped at the limit of " + max + " program(s).");
            }
            log.accept("Alberta: " + result.size() + " programs read from the listing");
        } catch (NoSuchSessionException e) {
            report.failure(LISTING_URL, "browser session ended; keeping " + result.size() + " program(s)");
        } catch (WebDriverException e) {
            report.failure(LISTING_URL, "could not start or drive Chrome: " + firstLine(e));
        } finally {
            if (driver != null) {
                try {
                    driver.quit();
                } catch (WebDriverException ignored) {
                    // the browser already closed on its own
                }
            }
        }
        return result;
    }

    /** Loads the listing and waits for results. False (with a failure recorded) when the site refuses the page. */
    private static boolean openListing(WebDriver driver, WebDriverWait wait, CrawlReport report) {
        driver.get(LISTING_URL);
        String title = driver.getTitle() == null ? "" : driver.getTitle();
        if (title.contains("ERROR") || title.contains("403") || title.contains("Access Denied")) {
            report.failure(LISTING_URL, "the site refused the browser (" + title.trim() + ")");
            return false;
        }
        wait.until(ExpectedConditions.visibilityOfElementLocated(RESULT));
        return true;
    }

    /** Ticks one value of the Program Type facet and waits for the result list to be redrawn. */
    private static void selectFacetValue(WebDriver driver, WebDriverWait wait, String value) {
        By option = By.cssSelector(".CoveoFacet[data-field='" + TYPE_FACET + "'] li.coveo-facet-value[data-value='"
                + value + "']");
        String before = resultsSignature(driver);
        WebElement item = wait.until(ExpectedConditions.presenceOfElementLocated(option));
        List<WebElement> boxes = item.findElements(By.cssSelector(".coveo-facet-value-checkbox"));
        WebElement target = boxes.isEmpty() ? item : boxes.getFirst();
        click(driver, wait, target);
        waitForNewResults(wait, before);
    }

    /** Clears the Program Type facet with its eraser button so the next value starts from all results. */
    private static void clearFacet(WebDriver driver, WebDriverWait wait) {
        By eraser = By.cssSelector(".CoveoFacet[data-field='" + TYPE_FACET + "'] .coveo-facet-header-eraser");
        String before = resultsSignature(driver);
        click(driver, wait, wait.until(ExpectedConditions.presenceOfElementLocated(eraser)));
        waitForNewResults(wait, before);
    }

    /**
     * What the result list shows right now: the summary line ("Results 25-48 of 298") and the first
     * card's link. Coveo redraws the cards in place, so the old elements do not go stale; a filter
     * changes the total and a page change moves the range, so either one changes this signature.
     */
    private static String resultsSignature(WebDriver driver) {
        List<WebElement> summary = driver.findElements(By.cssSelector(".CoveoQuerySummary"));
        List<WebElement> link = driver.findElements(By.cssSelector(".CoveoResultList .CoveoResult a.CoveoResultLink"));
        return (summary.isEmpty() ? "" : text(summary.getFirst())) + " | "
                + (link.isEmpty() ? "" : String.valueOf(link.getFirst().getDomProperty("href")));
    }

    /** Waits until the result list differs from {@code before} and has cards again. */
    private static void waitForNewResults(WebDriverWait wait, String before) {
        wait.ignoring(StaleElementReferenceException.class).until(d -> {
            String now = resultsSignature(d);
            return !now.equals(before) && !d.findElements(RESULT).isEmpty();
        });
    }

    /**
     * Scrolls the element to the middle of the window and clicks it. The facets sit far down the
     * page and the site's sticky header or cookie notice can cover them; if the click is still
     * intercepted, the click is sent to the element directly.
     */
    private static void click(WebDriver driver, WebDriverWait wait, WebElement element) {
        ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView({block: 'center'});", element);
        try {
            wait.until(ExpectedConditions.elementToBeClickable(element)).click();
        } catch (ElementClickInterceptedException e) {
            ((JavascriptExecutor) driver).executeScript("arguments[0].click();", element);
        }
    }

    /** Reads the current page of results, then clicks Next until the last page, the limit or a cancel. */
    private static void readAllPages(WebDriver driver, WebDriverWait wait, List<Program> programs,
                                     Map<String, Program> seen, int limit, AtomicBoolean cancelled) {
        while (programs.size() < limit && !isCancelled(cancelled)) {
            readPage(driver, programs, seen, limit);
            List<WebElement> next = driver.findElements(NEXT_PAGE);
            if (next.isEmpty() || programs.size() >= limit || isCancelled(cancelled)) {
                return;
            }
            String before = resultsSignature(driver);
            // Coveo listens on the inner role="button" span, not on the list item around it.
            List<WebElement> button = next.getFirst().findElements(By.cssSelector("[role='button']"));
            click(driver, wait, button.isEmpty() ? next.getFirst() : button.getFirst());
            waitForNewResults(wait, before);
        }
    }

    /**
     * The program type after the dash in a card's headline: "Master of Accounting – Course Based"
     * gives "Course Based". Empty when the headline has no dash, so the credential is never taken
     * for the type.
     */
    public static String programType(String headline) {
        if (headline == null) {
            return "";
        }
        Matcher dash = TYPE_DASH.matcher(headline);
        return dash.find() ? headline.substring(dash.end()).trim() : "";
    }

    /**
     * Reads the result cards on the current page. Each card has, from top to bottom:
     * <ul>
     *   <li>a first paragraph with the credential in bold and the program type after a dash,
     *       e.g. "Master of Accounting – Course Based";</li>
     *   <li>the subject as a link to the program page ("Accounting"), followed by delivery-mode
     *       labels such as "On Campus";</li>
     *   <li>a short excerpt;</li>
     *   <li>a last paragraph with the faculty ("Alberta School of Business").</li>
     * </ul>
     */
    private static void readPage(WebDriver driver, List<Program> programs, Map<String, Program> seen, int limit) {
        for (WebElement card : driver.findElements(RESULT)) {
            List<WebElement> links = card.findElements(By.cssSelector("a.CoveoResultLink"));
            String url = links.isEmpty() ? null : links.getFirst().getDomProperty("href");
            if (url == null || url.isBlank()) {
                continue;
            }
            List<WebElement> paragraphs = card.findElements(By.tagName("p"));
            String type = "";
            if (!paragraphs.isEmpty()) {
                String headline = text(paragraphs.getFirst());
                type = programType(headline);
            }
            Program already = seen.get(url);
            if (already != null) {
                already.setDetail(Columns.PROGRAM_TYPE,
                        AlbertaSource.mergeTypes(already.getDetail(Columns.PROGRAM_TYPE), type));
                continue;
            }
            if (programs.size() >= limit) {
                return;
            }
            String subject = text(links.getFirst());
            String credential = "";
            String faculty = "";
            if (!paragraphs.isEmpty()) {
                credential = text(paragraphs.getFirst(), "strong");
                if (paragraphs.size() > 1) {
                    faculty = text(paragraphs.getLast());
                }
            }
            String modes = String.join(", ", card.findElements(By.cssSelector(".campus-label")).stream()
                    .map(AlbertaSeleniumCrawler::text).filter(mode -> !mode.isEmpty()).toList());

            Program program = new Program(subject, AlbertaSource.programName(credential, subject), faculty, url);
            program.setUniversityId("alberta");
            program.setDetail(Columns.ACADEMIC_UNIT, faculty);
            program.setDetail(Columns.MODE_OF_DELIVERY, modes);
            program.setDetail(Columns.PROGRAM_TYPE, type);
            program.setDetail(Columns.DEGREE, credential);
            program.setDetail(Columns.DESCRIPTION, text(card, ".CoveoExcerpt"));
            programs.add(program);
            seen.put(url, program);
        }
    }

    private static String text(WebElement parent, String css) {
        List<WebElement> found = parent.findElements(By.cssSelector(css));
        return found.isEmpty() ? "" : text(found.getFirst());
    }

    // textContent works on hidden elements too, unlike getText(). Non-breaking spaces become spaces.
    private static String text(WebElement element) {
        String raw = element.getDomProperty("textContent");
        return raw == null ? "" : raw.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
    }

    private static boolean isCancelled(AtomicBoolean cancelled) {
        return cancelled != null && cancelled.get();
    }

    private static String firstLine(Exception e) {
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        int newline = message.indexOf('\n');
        return newline > 0 ? message.substring(0, newline) : message;
    }
}
