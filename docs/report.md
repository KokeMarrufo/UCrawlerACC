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
| Alberta crawler | `finder.sources.alberta.AlbertaSource`, `AlbertaSeleniumCrawler`, `AlbertaDetailScraper`, `AlbertaFeeSchedule` | `[[OWNER]]` |
| Windsor crawler | `finder.sources.windsor.WindsorSource` | `[[OWNER]]` |
| McGill crawler | `finder.sources.mcgill.McGillSource` | `[[OWNER]]` |
| Shared crawl engine | `finder.crawl.WebCrawler`, `HttpPageFetcher`, `PageFetcher`, `PageStore`, `CsvWriter`, `CatalogLoader`, `CsvRows`, `AtomicFiles`, `Columns`, `Program`, `CrawlReport`; `finder.sources.CrawlPipeline`, `CrawlContext`, `ScrapeText`, `CrawlStatusStore`, `SourceRegistry`, `UniversitySource`, `CombinedCsvImporter`, `CrawlMain` | `[[OWNER]]` |
| HTML parser | `finder.text.HtmlParser`, `Tokens`, `Snippet`, `MissingPageException` | `[[OWNER]]` |
| Spell checking | `finder.text.SpellChecker`, `EditDistance`, `AvlTree`, `Vocabulary` | Jorge Marrufo (per the brief: trie + edit distance) / `[[OWNER]]` |
| Word completion | `finder.text.Trie`, `WordCompletion` | Jorge Marrufo (per the brief) / `[[OWNER]]` |
| Inverted index | `finder.index.InvertedIndex`, `Posting` | `[[OWNER]]` |
| Frequency count | `finder.index.FrequencyCount` | `[[OWNER]]` |
| Search frequency | `finder.index.SearchFrequency`, `RedBlackTree` (red-black tree adapted from the course lab) | `[[OWNER]]` |
| Page ranking | `finder.rank.BinaryHeap`, `KeywordRanker`, `MergeSort`, `WeightModel`, `WeightedMergeSort` | `[[OWNER]]` |
| Regex validation | `finder.regex.FieldValidator` | Jorge Marrufo (per the brief: email, phone) / `[[OWNER]]` |
| Regex pattern finding | `finder.regex.PatternFinder` | Jorge Marrufo (per the brief: dates, URLs, phones, emails, prices) / `[[OWNER]]` |
| Corpus | `finder.universities.Corpus`, `SearchDocument`, `ProgramProfile` | `[[OWNER]]` |
| Fits my budget (recommendation in search) | `finder.match.ProgramFit` | `[[OWNER]]` |
| Same program at other universities (program page) | `finder.match.SimilarPrograms`; `ProgramPage.similarSection` | `[[OWNER]]` |
| Statement overlap check (advisor desk) | `finder.text.StatementOverlap`; `finder.portal.OverlapChecker`, `DemoApplications`; `AdminPage.overlapBadges` | `[[OWNER]]` |
| Topic hints (apply form) | `finder.match.TopicHints`, `SimilarPrograms.topics`; `/api/spell` in `ApiRoutes`; `app.js` | `[[OWNER]]` |
| Portal | `finder.portal.PortalServer` (routing), route handlers `AccountRoutes`, `AlumniRoutes`, `AdvisorRoutes`, `ApiRoutes`, page views `LandingPage`, `SearchPage`, `ProgramPage`, `ApplicationsPage`, `AdminPage` with shared `Views`; `SearchService`, `Web`, `AuthStore`, `SessionManager`, `LoginThrottle`, `ApplicationStore`, `CrawlService`; `src/main/resources/web/app.js`, `app.css` | `[[OWNER]]` |
| Configuration, timing | `finder.AppConfig`, `finder.analysis.IndexBenchmark`, `TrieBenchmark` (with `finder.text.TST`, the lab ternary search trie it compares against), `SearchTreeBenchmark` (AVL against red-black for search frequency), `Measure` (shared timing and heap helpers) | `[[OWNER]]` |
| Tests | `src/test/java/finder/**` (262 tests) | `[[OWNER(S)]]` |

### Peng Guo: Toronto integration

