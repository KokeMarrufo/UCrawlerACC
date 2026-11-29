# Graduate Program Finder: final project report

COMP 8547 Advanced Computing Concepts, Fall 2026, University of Windsor (Dr. Olena Syrotkina)

> **Placeholders.** Text in `[[double brackets]]` must be filled in by the group before submission. The repository does not record the group name, every member's name, or who owns each module, so none of that is invented here. The only contributors the repository itself records are listed in section 2.

## 1. Group, members and variant

| | |
|---|---|
| Group name | `[[GROUP NAME]]` |
| Members | Jorge Marrufo (GitHub `KokeMarrufo`) · GitHub user `GIFP` (`[[full name]]`) · `[[MEMBER 3]]` · `[[MEMBER 4]]` · `[[MEMBER 5, if any]]` |
| Variant | Graduate and post-graduate program data crawled from five Canadian universities: University of Toronto, University of Alberta, University of British Columbia, University of Windsor and McGill University. Users are **alumni** who search programs and apply to them (suggested by the TA). |

**Task (copied from the brief).** Build a back-end Java application that uses the course concepts and includes: a web crawler; an HTML parser; spell checking (a vocabulary built from all existing words in the text files, alternative suggestions when there are no results, edit distance to compare the input with the source words); word completion; frequency count (number of occurrences of a word in a specific URL); search frequency (words searched before and how many times); page ranking (importance of a result based on the number of occurrences, via sorting, heaps or other data structures); inverted indexing (a map from words to their locations in documents for fast search); data validation using regular expressions; and finding patterns using regular expressions. Suggested extension: crawl 3–5 websites (one per member), compare the data, and recommend programs based on the user's needs.

*Note on "text files":* our crawled pages are stored as compact HTML snapshots, `data/pages/<university>/<id>.html` (406 files), not `.txt` files. `HtmlParser` turns each one into the visible text that the vocabulary, the inverted index, the counts and the facts are built from.

**What we built.** One web portal for alumni. They search the official program pages of all five universities, compare programs that fit their budget and interests, and apply. Advisors review applications and refresh the data. Every required feature runs inside that flow; there is no page or tab for a course feature on its own (section 5).

## 2. Contributions and Java files

The repository history records two contributors:

- **Jorge Marrufo (`KokeMarrufo`)** wrote the initial project (commits *Initialize project*, *Add the graduate program finder*, *Apply the first review round…*, *Add a budget fit and the defense materials*). According to the project brief, his own pieces are the UBC Selenium crawler, the trie and edit-distance spell checker, and the regex validators (email, Canadian phone) and extractors (dates, URLs, phones, emails, prices).
- **`GIFP`** added the University of Toronto catalog (commit *Add University of Toronto catalog to slot 2*).

The combined export in `data/import/combined-programs.csv` (408 programs, 51 columns) came from the group's earlier crawl. The repository does not say who produced each university's rows.

**Ownership by module.** Fill in one owner per row. Each member must own their crawler module plus two other complex features (rubric: Feature Development).

