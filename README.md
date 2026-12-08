# Graduate Program Finder

COMP 8547 final project. Graduate Program Finder is a web portal for **alumni** looking for a graduate program at five Canadian universities: UBC, the University of Toronto, the University of Alberta, the University of Windsor and McGill. Alumni search the official program pages, compare programs that fit their budget and interests, and apply. Advisors review the applications and keep the program data up to date.

The data is already in the repository: 408 programs and 406 parsed program pages, so the demo needs no network connection and no browser driver.

## Run it (one command)

Requirements: JDK 21 and Maven 3.8 or newer.

```bash
mvn -q compile exec:java
```

Then open <http://127.0.0.1:8747/>.

| Role | Username | Password |
|---|---|---|
| Alumni (demo) | `alumni` | `Alumni#2026` |
| Advisor | `advisor` | `Advisor#2026` |

Alumni can also create their own account on the landing page. The old `admin`/`admin` account is disabled at startup. Accounts, applications and search history are created on first run in `data/users.tsv`, `data/applications.csv` and `data/search-*.tsv`. These files are git-ignored, so deleting them resets the demo.

**Locked out during the demo?** Five wrong passwords for one username within five minutes lock that username for the rest of the five minutes (thirty failures lock the IP address). The lock is kept in memory only, so either wait five minutes or stop the portal (Ctrl+C) and start it again; nothing on disk needs deleting. The accounts themselves are not affected.

**Eclipse:** File → Import → Maven → Existing Maven Projects, then run `finder.portal.PortalServer` as a Java application.
**VS Code:** use the launch configuration *Graduate Program Finder portal*.

## Tests

```bash
mvn test
```

There are 326 JUnit 5 tests. None of them touch the network: the crawler tests use a fake site and a local HTTP server, and the portal tests start a real server on a free port with a temporary data folder.

## Demo walkthrough (the whole flow, about 7 minutes)

Every course feature appears as part of what an alumnus is doing; none of them has its own page or tab. Screenshots of each step are in [`docs/screenshots/`](docs/screenshots/).