The Toronto refresh uses the shared HtmlParser to extract text from the Toronto content area. My crawler, parser, and page word counts are documented in [my contribution notes](peng-contribution.md).

## 3. Additional features (beyond the required list)

- **Five universities in one search.** One adapter module per university behind the `UniversitySource` interface. The portal filters by university and shows per-university result counts.
- **Fits my budget (recommendation inside search).** On the results page, alumni can open *Fits my budget* and set a tuition cap, residency (domestic or international fees), level, format, delivery, and whether the program must still be taking applications. The same search is then filtered, and the result line says how many matches were left out and why. The *Fits my budget* sort orders by matched words first, then `0.45·interest + 0.30·cost + 0.15·deadline + 0.10·admission`, with the breakdown under *Why this rank?* and a small per-university comparison. Filters without search words list every program that fits. Unknown values score 0.5 and are flagged rather than hidden.
- **Spelling help in the application statement.** While the "Why this program?" statement is typed, likely typos get a wavy underline and a one-click fix, using the same vocabulary, trie and edit distance as search (`/api/spell`).
- **Same program at other universities.** The program page lists the closest programs at the other four universities (at most two per university, five in all) with a match percentage and the topics both pages focus on, e.g. UBC *Civil Engineering MEng* → McGill *Civil Engineering (M.Sc.)* 52%, Windsor *Civil Engineering* 47%, Toronto *MEng* and *MASc Civil* 42% each, Alberta *Civil and Environmental (Construction)* 41%.
- **Statement overlap check.** On the advisor desk, an application whose statement largely repeats another applicant's, or copies passages from the program's own page, gets a badge in the Applications table ("95% overlap with APP-00001 (Priya Shah, sent earlier)", "Copies the program page: 50 words (76%)"), and the copied passages are highlighted inside the collapsible statement. Three demo applications (one copy, one lifted from the Windsor MAC page) are added on start-up so the demo shows it; they are added only once.
- **Topic hints.** Under the statement box, next to the spelling help, the apply form says which of the program's main topics the statement already mentions ("You mention 3 of this program's 4 main topics (computer, networks, systems). Not yet: analysis.").
- **Closed programs.** When a program's catalog deadline has passed, the program page says so, disables Apply and points to the same program at other universities that are still open; the server refuses the submission too.
- **Best-value sort.** Search results can be ordered by value (tuition, minimum time, offer rate) within the closest matches.
- **Applications.** Alumni apply once per program, track the status and can withdraw. Advisors accept, reject or mark an application under review, with an optional note.
- **Advisor data refresh.** Advisors recrawl one university in the background, see progress, and can cancel. Cached pages are only replaced by successful fetches.
- **Security.** PBKDF2 password hashes (legacy hashes upgrade on sign-in), random 256-bit session ids with idle and absolute expiry, CSRF tokens on every form, a sign-in throttle, security headers (CSP, `X-Frame-Options: DENY`), and error pages that show only a reference id.

## 4. Data structures and algorithms per feature

n = programs/pages (408), V = vocabulary words (10,363), m = word length, k = result or edit limit, L = page length in characters, h = matching pages for a query.