| Module | Java files | Owner |
|---|---|---|
| UBC crawler | `finder.sources.ubc.UbcSource`, `UbcSeleniumCrawler`, `PageInteractions`, `DetailScraper`; `finder.crawl.DriverConfig` | Jorge Marrufo (per the brief) |
| U of T crawler | `finder.sources.toronto.TorontoSource` | `[[OWNER]]` (catalog data added by `GIFP`) |
| Alberta crawler | `finder.sources.alberta.AlbertaSource` | `[[OWNER]]` |
| Windsor crawler | `finder.sources.windsor.WindsorSource` | `[[OWNER]]` |
| McGill crawler | `finder.sources.mcgill.McGillSource` | `[[OWNER]]` |
| Shared crawl engine | `finder.crawl.WebCrawler`, `HttpPageFetcher`, `PageFetcher`, `PageStore`, `CsvWriter`, `CatalogLoader`, `CsvRows`, `AtomicFiles`, `Columns`, `Program`, `CrawlReport`; `finder.sources.CrawlPipeline`, `CrawlContext`, `CrawlStatusStore`, `SourceRegistry`, `UniversitySource`, `CombinedCsvImporter`, `CrawlMain` | `[[OWNER]]` |
| HTML parser | `finder.text.HtmlParser`, `Tokens`, `Snippet`, `MissingPageException` | `[[OWNER]]` |
| Spell checking | `finder.text.SpellChecker`, `EditDistance`, `AvlTree`, `Vocabulary` | Jorge Marrufo (per the brief: trie + edit distance) / `[[OWNER]]` |
| Word completion | `finder.text.Trie`, `WordCompletion` | Jorge Marrufo (per the brief) / `[[OWNER]]` |
| Inverted index | `finder.index.InvertedIndex`, `Posting` | `[[OWNER]]` |
| Frequency count | `finder.index.FrequencyCount` | `[[OWNER]]` |
| Search frequency | `finder.index.SearchFrequency` | `[[OWNER]]` |
| Page ranking | `finder.rank.BinaryHeap`, `KeywordRanker`, `MergeSort`, `WeightModel`, `WeightedMergeSort` | `[[OWNER]]` |
| Regex validation | `finder.regex.FieldValidator` | Jorge Marrufo (per the brief: email, phone) / `[[OWNER]]` |
| Regex pattern finding | `finder.regex.PatternFinder` | Jorge Marrufo (per the brief: dates, URLs, phones, emails, prices) / `[[OWNER]]` |
| Corpus | `finder.universities.Corpus`, `SearchDocument`, `ProgramProfile` | `[[OWNER]]` |
| Program fit (recommendation) | `finder.match.ProgramFit` | `[[OWNER]]` |
| Portal | `finder.portal.PortalServer`, `SearchService`, `Views`, `Web`, `AuthStore`, `SessionManager`, `LoginThrottle`, `ApplicationStore`, `CrawlService`; `src/main/resources/web/app.js`, `app.css` | `[[OWNER]]` |
| Configuration, timing | `finder.AppConfig`, `finder.analysis.IndexBenchmark` | `[[OWNER]]` |
| Tests | `src/test/java/finder/**` (173 tests) | `[[OWNER(S)]]` |

## 3. Additional features (beyond the required list)

- **Five universities in one search.** One adapter module per university behind the `UniversitySource` interface. The portal filters by university and shows per-university result counts.
- **Program fit (recommendation).** Alumni enter interests, a tuition cap, residency (domestic or international fees), level, format, delivery and whether the deadline must still be open. Each university's best matches are shown side by side, scored as `0.45·interest + 0.30·cost + 0.15·deadline + 0.10·admission`, with the breakdown on each card. Unknown values score 0.5 and are flagged rather than hidden.
- **Best-value sort.** Search results can be ordered by value (tuition, minimum time, offer rate) within the closest matches.
- **Applications.** Alumni apply once per program, track the status and can withdraw. Advisors accept, reject or mark an application under review, with an optional note.
- **Advisor data refresh.** Advisors recrawl one university in the background, see progress, and can cancel. Cached pages are only replaced by successful fetches.
- **Security.** PBKDF2 password hashes (legacy hashes upgrade on sign-in), random 256-bit session ids with idle and absolute expiry, CSRF tokens on every form, a sign-in throttle, security headers (CSP, `X-Frame-Options: DENY`), and error pages that show only a reference id.

## 4. Data structures and algorithms per feature

