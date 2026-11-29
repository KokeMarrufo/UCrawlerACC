# Defense answers

Short answers to the questions most likely in the individual Q&A, each tied to the class that implements it. Know the ones for the modules you own in detail, and the rest in outline.

## Crawler

**How does the crawler decide what to visit?**
`WebCrawler` is a breadth-first search. The frontier is an `ArrayDeque` of (URL, depth) pairs and the visited set is a `HashSet`, so each URL is fetched at most once and the check is O(1). A link is followed only if it stays on the start host and under the allowed path prefix, and the crawl stops at the page limit or maximum depth. There is a delay between requests (`finder.crawlDelay`, 700 ms by default). Each university adapter (`finder.sources.<university>`) decides which links are program pages (`programLinkPattern()`) and how to read a program from a page.

**Why BFS and not DFS?**
Program pages are one or two links from the listing. BFS finds them in the fewest hops and never wanders deep into unrelated parts of the site before covering the listing.

**What happens when the network fails?**
`HttpPageFetcher` has connect and request timeouts, retries network errors, 429 and 5xx with exponential backoff (800 ms, 1.6 s), and treats other 4xx as final. It follows redirects itself (at most five). The JDK client refuses https→http redirects, and some Alberta pages send them, so a same-host downgrade stays on https. Only a 2xx HTML response under 4 MB is a page. In `CrawlPipeline`, a failed page keeps its previous snapshot, the catalog is written atomically (temporary file, then move), and a CSV is never replaced by an empty one. The advisor sees the counts of fetched, saved and failed pages.

**Why are there five adapters instead of one crawler?**
Each site has different listing markup and page layouts. `UniversitySource` is the interface; `SourceRegistry` lists the five. UBC uses Selenium because its listing is filled in by JavaScript (`UbcSeleniumCrawler`, `PageInteractions`, `DetailScraper`), with an HTTP fallback for page refreshes. Alberta and McGill listings are also JavaScript-rendered, so `listingIsCrawlable()` is false there and only known pages are refreshed. Their program lists came from the group's combined export (`CombinedCsvImporter`).

## HTML parser