| Feature | Data structure / algorithm | Time / space | Why this choice | Where |
|---|---|---|---|---|
| Web crawler | Breadth-first search with an `ArrayDeque` frontier and a `HashSet` of visited URLs; host and path-prefix scope; robots.txt (RFC 9309) per host; politeness delay; page limit | O(P + E) for P pages and E links seen; O(P) visited set | BFS reaches the program pages linked from a listing in the fewest hops; the visited set makes each URL O(1) to check and prevents loops | `WebCrawler`, `RobotsTxt`, `RobotsCache`, `CrawlPipeline` |
| UBC listing | Selenium (real Chrome) with explicit waits: keyword, faculty × degree-level filters, pagination; driver from a configured path or Selenium Manager | One page load per filter combination and result page, plus one per program (~90) | The UBC table is filled in by JavaScript and filtered by dropdowns | `UbcSeleniumCrawler`, `PageInteractions`, `DetailScraper`, `DriverConfig` |
| Alberta crawler | Selenium on the Coveo search page: tick each *Program Type* facet value, page with the pager's Next button, clear the facet; wait until the result summary and first link change (Coveo redraws cards in place); a `HashMap` from URL to program keeps a program listed under two types once and merges its types ("Course Based or Thesis Based"), so it gets both tuition rates. Detail pages are plain HTML, fetched by the shared crawler | Three facets × ⌈results/24⌉ page loads + one HTTP fetch per program (298 in 5½ min) | The listing is drawn by JavaScript; the detail pages are not, so HTTP is enough for them | `AlbertaSeleniumCrawler`, `AlbertaDetailScraper` |
| Alberta tuition | The Instructional Fees tables, newest admission cohort chosen by the year in its heading, rate by program type. Values normalized to `$1,234.56` | Two page fetches | Only UBC's program pages carry tuition; the budget filter needs it | `AlbertaFeeSchedule`, `ScrapeText.money` |
| Fetching | Retries with exponential backoff (network errors, 429, 5xx), connect and request timeouts, manual redirect following (at most 5), HTML-only, 4 MB cap | At most 3 attempts per page; O(4 MB) memory per page | Network faults are normal during a crawl; one bad page must not stop it or corrupt the cache | `HttpPageFetcher` |
| Persistence | Atomic write (temporary file, then move); a CSV is never replaced by an empty one | O(file size) | A crash mid-write never leaves a half-written catalog | `AtomicFiles`, `CsvWriter` |
| HTML parser | Regular-expression stages that respect quoted attributes; drop `script`, `style`, `nav`, `footer`, comments, back-links, breadcrumbs, title-prefixed headings, repeated blocks and enrolment-statistics sections; start at `<main>` or the skip-link target; decode entities | O(L) per stage, a fixed number of stages; O(L) space | No third-party parser is allowed; content words, not menus, should drive counts and ranking | `HtmlParser`, `PageStore` |
| Inverted index | `HashMap<word, LinkedHashMap<docId, Posting>>`; each `Posting` holds a sorted `int[]` of word positions | Build O(total words); lookup O(1) per word + O(h) to read its postings; phrase check O(p log q) per page by binary search; space O(total words) | Lookup cost follows the number of hits, not the corpus size; positions enable phrase matching | `InvertedIndex`, `Posting` |
| Frequency count | Length of one posting's position array; top topics from a binary heap built bottom-up, skipping page-boilerplate words and course codes | Count O(1) after two hash lookups; topics O(L + u + t log u) for u distinct words, t topics | Exactly "occurrences of a word in a specific URL"; the heap returns the top t without sorting everything | `FrequencyCount` |
| Spell checking | AVL tree for membership; trie walk carrying one optimal-string-alignment (Damerau–Levenshtein) DP row per node, pruned when the row minimum exceeds the limit (2, or 1 for ≤ 4 letters); banded two-row distance as the reference | Known? O(m log V). Suggestions O(m · visited nodes), about 0.13 ms, vs O(V·k·m) for a full scan (2.5 ms). Statement check O(n) words, about 3.5 ms for 2,000 characters | Membership and candidates from structures built once from the pages; swaps count as one edit; a BK-tree cannot be used with OSA (not a metric) or for prefixes | `AvlTree`, `Trie`, `Vocabulary`, `EditDistance`, `SpellChecker` |
| Word completion | Trie with a count per word; the k best of the prefix's subtree kept in a bounded binary heap; multi-word completions re-ranked by phrase count (index positions) with merge sort; no stopwords or probable page typos; a mistyped word completes from whole words one edit away first, then 1-edit prefixes by the same row walk | O(p + S log k) for prefix length p and S subtree nodes; O(k) extra space | The likely word comes first without sorting the subtree | `Trie`, `WordCompletion`, `SearchService.complete` |
| Search frequency | Red-black tree of word → count, adapted from the course lab, each node holding the word together with its count, so a repeated search updates that node (CLRS: red/black colouring, rotations, insert and delete fix-ups, a black `TNULL` sentinel; adapted to word keys with a count, update instead of duplicate on insert, in-order walk) persisted to TSV; trending = top k popped from a binary heap; per-user recent searches in a bounded deque | Record O(w log u) for w query words and u distinct words; prune O(u + r log u) for r removed; trending O(u + k log u); space O(u) | Counts per word as the brief asks; the tree stays at height ≤ 2·log(u + 1) whatever order words arrive in, and an in-order walk lists them alphabetically | `SearchFrequency`, `RedBlackTree` |
| Page ranking | Binary max-heap built in O(h) over the matching pages; ordered by words matched, phrase present, words in the name, phrase hits, then occurrences; *Best value* and *Fits my budget* sorts use the same heap with other comparators | O(h + 10·page · log h) per results page; O(h) space | Only the results on screen are popped, never a full sort | `BinaryHeap`, `KeywordRanker`, `WeightModel` |
| Sorting | Stable merge sort (own implementation); a test forbids library sorts in feature code | O(n log n) time, O(n) space | Stable, so equal keys keep their earlier order | `MergeSort`, `OwnDataStructuresTest` |
| Regex validation | Anchored patterns for email, Canadian phone, username, password strength, full name, GPA (0–4.33), graduation month, start term, URL, money and ISO dates; markup rejected; same checks in the browser (via `/api/validate`) and on the server | O(input length) each; inputs capped (64 KB forms, 200-character queries, 2,000-character statements) | Users get immediate feedback, and the server never trusts the browser | `FieldValidator` |
| Regex pattern finding | Patterns for deadlines, dates, money (one line per fee label, from the fee noun before or after the amount), emails, phones, URLs (no social-media accounts), GPA requirements and language tests run over each page's text; computed once per page and cached | O(L) per pattern per page, once per corpus load | Turns unstructured page text into facts alumni actually need | `PatternFinder`, `Corpus.facts` |
| Fits my budget | Hard filters over the search matches, weighted score, the ranking heap, per-university summary | O(h) to filter and score + the ranking heap | Transparent and explainable; it narrows the same search instead of being a separate tool | `ProgramFit`, `SearchService` |
| Data refresh | One immutable `Engine` (index, AVL, trie, spell checker) in an `AtomicReference`, replaced with one `set` after a crawl | Rebuild O(total words) off the request path; swap O(1) | Searches in progress finish on the old data; no locks on the read path | `SearchService`, `CrawlService` |
| Same program at other universities | Per page a `HashMap` word → weight, weight = (1 + ln tf) · ln(N/df) with tf from the page's counts and df from the inverted index; stopwords, generic name words, degree abbreviations and each university's template words (on > 50% of its pages) count for nothing. Candidates = pages at other universities in the postings of the page's 25 heaviest words and its name words. Score = 0.65 · cosine(page vectors) + 0.35 · cosine(name vectors); top results popped from the binary heap, at most 2 per university; shared topics = top 3 by weight product (words both pages repeat) | Build O(total words) once, 206 ms for 406 pages; a lookup O(c · d) for c candidates and d distinct words per page, 1–7 ms, then cached | Rarity weighting stops "tuition" or "graduate" from deciding; cosine ignores page length; the index limits the candidates | `SimilarPrograms`, `Corpus.similarPrograms`, `ProgramPage` |
| Statement overlap check | Statements as word tokens (a link or e-mail is one token). Applicant vs applicant: longest common subsequence over words with two DP rows; copied passages: longest-common-substring DP (two rows) keeping maximal runs of ≥ 8 words, longest first. Flag at a run ≥ 20 words, or ≥ 50% LCS share with a run ≥ 8; against the program page, ≥ 15 copied words. A `HashMap` of every statement's 8-word shingles picks the pairs that share a passage, so only they pay for the DP; each pair is cached. KMP over words finds every occurrence of each copied run to highlight it | LCS O(n·m) time, O(m) space; KMP O(n + p); shingles O(total words). Demo desk 13 ms; 200 statements of 400 words: 109 ms first load vs ≈ 38 s comparing all 19,900 pairs (1.9 ms each); cached reload 96 ms | LCS measures shared wording in order, which reworded copies keep; the run rule stops short shared phrases ("the Master of Data Science at UBC") from raising alarms | `StatementOverlap`, `Kmp`, `OverlapChecker`, `AdminPage` |
| Topic hints | The page's word counts weighted by inverted-index rarity (the similar-programs vectors), fees/admissions words, course codes and words seen only inside links removed; one topic per rough stem; mentioned = hash-set lookup of the statement's words and stems | Topics O(d log d) once per program, then cached (0.6 ms uncached); a hint O(statement words), 0.04 ms for 2,000 characters | Reuses frequency counts and the index; no new algorithm, just a filter that keeps subject words | `TopicHints`, `SimilarPrograms.topics`, `ApiRoutes.apiSpell`, `app.js` |
| Sessions and throttle | `ConcurrentHashMap` sessions; sliding-window `ArrayDeque` of failure times per user and per IP | O(1) per request; O(failures in the window) | Thread-safe under the JDK server's worker pool | `SessionManager`, `LoginThrottle` |