| Feature | Data structure / algorithm | Why this choice | Where |
|---|---|---|---|
| Web crawler | Breadth-first search with an `ArrayDeque` frontier and a `HashSet` of visited URLs; host and path-prefix scope; politeness delay; page limit | BFS reaches the program pages linked from a listing in the fewest hops; the visited set makes each URL O(1) to check and prevents loops | `WebCrawler`, `CrawlPipeline` |
| Fetching | Retries with exponential backoff (network errors, 429, 5xx), connect and request timeouts, manual redirect following (at most 5), HTML-only, 4 MB cap | Network faults are normal during a crawl; one bad page must not stop it or corrupt the cache | `HttpPageFetcher` |
| Persistence | Atomic write (temporary file, then move); a CSV is never replaced by an empty one | A crash mid-write never leaves a half-written catalog | `AtomicFiles`, `CsvWriter` |
| HTML parser | Regular-expression tokenizer that respects quoted attributes; drops `script`, `style`, `nav`, `footer` and comments; starts at `<main>` or the skip-link target; decodes entities | No third-party parser is allowed; content words, not menus, should drive counts and ranking | `HtmlParser` |
| Inverted index | `HashMap<word, LinkedHashMap<docId, Posting>>`; each `Posting` holds a sorted `int[]` of word positions | Lookup cost follows the number of hits, not the corpus size; positions enable phrase matching by binary search | `InvertedIndex`, `Posting` |
| Frequency count | Length of one posting list (O(1) after two hash lookups); top words from a binary heap built bottom-up | Exactly "occurrences of a word in a specific URL"; the heap returns the top k without sorting everything | `FrequencyCount` |
| Spell checking | AVL tree vocabulary (balanced, ordered); Levenshtein distance with a full-matrix version and a two-row banded version with early exit at distance 2; length-difference pruning | O(log n) membership tests for "is this word misspelled?"; the banded distance makes comparing against ~10,000 words cheap | `AvlTree`, `Vocabulary`, `EditDistance`, `SpellChecker` |
| Word completion | Trie with a corpus count per word; top completions kept in a bounded binary heap; multi-word completions re-ranked by how often they follow the previous word (index phrase count), using merge sort | Prefix search is O(prefix length + subtree size); counts make the likely word come first | `Trie`, `WordCompletion`, `SearchService.complete` |
| Search frequency | `HashMap<word, count>` persisted to TSV; trending = top k popped from a binary heap; per-user recent searches in a bounded deque | Counts per word as the brief asks; the heap gives the top k in O(n + k log n) | `SearchFrequency` |
| Page ranking | Binary max-heap built in O(n) over every matching page; ordered by words matched, words in the program name, phrase hits, then total occurrences; stable merge sort for the best-value order | Only the 10 results on screen are popped; merge sort is stable, so ties keep their relevance order | `BinaryHeap`, `KeywordRanker`, `MergeSort`, `WeightModel` |
| Regex validation | Anchored patterns for email, Canadian phone, username, password strength, full name, GPA (0–4.33), graduation month, start term, URL, money and ISO dates; markup rejected; same checks in the browser (via `/api/validate`) and on the server | Users get immediate feedback, and the server never trusts the browser | `FieldValidator` |
| Regex pattern finding | Patterns for deadlines, dates, money, emails, phones, URLs, GPA requirements and language tests (IELTS, TOEFL, …) run over each page's text | Turns unstructured page text into facts alumni actually need | `PatternFinder`, `Corpus.facts` |
| Program fit | Filters, coverage filter, weighted score, stable merge sort, per-university summaries | Transparent and explainable recommendation | `ProgramFit` |
| Sessions and throttle | `ConcurrentHashMap` sessions; sliding-window `ArrayDeque` of failure times per user and per IP | Thread-safe under the JDK server's worker pool | `SessionManager`, `LoginThrottle` |

**Timing (Chapter 1).** `finder.analysis.IndexBenchmark` counts the same word by scanning all 408 documents and by one index lookup, 300 times each. The counts must match, and the index is orders of magnitude faster. On the development VM: `science` 12,886 ms by scan vs 1.7 ms by index, `engineering` 12,699 ms vs 0.13 ms (totals for 300 lookups; same counts, 1,588 and 2,803). Run it with `mvn -q compile exec:java -Dexec.mainClass=finder.analysis.IndexBenchmark`.

## 5. Features in the alumni flow (with screenshots)

Every feature appears where an alumnus would need it; no page, tab or menu item is named after a course feature. A test (`PortalFlowTest.noPageOrNavItemIsNamedAfterACourseFeature`) fails the build if one is added. The only explanations are a small "Why this rank?" disclosure on result cards and a "how?" tooltip beside the page facts.

| Required feature | Where the alumnus meets it | Screenshot |
|---|---|---|
| Web crawler | Advisor desk, *Program data*: per-university source, saved pages, last refresh, and **Start crawl** | `screenshots/15-advisor-desk.png` |
| HTML parser | Every snippet, word count and fact comes from the parsed page; the program page shows its source and snapshot under *Where this comes from* | `screenshots/09-program-page-facts-and-word-counts.png` |
| Spell checking | Typing `machne lea` offers *Did you mean machine learning*; searching `enginering` runs on *engineering*; a query with no matches lists alternatives per word | `screenshots/04-spelling-fix-while-typing.png`, `05-autocorrected-search.png`, `06-no-results-alternatives.png` |
| Word completion | Search box dropdown while typing, with corpus counts | `screenshots/03-word-completion-while-typing.png` |
| Frequency count | Result cards (`data ×34 science ×23`) and the program page (*Your search on this page* and *Most mentioned topics*) | `screenshots/07-results-frequency-requirements-why-this-rank.png`, `09-…` |
| Search frequency | *Trending with alumni* beside the search box, *Your recent searches*, the *Recent:* row under the bar, and recent searches in the dropdown | `screenshots/02-search-home-recent-and-trending.png` |
| Page ranking | Result order (*most relevant first*), the *Why this rank?* detail, and the *Best value* sort | `screenshots/07-…`, `08-results-best-value.png` |
| Inverted index | Behind search, counts, phrase hits and the completion ranking; the per-university result counts on the filter chips | `screenshots/05-…`, `07b-results-full-page.png` |
| Regex validation | Sign-up and application forms, field by field as you type, repeated on the server; advisor desk data check | `screenshots/01-landing-inline-signup-validation.png`, `10-apply-inline-validation.png`, `11-server-side-recheck.png` |
| Regex pattern finding | *From the official page* on the program page (deadlines, fees, dates, requirements, email, phone), requirement chips and the deadline on result cards, deadlines in Program fit | `screenshots/09-…`, `07-…`, `13-program-fit.png` |