**How do you parse HTML without a library?**
`HtmlParser` uses regular expressions in stages. Remove comments and `<head>`; start at `<main>` or the skip-link target when the page has one; remove `script`, `style`, `noscript`, `svg`, `template`, `iframe`, `nav` and `footer` blocks; turn block tags into spaces; strip the remaining tags; decode entities. The attribute pattern `(?:[^>"']|"[^"]*"|'[^']*')*` respects quotes, so a `>` inside an attribute (Windsor's Alpine.js handlers) doesn't end the tag. Meta values are read attribute by attribute, so `content="Master's degree"` keeps its apostrophe.

## Inverted index and frequency count

**What exactly is stored?**
`InvertedIndex` is `HashMap<word, LinkedHashMap<docId, Posting>>`, and each `Posting` holds a sorted `int[]` of positions. A query reads only its own words' posting lists. The frequency of a word on one URL (`FrequencyCount`) is the length of one position array: two hash lookups, then O(1). An unknown URL is an error; a known URL without the word is zero.

**What do the positions buy you?**
Phrase matching. `phraseCount` checks, for every position p of the first word, whether the i-th word occurs at p + i, by binary search in its sorted array. That gives the phrase hits used in ranking, the "as a phrase" chip, and the completion ranking: *machine learning* beats *machine least* because "learning" follows "machine" far more often across the pages (`phraseTotal`).

**How do you know the index is faster?**
`IndexBenchmark` counts the same word by a full scan and by the index, 300 times each. The counts match (`CorpusTest` also checks this), and on 408 documents the scan takes about 43 ms per lookup against microseconds for the index.

## Spell checking and completion

**Why an AVL tree and a trie, and not one structure?**
They answer different questions. The AVL tree (`AvlTree`) is a balanced, ordered dictionary: O(log n) membership answers "is this word misspelled?", and in-order traversal supplies the candidates. The trie (`Trie`) answers "which words start with this prefix?" in O(prefix length + subtree), and keeps a count per word so the most frequent completion comes first. `Vocabulary` builds both from every word on every page, so they always agree (tested in `vocabularyKeepsAvlAndTrieInStep`).

**How is edit distance kept cheap?**
`EditDistance.table` is the textbook (m+1)×(n+1) matrix. `distance(a, b, limit)` computes the same value with two rows and stops as soon as a whole row exceeds the limit. `SpellChecker` also skips words whose length differs by more than the limit, because the distance can't be smaller than the length gap. Words of four letters or fewer get only one edit, so short words aren't "corrected" into unrelated ones. Candidates are ordered by distance, then by corpus frequency.

**When is a correction applied automatically?**
Only when the original words match nothing and the corrected query does match something. Otherwise the page offers *Did you mean …?* links, and when nothing matches at all it lists up to five alternatives per unknown word.

## Search frequency

`SearchFrequency` counts each searched word (stopwords and one-letter words excluded) in a `HashMap` and writes it to `data/search-frequency.tsv` atomically, so counts survive restarts. Malformed lines are skipped with a warning. Trending is the top k popped from a `BinaryHeap` built over the counts. Each user's recent searches are a bounded list in `search-history.tsv`. They appear beside the search box, under the bar, and in the dropdown when the box is empty.

## Page ranking

**Why a heap?**
`KeywordRanker` builds a `BinaryHeap` over every matching page in O(n) (bottom-up heapify) and pops only the 10 shown, O(k log n), instead of sorting every match. The ordering is: number of query words matched, then words in the program name, then phrase hits, then total occurrences, then name and id as stable tie-breaks. The *Why this rank?* detail on each card lists those signals.

**And merge sort?**
`MergeSort` is stable, O(n log n), and used where a full order is needed: the best-value sort (within each relevance group, by the `WeightModel` score of tuition, minimum time and offer rate), Program fit, and re-ranking completions by phrase count. Stability keeps the relevance order among equal scores.

## Regular expressions

**Validation vs pattern finding: what's the difference?**
`FieldValidator` checks one input against an anchored pattern (`^…$`): email, Canadian phone (10 digits, optional +1), username, password strength, full name, GPA 0–4.33, graduation month, start term, URL, money, ISO date, and catalog cells (tuition, dates, program ids). The browser calls `/api/validate` field by field as you type, and the server runs `validateSignup` and `validateApplication` again on submit. `PatternFinder` searches inside page text for unanchored patterns: deadlines (with context), dates, money, emails, phones, URLs, GPA requirements and language tests. The facts appear on the program page, on result cards and in Program fit.

**How do you stop a pathological regex?**
The patterns are fixed in code (users never supply a regex), use bounded quantifiers, and avoid nested repetition, so there is no catastrophic backtracking. Long inputs are refused before they reach the heavier code: form bodies are capped at 64 KB, search queries at 200 characters and statements at 2,000.

## Program fit

`ProgramFit.recommend` filters by budget, residency, level, format, delivery and open deadline. If any candidate contains every interest word, it drops those that don't (coverage filter). It then scores `0.45·interest + 0.30·cost + 0.15·deadline + 0.10·admission`, where interest = `0.4·hits/maxHits + 0.3·phrase + 0.3·name`. Weights are renormalized when there are no interests, and unknown values score 0.5 and are flagged. Picks are ordered by merge sort and summarized per university.

## Portal and security

**How are passwords and sessions handled?**
`AuthStore` stores PBKDF2-HMAC-SHA256 hashes with a random salt; old SHA-256 hashes are upgraded on the next sign-in, and the old `admin`/`admin` account is disabled. `SessionManager` issues 256-bit random ids, with an idle timeout (30 minutes) and a 12-hour absolute limit, and rotates the id at sign-in. Every POST carries a CSRF token: the session's token when signed in, or an anonymous cookie token on the sign-in and sign-up forms. `LoginThrottle` locks a username after 5 failures in 5 minutes and an IP after 30.

**What does a user see when something breaks?**
Never a stack trace. 404, 405 (with `Allow`), 401 redirects and 429 have their own pages. An unexpected exception logs the stack trace with a reference id and shows the user only that id (tested by turning `applications.csv` into a directory).

**How do you prevent duplicate applications?**
`ApplicationStore.submit` is synchronized and checks (user, program) before appending, so two simultaneous submissions create one application (`concurrentDuplicateSubmissionsCreateOneApplication`).