**Coverage is uneven: Toronto 157, Alberta 120, UBC 61, Windsor 45, McGill 25.** These counts are what each university publishes in a form we could crawl, not how many programs each university has.
- **Toronto.** The School of Graduate Studies calendar has one page per graduate unit and lists every degree and field, so the crawl finds 157 programs.
- **McGill.** The program list at `mcgill.ca/gradapplicants/programs` is built by JavaScript, so `--discover` cannot read it. The 25 programs came from the group's combined export. Their pages are refreshed, but no new ones are found.
- **Windsor.** The 45 programs are those reachable from its graduate-programs listing in the member's crawl.
- **Alberta.** Its listing is a JavaScript search page, which `AlbertaSeleniumCrawler` reads in Chrome: 298 programs on 1 December 2026. The bundled 120 came from the group's export.

What the gap affects:
- **Per-university result counts.** The chips in search and the "Compare universities" table reflect coverage. "engineering" matches UBC 53, Toronto 32, Alberta 30, Windsor 11 and McGill 10. Part of the gap between Toronto and McGill is that Toronto has more than six times as many programs in the data.
- **Ranking within a university.** This is not affected, because scores use counts on each page, not corpus-wide statistics.
- **Vocabulary and completion.** These lean towards Toronto's wording. The trie counts come from all pages, so a word McGill uses but Toronto doesn't is still known; it just completes later.

