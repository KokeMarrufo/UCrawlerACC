package finder.sources.ubc;

import finder.crawl.CrawlReport;
import finder.crawl.Program;
import org.openqa.selenium.By;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.NoSuchSessionException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.WindowType;
import finder.crawl.DriverConfig;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The UBC listing is filtered with "Chosen" dropdown widgets and AJAX, so this crawler drives a
 * real Chrome through Selenium: keyword search, faculty and degree filters, pagination, and one
 * detail page per program in a second tab.
 *
 * <p>Error handling: each faculty/degree filter runs in its own try block, so one failed filter
 * does not end the crawl; each detail page is retried; the browser is always quit in a
 * {@code finally}; and the caller ({@link UbcSource}) only replaces the CSV when at least one
 * program was collected.
 */
public class UbcSeleniumCrawler {

    // Keyword typed into the "Search Programs" text box
    static final String SEARCH_KEYWORD = "computer science";

    // We crawl Master's programs from these faculties and combine them into one CSV.
    // The faculty dropdown only takes one value, so the filter runs once per faculty.
    // I chose these two faculties as they are the closest to MAC (Master of Applied Computing) related programs in UBC
    static final String[] FACULTIES = {"Faculty of Science", "Faculty of Applied Science"};

    // The listing page exposes "Master's" and "Doctoral". Doctoral is the PhD level.
    // There is no dropdown label spelled "PhD".
    public static final String[] DEGREE_LEVELS = {"Master's", "Doctoral"};

    static final String LISTING_URL = "https://www.grad.ubc.ca/prospective-students/graduate-degree-programs";

    static final int DETAIL_ATTEMPTS = 2;

    private UbcSeleniumCrawler() {}

    /**
     * Runs the full Selenium crawl. Never throws for a single bad page or filter; those are
     * recorded in {@code report}. Returns whatever was collected, possibly an empty list.
     */
    public static List<Program> crawl(String driverPath, boolean headless, Path pagesDir,
                                      CrawlReport report, Consumer<String> log) {
        return crawl(driverPath, headless, pagesDir, Integer.MAX_VALUE, null, report, log);
    }

    /**
     * As above, but stops after {@code maxPages} programs (the crawl's --max-pages), so a demo run
     * visits only a few detail pages, and stops early when {@code cancelled} is set. Each detail
     * page Selenium opens and saves counts as a fetched page in the report.
     */
    public static List<Program> crawl(String driverPath, boolean headless, Path pagesDir, int maxPages,
                                      java.util.concurrent.atomic.AtomicBoolean cancelled,
                                      CrawlReport report, Consumer<String> log) {
        int limit = Math.max(1, maxPages);
        if (DriverConfig.usesSeleniumManager(driverPath)) {
            // No driver path configured: Selenium Manager finds (or downloads) the driver matching Chrome.
            log.accept("UBC: no ChromeDriver path configured, Selenium Manager will provide one.");
        } else {
            System.setProperty("webdriver.chrome.driver", driverPath);
        }
        List<Program> programs = new ArrayList<>(); //an empty list that collects every program from all faculties
        WebDriver driver = null;
        try {
            ChromeOptions options = new ChromeOptions();
            if (headless) {
                options.addArguments("--headless=new");
            }
            // Opens a new chrome window that selenium controls
            driver = new ChromeDriver(options);
            // Wide window so the desktop table layout is shown, not the mobile one
            //UBC has a responsive design so if the page is shown at the regular size chromedriver uses to open pages
            //it might trigger the responsive card view
            driver.manage().window().setSize(new Dimension(1920, 1080));
            // Maximum wait time of 10 seconds, it waits for things to appear and gives up after 10 seconds
            WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(10));

            driver.get(LISTING_URL); //opens the UBC program list page

            // ---- Interaction phase: use the search text box and its button ----
            try {
                PageInteractions.keywordSearch(driver, wait, SEARCH_KEYWORD);
            } catch (WebDriverException e) {
                // The keyword search is only a demonstration of the form; the filters below still work
                report.failure(LISTING_URL, "keyword search failed: " + firstLine(e));
            }

            // ---- Listing phase: filter by each faculty and degree level, then read every page of results ----
            Set<String> seenUrls = new HashSet<>();
            listing:
            for (String faculty : FACULTIES) {
                for (String level : DEGREE_LEVELS) {
                    if (programs.size() >= limit || isCancelled(cancelled)) {
                        break listing;
                    }
                    try {
                        // The filter refreshes the table with AJAX and leaves the dropdowns unusable,
                        // so we need to start from a fresh copy of the listing page for each faculty
                        driver.get(LISTING_URL);
                        PageInteractions.applyFilters(driver, wait, faculty, level);
                        int before = programs.size();
                        crawlListing(driver, wait, programs, seenUrls, limit); // reads the table and keeps clicking next
                        log.accept(faculty + " / " + level + ": " + (programs.size() - before) + " programs");
                    } catch (NoSuchSessionException e) {
                        throw e;
                    } catch (WebDriverException e) {
                        // One filter failing (a renamed option, a slow page) should not lose the others
                        report.failure(LISTING_URL, faculty + " / " + level + " failed: " + firstLine(e));
                    }
                }
            }
            if (programs.size() > limit) {
                programs.subList(limit, programs.size()).clear();
                report.note("UBC listing stopped at the limit of " + limit + " program(s).");
            }
            log.accept("Total programs collected: " + programs.size());

            // ---- Detail phase: visit each program page in a separate tab ----
            driver.switchTo().newWindow(WindowType.TAB);
            for (int i = 0; i < programs.size(); i++) {
                if (isCancelled(cancelled)) {
                    report.note("Cancelled during the UBC detail pages.");
                    break;
                }
                Program p = programs.get(i);
                if (p.getUrl().isEmpty()) continue; //if the program doesn't have a detail's url we skip it
                boolean done = false;
                for (int attempt = 1; attempt <= DETAIL_ATTEMPTS && !done; attempt++) {
                    try {
                        DetailScraper.scrape(driver, wait, p, pagesDir);
                        report.fetched(attempt);
                        report.pageSaved();
                        log.accept("Detail " + (i + 1) + "/" + programs.size() + ": " + p.getName());
                        done = true;
                    } catch (NoSuchSessionException e) {
                        throw e;
                    } catch (WebDriverException e) {
                        if (attempt == DETAIL_ATTEMPTS) {
                            report.failure(p.getUrl(), "detail page failed: " + firstLine(e));
                        }
                    }
                }
                Thread.sleep(1000); // short pause between requests to avoid going too heavy on UBC's server
            }
        } catch (NoSuchSessionException e) {
            // The browser is gone, stop here but still return what we have
            report.failure(LISTING_URL, "browser session ended; keeping " + programs.size() + " program(s)");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            report.note("Interrupted; keeping " + programs.size() + " program(s).");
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
        return programs;
    }