1. **Landing page.** Sign in as `alumni` / `Alumni#2026`. The sign-up form beside it checks each field as you type (username, email, password strength, graduation month).
2. **Search page.** Beside the search box are *Your recent searches* and *Trending with alumni*, the most searched words with their counts (search frequency). Type `mach`: the dropdown completes the word from the page text and shows how often each completion appears (word completion). After a few searches, clicking the empty box lists your recent searches in the same dropdown.
3. Type `enginering` or `machne lea`. The dropdown offers *Did you mean engineering* / *machine learning* while you type (spell checking). Submit `machine lerning` or `enginering`: a word that appears on no page (or is a probable typo of a far more common word) is corrected, so the search runs on *machine learning* / *engineering* and says so, with a link to search the original wording anyway. Words from markup or code, such as `<script>alert(1)</script>`, are never corrected.
4. Click *Search for enginering anyway*, or search `enginering desgn` that way. No program matches, so the page lists *Did you mean one of these?* alternatives for each misspelled word from the page vocabulary, closest first (hover a chip to see how many letters differ). A word with nothing within two edits, such as `xyzzyq`, says so.
5. **Results.** Pick a university in the filter and search `data science`. Each card shows how many times each word appears on that program's page, counted with Knuth–Morris–Pratt over the page text (frequency count), the requirements read from the page, and the next deadline. Open **Why this rank?** on a card to see the signals behind the order (page ranking: occurrences, matched words and phrase hits are counted with KMP on each candidate page). Switch the sort to *Best value*: the closest matches stay first and are ordered by tuition, minimum time and offer rate. A *Recent:* row of chips sits under the search bar.
6. **Fits my budget**, on the same results page. Open the panel above the results, set a yearly tuition budget (e.g. `20000`, domestic fees), *Master's*, and tick *Deadline not passed yet*. The same search comes back filtered: the line above the results says what was left out and why ("left out 49 different level, 19 deadline passed, 13 over budget" for `data science`), the sort switches to *Fits my budget* (closest matches first, then the fit score), each card gets a *% fit* pill and its breakdown under *Why this rank?*, and *Compare universities* shows the best match per university. Clear the search words and keep the filters to list every program that fits.
7. **Compare programs side by side.** Tick **Compare** on two to four result cards (picks are kept while you move between result pages and searches, and show in the tray pinned to the bottom of the window), then press **Compare selected**. The same results reload with the comparison open as an expandable panel under the tray (no separate page). Each program gets a column: university, degree type, department / faculty, format, delivery, first-year tuition, minimum time, next deadline, description and the page's main topics (keywords). Every row is marked *same* or *differs*, the lowest tuition and shortest time are tagged, and keywords are coloured by whether every program, some, or only this one focuses on them. Below the table, *What they have in common* and *Where they differ* sum it up in sentences, and *How alike are the pages?* scores each pair. Try `civil engineering`, then compare UBC's MEng and MASc with U of T's MEng; switch *International students* to see international fees. Each program in *Same program at other universities* also has a *Compare side by side* link, which opens the same panel inside that section of the program page.
8. **Program page.** Open a result. *From the official page* lists the deadlines, the fees as one labelled line each (*Application fee $120.75 · $168.25*, *Program fee …*, *Deposit requirement $3,000*), admission requirements, emails (including ones written as `name [at] domain [dot] ca` or only behind a mailto link) and phone numbers found in the saved page (regex pattern finding); past dates are marked or left out. *What this page talks about* shows how many times your search words appear and the page's most frequent topics, which are links to new searches. Below it, *Same program at other universities* lists the closest programs at the other four schools with a match percentage and the topics both pages focus on: on UBC's *Master of Engineering in Civil Engineering* (`/program?id=VGMMEN-ED`) that is McGill *Civil Engineering (M.Sc.)* 52%, Windsor *Civil Engineering* 47%, Toronto's MEng and MASc 42% each and Alberta 41%.
9. **Apply** on the same page. Enter a bad email, a GPA of `5.2` or a phone number with letters: each field is flagged as you leave it, and the server repeats the same checks on submit (regex validation). In *Why this program?* type `I want to deepen my knowlege of applied reserch.`: the misspelled words get a wavy underline and a chip under the box offers the fix (*knowledge*, *research*); click it to replace the word. Names such as *Shopify* or *Priya* and words like *worked* are left alone (spell checking on the statement). Under the box, a line lists the program's main topics and, as you type, which ones your statement mentions: on Toronto's *MSc Computer Science* (`UTFC27E12259`), "…network monitoring… distributed systems… computer networks…" gives *You mention 3 of this program's 4 main topics (computer, networks, systems). Not yet: analysis.* Applying twice to the same program is refused. A program whose catalog deadline has passed says so, its Apply button is disabled, and it points to the same program at other universities that are still open.
10. **My applications** shows the status, which refreshes on its own.
11. Sign out and sign in as `advisor` / `Advisor#2026`. The **Advisor desk** lists every application (accept or reject). Three demo applications are added on start-up (once; `-Dfinder.seedDemo=false` skips them): Omar Haddad's statement repeats Priya Shah's, so both rows get a badge (*95% overlap with APP-00001 (Priya Shah, sent earlier)*), and Lena Fischer's copies two sentences of the Windsor MAC page (*Copies the program page: 50 words (76%)*). Open a flagged statement to see the copied passages highlighted. Ordinary statements that share only a short phrase, such as the program name, get no badge. The desk also shows the *Program data* table: one row per university with its source, program count, saved pages and last refresh. **Refresh** recrawls one university in the background. Cached pages are only replaced when a fetch succeeds, and a quiet data check confirms the saved ids, fees and dates are well formed. Times are shown in Toronto time.
12. *Optional, needs Chrome and internet:* run the UBC Selenium crawl from the command line (see [UBC listing with Selenium](#ubc-listing-with-selenium)) to show the browser-driven crawler that the HTTP crawl cannot replace.

## Configuration

Each setting is read from a `-D` system property, then an environment variable, then the default. No path is tied to one machine.

| Setting | Property | Environment | Default |
|---|---|---|---|
| Data folder | `finder.data` | `FINDER_DATA` | `data` |
| Page snapshots | `finder.pages` | `FINDER_PAGES` | `<data>/pages` |
| Host | `portal.host` | `PORTAL_HOST` | `127.0.0.1` (`0.0.0.0` to share on a LAN) |
| Port | `portal.port` | `PORTAL_PORT` | `8747` |
| Session idle timeout (minutes) | `portal.sessionMinutes` | `PORTAL_SESSION_MINUTES` | `30` |
| Advisor password | `finder.adminPassword` | `FINDER_ADMIN_PASSWORD` | `Advisor#2026` |
| Demo alumni password | `finder.demoPassword` | `FINDER_DEMO_PASSWORD` | `Alumni#2026` |
| Delay between page requests (ms) | `finder.crawlDelay` | `FINDER_CRAWL_DELAY_MS` | `700` |
| Pages per crawl | `finder.maxPages` | `FINDER_MAX_PAGES` | `400` |
| Add the three demo applications on start-up | `finder.seedDemo` | `FINDER_SEED_DEMO` | `true` |
| ChromeDriver (UBC and Alberta listings) | `webdriver.chrome.driver` | `CHROMEDRIVER` or `CHROME_DRIVER_PATH` | Selenium Manager when Chrome is installed |
| Let Selenium Manager supply the driver | `finder.seleniumManager` | `FINDER_SELENIUM_MANAGER` | `true` |

Example: `mvn -q compile exec:java -Dportal.port=9000`.

## Refreshing the data from the command line

The portal's advisor desk does the same thing; the command line is there for scripting.

```bash
mvn -q compile exec:java -Dexec.mainClass=finder.sources.CrawlMain -Dexec.args="all --max-pages 20"
mvn -q compile exec:java -Dexec.mainClass=finder.sources.CrawlMain -Dexec.args="windsor --discover"
mvn -q compile exec:java -Dexec.mainClass=finder.sources.CrawlMain -Dexec.args="import data/import/combined-programs.csv alberta windsor mcgill"
mvn -q compile exec:java -Dexec.mainClass=finder.analysis.IndexBenchmark
mvn -q compile exec:java -Dexec.mainClass=finder.analysis.TrieBenchmark
mvn -q compile exec:java -Dexec.mainClass=finder.analysis.SearchTreeBenchmark
```

- A refresh fetches each program page again (plain HTTP with timeouts, retries and a size cap), parses it, and saves a compact snapshot under `data/pages/<university>/`. The university's scraper also reads each downloaded page and fills catalog fields that are still empty (for Alberta: maximum time, admission average, English requirement); nothing is overwritten. If a page fails, its old snapshot is kept. The catalog CSV is replaced atomically and never with an empty file.
- `--discover` also walks the university's program listing (breadth-first, same host and path prefix only) to add new programs. Existing rows are never dropped.
- Known limitation: the UBC listing needs a browser (see [UBC listing with Selenium](#ubc-listing-with-selenium)), and so does the Alberta listing (see [Alberta listing with Selenium](#alberta-listing-with-selenium)). The McGill listing is built with JavaScript, so `--discover` cannot read it. Its program list comes from the group's combined export in `data/import/`. Refreshing program pages works for all five universities without a browser.
- `IndexBenchmark` times a full scan against an index lookup, `TrieBenchmark` compares the completion trie with the lab's ternary search trie (`TST`), and `SearchTreeBenchmark` compares the red-black tree used for search frequency with the AVL tree. They are measurements for the report and are not part of the portal.

## Alberta listing with Selenium

Alberta's program list is a JavaScript search page, so `alberta --discover` drives Chrome with Selenium (`finder.sources.alberta.AlbertaSeleniumCrawler`) and gets its driver the same way as UBC (see [UBC listing with Selenium](#ubc-listing-with-selenium)). The program pages themselves are plain HTML, so they are fetched over HTTP by the shared `WebCrawler`/`HttpPageFetcher` (robots.txt, Crawl-delay, retries, size cap) and read by `AlbertaDetailScraper`.

| How programs are found | Detail scraper reads | Classes |
|---|---|---|
| The Coveo search page, filtered by each *Program Type* value and paged (about 300 programs) | The *Additional information* box (faculty, delivery mode, type, degree level), *Why study this program?*, maximum completion time, GPA, English tests | `AlbertaSeleniumCrawler`, `AlbertaDetailScraper` |

The new catalog columns *Minimum Admission Average* and *English Requirement* are filled by the Alberta scraper. Catalogs written before them still load.

### Alberta tuition

Only UBC puts tuition on its program pages, so every Alberta crawl (a refresh or `--discover`) also reads Alberta's fee schedule and fills the tuition columns that are still empty (nothing in the catalog is overwritten):

| Fee source | What each program gets |
|---|---|
| The two *Instructional Fees* pages (domestic, international), newest admission cohort | Thesis-based: the yearly program fee; course-based: the rate per credit. These are the *standard* rates: Alberta lists programs with non-standard fees (the MBA, for example) in a Google Doc the crawler cannot read, and the crawl report says so |

Per-credit rates are shown on the program page. Only a yearly figure is used by *Fits my budget*. Measured on 1 December 2026: the Alberta fee pages add a few seconds to a run.

A short demo run, into an empty folder so the bundled catalog stays as submitted (Alberta needs Chrome, like UBC):

```bash
mvn -q compile exec:java -Dfinder.data=/tmp/demo -Dexec.mainClass=finder.sources.CrawlMain -Dexec.args="alberta --discover --max-pages 5"
```

Measured on 1 December 2026: Alberta 5 programs in 17 s, and the full Alberta run read all 298 programs in 5½ minutes with no failures.

## UBC listing with Selenium

UBC's program list is a filtered, paginated table, so `ubc --discover` drives a real Chrome with Selenium (`finder.sources.ubc.UbcSeleniumCrawler`): it types the keyword, picks each faculty and degree level from the dropdowns, pages through the results and saves each program page. How it gets a driver (`finder.crawl.DriverConfig`):

1. A driver path you set wins: `-Dwebdriver.chrome.driver=/path/to/chromedriver`, or `CHROMEDRIVER`, or `CHROME_DRIVER_PATH`.
2. With no path, if Google Chrome or Chromium is installed (on the `PATH`, in the usual macOS/Windows location, or in `CHROME_BIN`), Selenium Manager, built into Selenium 4.6 and later (this build uses 4.27), finds or downloads the matching ChromeDriver by itself. You install nothing else. It needs internet access the first time; the driver is cached in `~/.cache/selenium` after that.
3. With neither, the UBC source falls back to the plain HTTP crawl of the listing page. That finds the program links but not the fields that only appear after filtering. The advisor desk shows, next to each university, how its last run actually went (*Last run: Selenium* or *Last run: HTTP listing crawl (Selenium unavailable)*, saved in `crawl-status.tsv`) and, underneath, what the next run would use on this machine.

`-Dfinder.seleniumManager=false` (or `FINDER_SELENIUM_MANAGER=false`) skips step 2, for example to test the HTTP fallback on a machine that has Chrome. The window runs headless; add `-Dfinder.headless=false` to watch it.

**Optional demo step** (needs Chrome and internet). It writes to an empty folder, so the bundled catalog stays as submitted. `--max-pages 5` stops the Selenium crawl after five programs, so the run takes about 20 seconds:

```bash
mkdir -p /tmp/ubc-demo
mvn -q compile exec:java -Dfinder.data=/tmp/ubc-demo -Dexec.mainClass=finder.sources.CrawlMain -Dexec.args="ubc --discover --max-pages 5"
```

The first line of output says `Selenium crawler with faculty and degree filters (driver from Selenium Manager)`. The summary reads `UBC: 5 pages fetched, 5 saved, 5 programs, …`; every detail page Selenium opens counts as fetched. `--max-pages` limits each phase: in a folder that already holds the catalog, up to 5 cached pages are also refreshed over HTTP afterwards. For the same short run from the advisor desk, start the portal with `-Dfinder.maxPages=5` (or `FINDER_MAX_PAGES=5`).

Without a limit, the live Selenium crawl finds about 90 UBC programs (both faculties, Master's and Doctoral), not the 61 in the bundled catalog. The bundled 61 come from the group's combined export in `data/import/`; we did not replace them with the 90-program result, so every team member's numbers, screenshots and tests stay on the same submitted data.

## Data

| File | Contents |
|---|---|
| `data/<university>_programs.csv` | One catalog per university (UBC 61, Toronto 157, Alberta 120, Windsor 45, McGill 25), with the same 26 columns |
| `data/pages/<university>/<id>.html` | A compact HTML snapshot of each official program page (main content only, no scripts, navigation or nested documents), with its source URL and fetch time in `<meta>` tags. The parser reads these files; they are the "text files" the vocabulary, index and counts are built from |
| `data/import/combined-programs.csv` | The group's combined export that seeded Alberta, Windsor and McGill |
| `data/crawl-status.tsv` | Result of the last refresh for each university, with how it ran (`selenium`, `http`, or `http-fallback` when Selenium was unavailable) |

## Code layout

| Package | What it holds |
|---|---|
| `finder.sources` | One adapter module per university (`ubc`, `toronto`, `alberta`, `windsor`, `mcgill`), the crawl pipeline, the combined-export importer and the CLI |
| `finder.crawl` | Breadth-first web crawler, HTTP fetcher, page store, CSV reading and atomic writing |
| `finder.text` | HTML parser, tokenizer, AVL tree, trie, ternary search trie (benchmark only), edit distance, spell checker, word completion, KMP matcher |
| `finder.index` | Inverted index, per-page frequency count, search frequency (red-black tree) |
| `finder.rank` | Binary heap, keyword ranking, merge sort, value weights |
| `finder.regex` | Form and data validation, extraction of facts from page text |
| `finder.universities` | The searchable corpus built from all five universities |
| `finder.match` | `ProgramFit`: the *Fits my budget* filters and score used by search; `ProgramComparison`: side-by-side comparison of picked programs |
| `finder.analysis` | Measurements for the report, not used by the portal: `IndexBenchmark`, `TrieBenchmark`, `SearchTreeBenchmark`, and the `Measure` timing helpers |
| `finder.portal` | HTTP server and routing (`PortalServer`), route handlers (`AccountRoutes`, `AlumniRoutes`, `AdvisorRoutes`, `ApiRoutes`), one view class per page, sessions, accounts, applications |

`docs/report.md` maps each feature to its classes and data structures, `docs/presentation.md` is the presentation script, and `docs/defense-answers.md` has prepared answers for the question round.