We did not pad the small universities with guessed data. Closing the gap needs a browser crawl of the McGill listing, as UBC has, and is listed as future work.

**Timing (Chapter 1).** `finder.analysis.IndexBenchmark` counts the same word by scanning all 408 documents and by one index lookup, 300 times each. The counts must match, and the index is orders of magnitude faster. On the development VM: `science` 12,886 ms by scan vs 1.7 ms by index, `engineering` 12,699 ms vs 0.13 ms (totals for 300 lookups; same counts, 1,588 and 2,803). Run it with `mvn -q compile exec:java -Dexec.mainClass=finder.analysis.IndexBenchmark`.

**Trie or ternary search trie for word completion.** `finder.analysis.TrieBenchmark` builds the portal's 26-way `Trie` and the course lab's ternary search trie (`finder.text.TST`, adapted to word counts and optimized: single-pass insert, iterative lookups, and `balance()`, which rebuilds each set of sibling letters as a BST balanced by the number of words below each letter) from the same 442,733 word occurrences (10,402 distinct words). Both return the same counts and the same top-8 completions for all 2,436 prefixes of 1–3 letters. Measured on the development machine (timings vary between runs; the node counts do not):

| | Trie | Balanced TST |
|---|---|---|
| Nodes | 33,269 | 33,268 |
| Heap | 4.76 MB | 1.06 MB |
| Build | 29–36 ms | 31–47 ms (build, then `balance()`) |
| Time per top-8 completion | 0.0043–0.0056 ms | 0.0026–0.0029 ms |
| Nodes visited per lookup (average / worst) | 7.7 / word length | 14.5 / 35 (33.6 / 72 if built in alphabetical order without `balance()`) |

We kept the trie. The TST uses about 4.5 times less memory and completes faster, but both answer in microseconds, and under 5 MB is not a constraint for the portal. The deciding reason is that spell checking walks the same trie: `withinDistance` and `fuzzyCompletions` carry one edit-distance row per edge, and every trie edge is exactly one letter. In a TST only middle links consume a letter, so those walks would have to be rewritten, and keeping both structures would use more memory, not less. The trie's shape also does not depend on insertion order.