Other screenshots: `12-application-submitted.png`, `14-my-applications.png`.

## 6. Testing

`mvn test` runs 173 JUnit 5 tests in about 10 seconds, with no network access:

| Test class | Covers |
|---|---|
| `text.TextStructuresTest` | AVL tree balance (sorted inserts) and agreement with `TreeSet` on random words, trie counts and completions, edit distance (known values; banded agrees with the full matrix), spell suggestions and did-you-mean, snippets |
| `text.HtmlParserTest` | Visible text, quoted `>` in attributes, meta values with apostrophes, `<main>` and skip-link start, links, snapshot compaction |
| `index.IndexTest` | Postings and positions, phrase counts, frequency count, search frequency persistence, malformed lines |
| `rank.RankingTest` | Heap order and empty-heap errors, keyword signals, merge sort stability, value weights |
| `regex.RegexTest` | 60 cases of valid and invalid inputs for every field, date parsing, fact extraction, deadline snippets |
| `crawl.CrawlerTest` | BFS scope and limits against a fake site, retries/404s/redirect loops against a local HTTP server, CSV quoting, atomic writes, the pipeline keeping old snapshots on failure |
| `sources.SourcesTest` | The five adapters and their id prefixes, which links count as program pages, JavaScript listings reported rather than crawled, title/description extraction and stable ids, splitting the combined export per university |
| `universities.CorpusTest` | The bundled 408 programs and ≥ 400 pages load with no warnings; index and full scan agree |
| `match.ProgramFitTest` | The score formula, interest coverage, budget/deadline/delivery/format filters, unknown tuition flagged, misspelled interests corrected, international tuition, per-university summary, form errors |
| `portal.PortalStoresTest` | Hashed accounts and duplicates, retired default passwords, malformed lines, session idle and absolute expiry, throttle, one application per program (also under concurrent submissions), allowed decision steps, legacy file migration |
| `portal.SearchServiceTest` | Ranking, auto-correct, alternatives, phrase-aware completion, value sort, facts on cards |
| `portal.PortalFlowTest` | The full alumni and advisor journey over HTTP; no feature-named pages; CSRF; throttle; 404/405/401; 500 with a reference id; session expiry; background crawl |

## 7. Error handling

- **Crawler:** timeouts, retries and backoff; HTML-only with a size cap; redirect limit; one failed page is logged and keeps its previous snapshot; a crawl can be cancelled; the CSV is never replaced by an empty file; the status of the last run is shown to advisors.
- **Data loading:** malformed rows and unreadable pages become warnings, not crashes; a missing page falls back to the catalog fields and is marked *catalog listing*.
- **Portal:** every form field is validated in the browser and again on the server; wrong methods get 405 with an `Allow` header; unknown pages get 404; expired sessions redirect to sign-in; unexpected errors show a page with a reference id while the stack trace goes only to the server log.
- **Configuration:** out-of-range or malformed numbers fall back to defaults with a warning.

## 8. References

- Course material, COMP 8547: algorithm analysis, search trees (AVL), tries, heaps, sorting, hashing, edit distance, regular expressions.
- T. H. Cormen, C. E. Leiserson, R. L. Rivest, C. Stein. *Introduction to Algorithms*, 4th ed. MIT Press, 2022 (heaps, merge sort, BFS, dynamic programming).
- V. I. Levenshtein. "Binary codes capable of correcting deletions, insertions, and reversals." *Soviet Physics Doklady* 10(8), 1966.
- Oracle. Java SE 21 API: `java.net.http.HttpClient`, `com.sun.net.httpserver`, `java.util.regex`, `javax.crypto` (PBKDF2).
- Selenium WebDriver documentation (UBC listing only).
- OWASP Cheat Sheet Series: Session Management, CSRF Prevention, Password Storage.
- Program pages: University of British Columbia (grad.ubc.ca), University of Toronto School of Graduate Studies (sgs.utoronto.ca), University of Alberta (ualberta.ca/graduate-programs), University of Windsor (uwindsor.ca), McGill University (mcgill.ca).