    /**
     * Reads the current results table, then keeps clicking Next until the last page.
     * Receives the web driver as parameter
     * wait: will allow us to wait for something to happen or 10 seconds before giving up
     * programs: the list where each program found gets added
     */
    public static void crawlListing(WebDriver driver, WebDriverWait wait, List<Program> programs, Set<String> seenUrls) {
        crawlListing(driver, wait, programs, seenUrls, Integer.MAX_VALUE);
    }

    /** As above, but stops paging once {@code limit} programs have been collected. */
    public static void crawlListing(WebDriver driver, WebDriverWait wait, List<Program> programs, Set<String> seenUrls,
                                    int limit) {
        while (programs.size() < limit) {
            // find the table element
            WebElement table = driver.findElement(By.cssSelector("table"));

            // method to read every row of the current table of the page being shown
            readPage(driver, programs, seenUrls);

            // It checks if there is still a next button on the page
            //So if nextLinks is empty it means the findElements couldn't find the button so it must be the last page
            List<WebElement> nextLinks = driver.findElements(By.cssSelector(".visible-desktop li.pager__item--next a"));
            if (nextLinks.isEmpty()) {
                break; // last page, no Next link
            }

            // Click on the next button
            nextLinks.get(0).click();
            //I wait until the previous table is gone from the page, so we know the click worked and the page is loading
            wait.until(ExpectedConditions.stalenessOf(table));
            //I  wait until the contents specifically the body of the new table is visible before proceeding
            wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("table tbody tr")));
        }
    }

    /**
     * Reads every row of the program table on the current page and adds
     * one Program object per row to the list. It only reads text and links,
     * it never leaves the page, so the pagination loop keeps working.
     */
    public static void readPage(WebDriver driver, List<Program> programs, Set<String> seenUrls) {
        //First we find our table element
        WebElement table = driver.findElement(By.cssSelector("table"));
        //Then we create a list of rows contained on the table
        List<WebElement> rows = table.findElements(By.cssSelector("tbody tr"));

        //We loop each row that we obtained on the table
        for (WebElement row : rows) {
            // get all the cells (td tags) in this row and put them in a list
            List<WebElement> cells = row.findElements(By.tagName("td"));

            // Skip any row that doesn't have the 3 expected columns
            //just a safeguard in case a row is corrupted
            if (cells.size() < 3) {
                continue;
            }

            //the first column is the specialization
            String specialization = cells.get(0).getText().trim();
            // Also get the faculty column which is at index 2
            String faculty = cells.get(2).getText().trim();

            // The program name cell contains a link to the detail page
            List<WebElement> links = cells.get(1).findElements(By.tagName("a"));
            String name = cells.get(1).getText().trim();
            //if the links list is empty we just pass an empty string
            //if not we pass the href value, which is the one that contains the URL
            String url = links.isEmpty() ? "" : links.get(0).getAttribute("href");

            // A program listed under two filters is kept once
            if (url != null && !url.isEmpty() && !seenUrls.add(url)) {
                continue;
            }
            Program program = new Program(specialization, name, faculty, url);
            program.setUniversityId("ubc");
            programs.add(program);
        }
    }

    private static boolean isCancelled(java.util.concurrent.atomic.AtomicBoolean cancelled) {
        return cancelled != null && cancelled.get();
    }

    private static String firstLine(Exception e) {
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        int newline = message.indexOf('\n');
        return newline > 0 ? message.substring(0, newline) : message;
    }
}