**Red-black or AVL tree for search frequency.** `finder.analysis.SearchTreeBenchmark` records the same 300,000 simulated searched words (drawn from the 300,471 corpus word occurrences, stopwords skipped; 8,710 distinct words) into the red-black tree that `SearchFrequency` uses and into `finder.text.AvlTree`, which stores the same word → count pairs. Both end with the same words and counts, and both trees' rules are checked after every phase. Run it with `mvn -q compile exec:java -Dexec.mainClass=finder.analysis.SearchTreeBenchmark`. Measured on the development machine (timings are medians of 9 rounds and vary between runs; shapes, rotations and bytes do not):

| | AVL | Red-black |
|---|---|---|
| Height after recording (bound for n words) | 16 (18) | 16 (26) |
| Nodes visited per lookup, average | 12.36 | 12.41 |
| Rotations while recording | 6,205 | 5,179 |
| Rotations loading the saved file at restart | 6,530 | 5,532 |
| Height when loaded in alphabetical order | 14 | 24 |
| Rotations pruning 1,834 words | 779 | 644 |
| Node memory | 279 KB (32 B per node) | 348 KB (40 B per node, with the parent link) |
| Record 300,000 words | 146 ms | 141 ms |
| Load 8,710 words at restart | 6.3 ms | 5.1 ms |
| Prune one word in five | 8.3 ms | 5.9 ms |

The two trees are equally fast to search on real search traffic: the same height and practically the same number of nodes per lookup. The red-black tree rotates about 17 % less when counts are recorded and words are pruned, and is faster at loading and pruning; the AVL tree is shallower only when the words arrive in alphabetical order, and uses about 20 % less memory. Search frequency changes the tree on every search and prunes it, while lookups are only made when ranking trending words, so we kept the red-black tree there; the spelling vocabulary is built once and then only read, so it stays an AVL tree.

## 5. Features in the alumni flow (with screenshots)

Every feature appears where an alumnus would need it; no page, tab or menu item is named after a course feature. A test (`PortalFlowTest.noPageOrNavItemIsNamedAfterACourseFeature`) fails the build if one is added. The only explanations are a small "Why this rank?" disclosure on result cards and "how?" tooltips beside the page facts and the similar programs.

| Required feature | Where the alumnus meets it | Screenshot |
|---|---|---|
| Web crawler | Advisor desk, *Program data*: per-university source, saved pages, last refresh, and **Start crawl** | `screenshots/15-advisor-desk.png` |
| HTML parser | Every snippet, word count and fact comes from the parsed page; the program page shows its source and snapshot under *Where this comes from* | `screenshots/09-program-page-facts-and-word-counts.png` |
| Spell checking | Typing `machne lea` offers *Did you mean machine learning*; searching `enginering` runs on *engineering*; a query with no matches lists alternatives per word; typos in the application statement are underlined with a one-click fix | `screenshots/04-spelling-fix-while-typing.png`, `05-autocorrected-search.png`, `06-no-results-alternatives.png`, `16-statement-spell-check.png` |
| Word completion | Search box dropdown while typing, with corpus counts | `screenshots/03-word-completion-while-typing.png` |
| Frequency count | Result cards (`data ×25 science ×22`) and the program page (*Your search on this page* and *Most mentioned topics*) | `screenshots/07-results-frequency-requirements-why-this-rank.png`, `09-…` |
| Search frequency | *Trending with alumni* beside the search box, *Your recent searches*, the *Recent:* row under the bar, and recent searches in the dropdown | `screenshots/02-search-home-recent-and-trending.png` |
| Page ranking | Result order (*most relevant first*), the *Why this rank?* detail, and the *Best value* and *Fits my budget* sorts | `screenshots/07-…`, `08-results-best-value.png`, `13-results-fits-my-budget.png` |
| Inverted index | Behind search, counts, phrase hits and the completion ranking; the per-university result counts on the filter chips | `screenshots/05-…`, `07b-results-full-page.png` |
| Regex validation | Sign-up and application forms, field by field as you type, repeated on the server; advisor desk data check | `screenshots/01-landing-inline-signup-validation.png`, `10-apply-inline-validation.png`, `11-server-side-recheck.png` |
| Regex pattern finding | *From the official page* on the program page (deadlines, fees, dates, requirements, email, phone), requirement chips and the deadline on result cards, and the deadline used by *Fits my budget* | `screenshots/09-…`, `07-…`, `13-results-fits-my-budget.png` |

Other screenshots: `12-application-submitted.png`, `14-my-applications.png`, `17-program-page-same-program-elsewhere.png` (same program at other universities), `18-advisor-desk-statement-overlap.png` (overlap badges and highlighted passages), `19-apply-topic-hints.png` (topic hints under the statement), `20-program-page-per-credit-tuition.png` (Alberta's course-based Graduate Embedded Certificate in Data Science: tuition per credit, domestic and international, from the Instructional Fees schedule).

## 6. Testing

`mvn test` runs 262 JUnit 5 tests in about 15 seconds, with no network access:

| Test class | Covers |
|---|---|
| `text.TSTTest` | The lab ternary search trie as adapted: the lab operations (counting put, prefix and wildcard match, longest prefix), top completions equal to the trie's in any insertion order, sorted insertion chaining siblings (52 nodes visited for "zz") and `balance()` bringing it to 10 with the same words, counts and completions |
| `text.TextStructuresTest` | AVL tree balance (sorted inserts) and agreement with `TreeSet` on random words, trie counts and completions, edit distance (known values; banded agrees with the full matrix), spell suggestions and did-you-mean, snippets |
| `text.HtmlParserTest` | Visible text, quoted `>` in attributes, meta values with apostrophes, `<main>` and skip-link start, links, snapshot compaction; back-links, breadcrumbs, title-prefixed headings, repeated blocks and statistics sections dropped; nested documents removed and recompaction idempotent; snippets without stutter |
| `text.SpellingOnBundledDataTest` | Spelling and completion on the real 406 pages: `machne lea` → machine learning, typo-tolerant completion, the statement check (flags typos, not names, inflections or rare words; offsets; limits) |
| `index.IndexTest` | Postings and positions, phrase counts, frequency count, search frequency persistence, malformed lines |
| `text.AvlTreeCountTest` | The AVL tree storing a word with its count, as `SearchTreeBenchmark` uses it: 1,000 alphabetical inserts stay within the AVL height bound, updating a count adds no node and does no rotation, random inserts and deletes give the same words and counts as the red-black tree, `removeIf` and `clear` |
| `index.RedBlackTreeTest` | The adapted lab tree: the red-black rules, parent links and word order checked after every insert and delete: 1,000 alphabetical inserts (height within 2·log(n + 1)), 4,000 random inserts and deletes against a reference map, emptying and reusing the tree, re-inserting a word updates its count, `removeIf` |
| `rank.RankingTest` | Heap order and empty-heap errors, keyword signals, merge sort stability, value weights |
| `regex.RegexTest` | 60 cases of valid and invalid inputs for every field, date parsing, fact extraction, deadline snippets |
| `crawl.CrawlerTest` | BFS scope and limits against a fake site, retries/404s/redirect loops against a local HTTP server, CSV quoting, atomic writes, the pipeline keeping old snapshots on failure |
| `sources.SourcesTest` | The five adapters and their id prefixes, which links count as program pages, JavaScript listings reported rather than crawled, title/description extraction and stable ids, splitting the combined export per university |
| `sources.ScrapersTest` | The Alberta detail scraper on a page built like the real one (information box and number words), a program listed under two types keeping both (and both tuition rates), the program type read after an en dash, em dash or spaced hyphen on a listing card (none when there is no dash), a plain refresh filling empty admission fields without overwriting, Alberta without a browser refreshing known pages, the text helpers it uses; merge through a redirected snapshot URL without duplicates or overwrites; catalogs written before its new columns still load |
| `sources.FeesTest` | Tuition: Alberta newest cohort and rate by program type, never overwriting, filled on a plain refresh too, and applied after the page refresh so a type the page just filled in gets its rate in the same run; the money helper produces values the data check accepts |
| `universities.CorpusTest` | The bundled 408 programs and ≥ 400 pages load with no warnings; index and full scan agree |
| `match.ProgramFitTest` | The score formula, interest coverage, budget/deadline/delivery/format filters, unknown tuition flagged, misspelled interests corrected, international tuition, per-university summary, form errors |
| `match.SimilarProgramsTest` | Cosine ranking on a synthetic three-university corpus, template words and degree abbreviations ignored, limits and cache; on the bundled data, UBC Civil matches civil programs, Toronto CS has ≥ 3 CS matches, Windsor MAC's top match is Toronto MScAC, no paperwork word as a shared topic; topics are subject words |
| `match.TopicHintsTest` | Stems, one topic per stem, mentioned vs not yet |
| `text.StatementOverlapTest` | LCS values, KMP with overlapping matches, copied runs, no flag for a shared program name, a copied statement flagged with its share, links as one token, highlights mapped back to characters |
| `portal.PortalStoresTest` | Hashed accounts and duplicates, retired default passwords, malformed lines, session idle and absolute expiry, throttle, one application per program (also under concurrent submissions), allowed decision steps, legacy file migration |
| `portal.SearchServiceTest` | Ranking, auto-correct, alternatives, phrase-aware completion, bounded value sort, *Fits my budget* filters, exclusions, fit order and browsing without words, closed programs, facts on cards |
| `portal.PortalFlowTest` | The full alumni and advisor journey over HTTP; no feature-named pages; CSRF (forms, `/api/validate`, `/api/spell`); throttle; 404/405/401/413; 500 with a reference id (logged, not printed); duplicate and stale-tab applications; overlap badges and highlights on the advisor desk and idempotent demo seeding; topic hints on the apply form and in `/api/spell`; closed programs refused; unknown university filter; session expiry; background crawl |
| `portal.ViewsTest` | Times shown in Toronto time, tab titles at most 60 characters, per-credit tuition on the program page |
| `crawl.RobotsTest` | robots.txt groups, longest-match Allow/Disallow, wildcards, crawl delay, unreachable robots.txt |
| `OwnDataStructuresTest` | Feature code uses the project's own sorting and ranking (no `Collections.sort`, `List.sort`, `Arrays.sort`, `sorted()`, `PriorityQueue`, `TreeMap`, `TreeSet`) |

## 7. Error handling

- **Crawler:** timeouts, retries and backoff; HTML-only with a size cap; redirect limit; one failed page is logged and keeps its previous snapshot; a crawl can be cancelled; the CSV is never replaced by an empty file; the status of the last run is shown to advisors.
- **Data loading:** malformed rows and unreadable pages become warnings, not crashes; a missing page falls back to the catalog fields and is marked *catalog listing*.
- **Portal:** every form field is validated in the browser and again on the server; wrong methods get 405 with an `Allow` header; unknown pages get 404; expired sessions redirect to sign-in; unexpected errors show a page with a reference id while the stack trace goes only to the server log.
- **Configuration:** out-of-range or malformed numbers fall back to defaults with a warning.

## 8. References

- Course material, COMP 8547: algorithm analysis, search trees (AVL; the red-black tree in `RedBlackTree` is adapted from the lab), tries, heaps, sorting, hashing, edit distance, regular expressions.
- T. H. Cormen, C. E. Leiserson, R. L. Rivest, C. Stein. *Introduction to Algorithms*, 4th ed. MIT Press, 2022 (heaps, merge sort, BFS, dynamic programming, red-black trees).
- V. I. Levenshtein. "Binary codes capable of correcting deletions, insertions, and reversals." *Soviet Physics Doklady* 10(8), 1966.
- Oracle. Java SE 21 API: `java.net.http.HttpClient`, `com.sun.net.httpserver`, `java.util.regex`, `javax.crypto` (PBKDF2).
- Selenium WebDriver documentation (UBC and Alberta listings).
- OWASP Cheat Sheet Series: Session Management, CSRF Prevention, Password Storage.
- Program pages: University of British Columbia (grad.ubc.ca), University of Toronto School of Graduate Studies (sgs.utoronto.ca), University of Alberta (ualberta.ca/graduate-programs), University of Windsor (uwindsor.ca), McGill University (mcgill.ca).
