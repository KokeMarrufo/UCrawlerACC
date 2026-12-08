# Defense answers

Short answers to the questions most likely in the individual Q&A, each tied to the class that implements it. Know the ones for the modules you own in detail, and the rest in outline.

## Crawler

**How does the crawler decide what to visit?**
`WebCrawler` is a breadth-first search. The frontier is an `ArrayDeque` of (URL, depth) pairs and the visited set is a `HashSet`, so each URL is fetched at most once and the check is O(1). A link is followed only if it stays on the start host and under the allowed path prefix, and the crawl stops at the page limit or maximum depth. There is a delay between requests (`finder.crawlDelay`, 700 ms by default). Each university adapter (`finder.sources.<university>`) decides which links are program pages (`programLinkPattern()`) and how to read a program from a page.

**Why BFS and not DFS?**
Program pages are one or two links from the listing. BFS finds them in the fewest hops and never wanders deep into unrelated parts of the site before covering the listing.

**What happens when the network fails?**
`HttpPageFetcher` has connect and request timeouts, retries network errors, 429 and 5xx with exponential backoff (800 ms, 1.6 s), and treats other 4xx as final. It follows redirects itself (at most five). The JDK client refuses https→http redirects, and some Alberta pages send them, so a same-host downgrade stays on https. Only a 2xx HTML response under 4 MB is a page. In `CrawlPipeline`, a failed page keeps its previous snapshot, the catalog is written atomically (temporary file, then move), and a CSV is never replaced by an empty one. The advisor sees the counts of fetched, saved and failed pages.

**Do you respect robots.txt? Who does the site see?**
Yes. `RobotsCache` fetches `https://host/robots.txt` once per host per run and `RobotsTxt` parses it per RFC 9309: lines are `field: value # comment`; the groups that name our product token `COMP8547-GradFinder` apply, otherwise the `*` groups; `Allow`/`Disallow` paths become patterns (`*` any run, `$` end), the longest matching rule wins and a tie goes to Allow; `Crawl-delay` is honoured up to 10 s (otherwise our 700 ms delay). A 4xx robots.txt means "no rules"; a 5xx or network failure disallows the whole host, because its wishes are unknown. A blocked URL is counted as "skipped by robots.txt", not as a failure. Every request sends `User-Agent: Mozilla/5.0 (compatible; COMP8547-GradFinder/1.0; +https://github.com/KokeMarrufo/UCrawlerACC)`, so the site can see who we are and how to reach us (`-Dfinder.userAgent` overrides it). The `Mozilla/5.0 (compatible; …)` wrapper is the usual bot format, and Alberta's firewall answers 403 without it. The UBC Selenium crawl is a real Chrome and loads one listing plus about 90 program pages, with explicit waits between steps.

**Why are there five adapters instead of one crawler?**
Each site has different listing markup and page layouts. `UniversitySource` is the interface; `SourceRegistry` lists the five. UBC uses Selenium because its listing is filled in by JavaScript (`UbcSeleniumCrawler`, `PageInteractions`, `DetailScraper`), with an HTTP fallback for page refreshes. `DriverConfig` uses an explicit ChromeDriver path if one is set; otherwise, when Chrome is installed, Selenium Manager (Selenium 4.6+) supplies the driver; with neither, UBC discovery falls back to the HTTP listing crawl. Alberta's listing is also JavaScript-rendered, so `AlbertaSeleniumCrawler` ticks each Program Type facet and pages through the Coveo results in Chrome, then the detail pages are fetched over HTTP. The McGill listing is JavaScript-rendered too, so `listingIsCrawlable()` is false there and only known pages are refreshed. Its program list came from the group's combined export (`CombinedCsvImporter`).

**Why does the Alberta crawler have tuition when the program pages do not show it?**
Only UBC's program pages carry tuition. Every Alberta crawl, refresh or discovery, also reads Alberta's Instructional Fees tables and fills the standard rate for each program type (yearly for thesis-based programs, per credit for course-based ones). Nothing already in the catalog is overwritten.

## HTML parser

**How do the shared parser and Toronto parser work together?**
`TorontoParser` uses the shared HtmlParser during refresh. Peng’s Toronto adapter selects the main content and overview section and rejects unusable pages. The shared `PageStore` and `HtmlParser` then save and load the result.

`HtmlParser` itself uses regular expressions in stages. Remove comments and `<head>`; start at `<main>` or the skip-link target when the page has one; remove `script`, `style`, `noscript`, `svg`, `template`, `iframe`, `nav` and `footer` blocks; turn block tags into spaces; strip the remaining tags; decode entities. The attribute pattern `(?:[^>"']|"[^"]*"|'[^']*')*` respects quotes, so a `>` inside an attribute (Windsor's Alpine.js handlers) doesn't end the tag. Meta values are read attribute by attribute, so `content="Master's degree"` keeps its apostrophe.

**What is not content?** Besides navigation blocks: "Go to programs search" / "Back to …" links and breadcrumb lists (UBC), a heading that repeats the page title as a prefix ("Civil and Mineral Engineering: Introduction" on Toronto's pages becomes "Introduction"), a block identical to the one before it, and an enrolment/admissions statistics section ("Enrolment, Duration & Other Stats" on 52 UBC pages), up to the next heading of the same level, so its template words ("data", "enrolment") do not make every UBC page match. `PageStore` also removes nested `<html>`/`<body>` documents that some saved UBC pages contained. Each pass is one regex scan of the page, so parsing stays O(page length).

## Inverted index and frequency count

Peng is responsible for inverted indexing and frequency counting. The existing `HashMap<word, LinkedHashMap<docId, Posting>>` implementation is retained. Result cards and `SearchService.frequency` both count whole-word occurrences with Meng Wang’s shared Boyer–Moore matcher on the page text from Corpus. High-frequency topics retain the existing HashMap and binary heap. The current corpus has saved text for all 408 records; historical timing figures below describe the earlier team baseline.

**What exactly is stored?**
`InvertedIndex` is `HashMap<word, LinkedHashMap<docId, Posting>>`, and each `Posting` holds a sorted `int[]` of positions. A query reads only its own words' posting lists. The posting length gives a reference count. For the visible page count, `FrequencyCount` reads the text from Corpus, normalizes the page once for all query terms, and calls the shared Boyer–Moore matcher. An unknown URL is an error; a known URL without the word is zero.

**What do the positions buy you?**
Phrase matching. `phraseCount` checks, for every position p of the first word, whether the i-th word occurs at p + i, by binary search in its sorted array. That gives the phrase hits used in ranking, the "as a phrase" chip, and the completion ranking: *machine learning* beats *machine least* because "learning" follows "machine" far more often across the pages (`phraseTotal`).

**Is a search OR or AND? What about stopwords?**
Retrieval is OR: a page that contains any query word is a candidate, so a three-word search with one rare word still finds something. Ranking then makes it behave like AND first: the first key is how many distinct query words the page matched, so pages with every word always come before pages with some. AND-only retrieval would return nothing for "data science mining" when no page has all three; OR-only ranking by raw counts would put a page that says "data" 80 times above one that has all three words. Stopwords (`Tokens.STOPWORDS`: 61 words such as "the", "of", "and", "for", "in") are dropped from the query terms before the index is read, because they are on every page and would make every page a candidate. A query of only stopwords is refused with a message instead of matching all 408 pages. Phrase matching still uses the original words, so "master of education" needs "of" in the middle. Topic chips use a second, page-only list ("program", "full", "time", "requirements", …) and skip course codes such as "CHL 398"; search keeps those words, because "full time" can be what the user wants.

**How do you know the index is faster?**
`IndexBenchmark` counts the same word by a full scan and by the index, 300 times each. The counts match (`CorpusTest` also checks this), and on 408 documents the scan takes about 43 ms per lookup against microseconds for the index.

## Spell checking and completion

**Why a standard trie and not a ternary search trie for completion?**
We measured both (`TrieBenchmark`, against the course lab's TST adapted to word counts) on the same 10,402 corpus words. Both give identical counts and top-8 completions. The balanced TST uses about 4.5 times less memory (1.06 MB against 4.76 MB, because every trie node carries a 26-slot array that is mostly empty) and completes a prefix in about 0.0027 ms against 0.004–0.005 ms. We kept the trie because spell checking walks the same structure: the edit-distance walk adds one table row per edge, and in a trie every edge is one letter. In a TST, left and right links do not consume a letter, so that walk would need rewriting, and keeping both structures would cost more memory than the trie alone. A trie lookup is also exactly one step per letter (7.7 on average here), while a TST needs about 14.5 and depends on the order words were inserted: 33.6 when built alphabetically, which is why the TST needs its `balance()` rebuild.

**Why an AVL tree and a trie, and not one structure?**
They answer different questions. The AVL tree (`AvlTree`) is a balanced, ordered dictionary: O(log n) membership answers "is this word misspelled?", and in-order traversal supplies the candidates. The trie (`Trie`) answers "which words start with this prefix?" in O(prefix length + subtree), and keeps a count per word so the most frequent completion comes first. `Vocabulary` builds both from every word on every page, so they always agree (tested in `vocabularyKeepsAvlAndTrieInStep`).

**What edit distance, and what threshold?**
`EditDistance` is the optimal-string-alignment form of Damerau–Levenshtein: insert, delete, substitute and swap two adjacent letters, each cost 1. Swaps are the most common typing slip; plain Levenshtein puts "pyschology" 2 edits from "psychology", OSA puts it 1. The limit is 2 edits, or 1 for words of four letters or fewer, because two edits turn a short word into a different word ("data" → "date", "math"). For the application statement it is stricter: 1 edit, or 2 for words of eight letters or more. `table` is the full (m+1)×(n+1) matrix, O(m·n) time and space; `distance(a, b, k)` fills only the diagonal band |i − j| ≤ k, O(k·min(m, n)) time and O(n) space, and stops when a whole band row is over k.

**Why walk the trie instead of comparing with every word, or using a BK-tree?**
Comparing with every word costs O(V·k·m): V = 10,363 words in the bundled vocabulary. `Trie.withinDistance` walks the trie depth-first and carries one DP row per node. A child's row comes from its parent's row in O(m), words that share a prefix share those rows, and a whole subtree is skipped once the smallest value in a row is over the limit, since longer paths only add edits. Cost: O(m · nodes visited), and with k ≤ 2 only a small part of the trie is visited. Measured on the bundled data: 0.13 ms for "knowlege" by the trie walk vs 2.5 ms by scanning all 10,363 words (`suggestByScanning` is kept as the reference, and a test checks both give the same answers). We did not use a BK-tree for three reasons. BK-tree pruning is only correct for a true metric, and OSA distance breaks the triangle inequality ("ca" → "ac" → "abc" is 1 + 1, but "ca" → "abc" is 3), so a BK-tree with swaps could miss answers. A BK-tree cannot do prefix matching, which typo-tolerant completion ("machine lern" → learning) needs. And the trie already exists for completion, so one structure serves both.

**What does checking a whole statement cost?**
`/api/spell` caps the text at 2,000 characters (413 above that) and returns at most 20 issues. `SpellChecker.checkText` reads the text once with a word regex: O(n). For each word w of length m, it does one AVL lookup, O(log V · m) for the string compares. Only if w is unknown does it run the trie walk, O(m · visited nodes). A typical 2,000-character statement takes about 3.5 ms on the bundled data. A word is flagged only if the best suggestion is within the limit, occurs in the pages at least 2 times if it is one edit away from a word of 6+ letters ("pasionate" → "passionate") or at least 5 times otherwise, starts with the same letter, and is not a stopword. Names are left alone: capitalised words in mid-sentence, acronyms, and words with an apostrophe. A regular ending on a known stem ("worked", "studies") is accepted, and so is a stem whose inflection is known ("thank" when the pages only say "thanks").

**The vocabulary is built from real pages. What about their typos?**
They are "known" words too: "busiess" occurs once. A word seen at most 2 times is treated as a probable typo when a non-stopword within the same distance is at least 20× more frequent; that word is offered as the fix, so "busiess" suggests "business". A word that is a regular inflection of a known word ("worked" → "work") is never treated this way. In the statement check, a suggestion must also occur at least 2 times (one edit from a word of 6+ letters) or 5 times (otherwise), so a page typo seen once is never offered as a correction.

**What does completion cost?**
`Trie.topCompletions(prefix, k)` walks to the prefix node in O(p) for a prefix of length p, then visits its subtree of S nodes, keeping the k best words in a bounded binary heap (the root is the weakest kept). Each word costs O(log k), so the total is O(p + S log k) time and O(k) extra space, instead of O(p + S log S) to sort the subtree. "sci" takes about 0.005 ms. For a multi-word query, the last word's candidates are re-ranked by how often they follow the previous word as a phrase (index positions, merge sort). Stopwords and probable page typos are never offered ("the" does not suggest "their"; "compter", seen once, completes to "computer"), and a word seen once is dropped when better completions exist. If the last word (4+ letters) has no completions, whole words one edit away come first ("lern" → learn → learning); only if there are none does `fuzzyCompletions` run the same row walk on prefixes, with 1 edit.

**When is a correction applied automatically?**
Whenever a query word appears on no page, or is a probable typo of a far more common word (seen at most 2 times, the other at least 20× more often), and a correction exists, provided the corrected query matches something. `enginering`, `machine lerning` and `data scince` all run corrected; the page says *Showing results for …* with a *Search for … anyway* link. That link searches the exact words with no correction, and when nothing matches it lists up to five alternatives per unknown word. Words touching markup or code symbols (`<script>alert(1)`) are never corrected, and the search box offers no completions for such text.

## Search frequency

`SearchFrequency` counts each searched word (stopwords and one-letter words excluded) in a red-black tree (`RedBlackTree`, word → count, adapted from the course lab). A node holds the word together with its count, and a repeated search updates that node: nothing is hashed and no separate map holds the counts. The counts are written to `data/search-frequency.tsv` atomically, so they survive restarts. Malformed lines are skipped with a warning. Trending is the top k popped from a `BinaryHeap` built over the counts. Each user's recent searches are a bounded list in `search-history.tsv`. They appear beside the search box, under the bar, and in the dropdown when the box is empty.

**Why a red-black tree for the counts?**
Every search updates the count of each of its words, and `prune` deletes words, so the structure needs fast insert, update and delete. A red-black tree keeps four rules (root black, leaves black, no red node with a red child, the same number of black nodes on every root-to-leaf path), which keep its height at most 2·log(u + 1) for u distinct words. Lookup, insert and delete are therefore O(log u) even when words arrive in alphabetical order, where a plain binary search tree would degrade into a list. Insert repairs the rules with recolouring and at most two rotations, delete with at most three. The tree is the lab's implementation (CLRS insert and delete fix-ups with a `TNULL` sentinel), adapted to store a word and its count, to update a word's count instead of inserting a duplicate, and to walk the words in order. Compared with the AVL tree used for the spelling vocabulary, it is less strictly balanced but rotates less on updates, which suits counts that change on every search. An in-order walk lists the words alphabetically, so the saved file and the merge-sorted ranking start from an ordered list.

**Did you compare it with an AVL tree?**
Yes, `SearchTreeBenchmark` records the same 300,000 simulated searched words (8,710 distinct) into both trees and checks that they end with the same words and counts. On this traffic both have height 16 and visit about 12.4 nodes per lookup, so searching costs the same. The red-black tree did about 17 % fewer rotations while recording (5,179 against 6,205) and when pruning (644 against 779), and it loaded and pruned faster (5.1 against 6.3 ms; 5.9 against 8.3 ms). The AVL tree wins in two places: it stays shallower when words arrive in alphabetical order (height 14 against 24, though the red-black bound of 2·log(n + 1) still holds), and its nodes are smaller (32 B against 40 B, because a red-black node keeps a parent link and a colour). Search frequency is written on every search and pruned, so fewer rotations matter more there; the spelling vocabulary is built once and only read, so it keeps the AVL tree.

## Page ranking

**Why a heap?**
`KeywordRanker` builds a `BinaryHeap` over every matching page in O(n) (bottom-up heapify) and pops only the 10 shown, O(k log n), instead of sorting every match. The ordering (`KeywordRanker.ORDER`) is: number of query words matched, then whether the query occurs as a phrase at all, then query words in the program name (generic degree words such as "master" are not counted, and "science" only when it is the degree itself, right after "Master of"/"Doctor of"), then the number of phrase hits, then total occurrences, then name and id as stable tie-breaks. The *Why this rank?* detail on each card lists those signals.

**Why does UBC show 61 for "data science"?**
A result needs at least one of the words; programs with all of them rank first. Every UBC program in the catalog belongs to the Faculty of Science or Applied Science, and each page names its faculty, so all 61 mention "science". Only 24 of them mention "data": UBC's shared "Enrolment, Duration & Other Stats" block, which used to put "data" on 52 pages, is dropped by the parser (`HtmlParser.withoutStatisticsSections`). *Compare universities* only names a best fit that mentions every word.

**Why not just sort the results?**
Sorting n matches costs O(n log n) and orders all of them, but a page shows 10. Building the heap bottom-up is O(n), and popping k is O(k log n). For "data science" (n = 274 matching pages, k = 10) that is roughly 2·274 + 10·2·8 ≈ 700 comparisons for the heap against 274·8 ≈ 2,200 for a full sort, and the gap grows with n. Page p pops p·10, so the cost stays bounded. *Best value* and *Fits my budget* sorts use the same heap (`topBy`) with a different comparator. Merge sort is used only where the whole list is needed in a stable order.

**And merge sort?**
`MergeSort` is stable, O(n log n), and used where a full order is needed: spelling suggestions, the per-university "Compare universities" table, and re-ranking completions by phrase count. Stability keeps the earlier order among equal keys. Feature code never calls `Collections.sort`, `List.sort`, `Arrays.sort` or `stream().sorted()`; `OwnDataStructuresTest` scans `src/main` and fails the build if one appears.

## Regular expressions

**Validation vs pattern finding: what's the difference?**
`FieldValidator` checks one input against an anchored pattern (`^…$`): email, Canadian phone (10 digits, optional +1), username, password strength, full name, GPA 0–4.33, graduation month, start term, URL, money, ISO date, and catalog cells (tuition, dates, program ids). The browser calls `/api/validate` field by field as you type, and the server runs `validateSignup` and `validateApplication` again on submit. `PatternFinder` searches inside page text for unanchored patterns: deadlines (with context), dates, money, emails, phones, URLs, GPA requirements and language tests. The facts appear on the program page (fees with the words around them, past dates marked, no social-media links), on result cards, and in the deadline used by the *Fits my budget* filters.

**How do you stop a pathological regex?**
The patterns are fixed in code (users never supply a regex), use bounded quantifiers, and avoid nested repetition, so there is no catastrophic backtracking. Long inputs are refused before they reach the heavier code: form bodies are capped at 64 KB, search queries at 200 characters and statements at 2,000.

## Fits my budget (program fit inside search)

There is no separate page. The *Fits my budget* panel on the results page adds filters to the same search: tuition cap, domestic or international fees, level, format, delivery, and "still taking applications". `SearchService` runs the keyword search, then `ProgramFit.evaluate` drops matches that fail a hard filter (the result line says how many, and why: "left out 12 over budget, 3 deadline passed"). The *Fits my budget* sort orders by matched query words first, then `fit = 0.45·interest + 0.30·cost + 0.15·deadline + 0.10·admission`, where interest = `0.4·hits/maxHits + 0.3·phrase + 0.3·name`. The weights are renormalised when there are no search words: filters with an empty query list every program that fits. Unknown values score 0.5 and are flagged, not hidden. *Why this rank?* shows each component, and a small "Compare universities" table summarises the best match per university.

**What happens with a past deadline?**
Only the catalog deadline column decides. If both the domestic and the international deadline have passed, the program page says so, disables Apply and points to the same program at other universities that are still open (the list below). The server also refuses the POST with 422 ("Applications for this program closed on …"), so an old tab cannot submit. A past date that only appears in the page text gives a warning, not a block, because page text can describe last year's cycle.

## Same program at other universities

**How does the program page find "the same program" elsewhere?**
`SimilarPrograms` turns each page into a hash map word → weight, weight = (1 + ln tf) · ln(N/df). tf is the page's own count (frequency count) and df is how many pages contain the word, read from the inverted index. Candidates are only the pages at other universities that appear in the postings of the page's 25 heaviest words and its name words, so we never score all 406 pages. The score is 0.65 · cosine of the page vectors + 0.35 · cosine of the program-name vectors. The best results are popped from our binary heap, at most two per university and five in total, and cached.

**Why cosine with IDF weighting and not just counting shared words?**
Raw counts are dominated by words every page has: "tuition", "graduate", "deadline". The IDF factor ln(N/df) makes such words weigh almost nothing, and words that are rare across the corpus but frequent on this page ("geotechnical", "astrophysics") decide. Cosine divides by both vector lengths, so a long Toronto page is not "more similar" just because it has more words. Three more filters keep boilerplate out: stopwords, words on more than half of one university's own pages (its page template, e.g. UBC's "enrolment", "installment"), and degree abbreviations such as *meng* or *mph*.

**Does it work on the real data?**
UBC *Civil Engineering MEng* → McGill *Civil Engineering (M.Sc.)* 52%, Windsor *Civil Engineering* 47%, Toronto MEng and MASc *Civil* 42% each, Alberta *Civil and Environmental (Construction)* 41%. Toronto *MSc Computer Science* → McGill CS M.Sc. and Ph.D. 60%, UBC 49%, Windsor 45%. Windsor *Applied Computing (MAC)* → Toronto *MScAC* 47%. Weak case: Toronto's *Master of Public Health* only finds Alberta *AI and Health* (26%), because no other university's public-health page is in our data; the list then says "related", not "close match" (below 40%).

**Cost?**
Building every vector is one pass over the words: 206 ms for 406 pages, once per corpus load. A lookup is O(c · d) for c candidates and d distinct words, 1–7 ms, then a map hit. All 408 lookups take 288 ms in total.

## Statement overlap check (advisor desk)

**What does the badge mean?**
`OverlapChecker` compares every application's statement with the other applicants' statements and with its program's page. "95% overlap with APP-00001 (Priya Shah, sent earlier)" means 95% of this statement's words appear, in the same order, in Priya's statement: the longest common subsequence (LCS) of the two word lists divided by this statement's length. "Copies the program page: 50 words (76%)" means 50 of its words sit inside passages of at least 8 words copied verbatim from the page.

**Why LCS rather than edit distance?**
Edit distance answers "how many changes turn A into B", which grows with the length difference and with every rewritten sentence; a statement that copies half of another and adds its own half scores as "far". LCS counts what the two share in order, which is exactly what survives when someone copies and lightly rewords. It is the same Chapter 5 dynamic program, kept to two rows: O(n·m) time, O(m) space; 1.9 ms for two 400-word statements.

**Why not LCS against the program page too?**
The page is 300–3,000 words long, so the LCS of any statement with it is inflated by common words in order ("the … of … and … program"). For the page we only count verbatim runs: a longest-common-substring DP (also two rows) records every maximal run of ≥ 8 words, the longest first.

**How do you avoid false alarms?**
Two independent statements share phrases such as "the Master of Data Science at UBC" (7 words). The rules require a copied run: flag another applicant at a run of ≥ 20 words, or at ≥ 50% LCS with a run of ≥ 8 words; flag the page at ≥ 15 copied words. A pasted link counts as one word, so a long URL cannot fake a passage. The demo alumnus's own statement gets no badge, and a test checks that a statement sharing only the program name is not flagged.

**Why KMP (or Boyer–Moore) for the highlight?**
The DP tells us which word runs were copied; to highlight them we have to find every place each run occurs in the statement, also when it appears twice. `StatementOverlap.findAll` runs Knuth–Morris–Pratt over word tokens. It calls the project's single KMP implementation, `Kmp.findAll`, which is generic over lists and is the same code that counts words for ranking and result cards: O(n + p), never re-reads a word, and handles overlapping matches. Boyer–Moore skips faster on long alphabets of characters, but our "alphabet" is words and the patterns are short phrases, so KMP's linear guarantee is simpler and enough. Each token keeps its character offsets, so the matches become `<mark>` ranges in the original text.

**Doesn't comparing every pair cost O(N² · n · m)?**
It would: 200 statements of 400 words is 19,900 pairs ≈ 38 s. Both flags need a run of ≥ 8 words, so first a hash map of every statement's 8-word shingles picks the pairs that share one; only those pay for the DP. The same 200 statements take 109 ms; the four demo applications 13 ms. Statements never change, so each pair result is cached, and the desk compares with at most the 200 newest statements.

**Where do the demo applications come from?**
`DemoApplications` adds three fictional applicants through the normal `ApplicationStore.submit` validation when the portal starts (not in tests). Each is added only if that applicant has never applied to that program, so restarting adds nothing and the one-application-per-program rule is untouched. `-Dfinder.seedDemo=false` turns it off.

## Topic hints on the apply form

**Where do the topics come from, and is it a new algorithm?**
No new algorithm. They are the same page vectors as above: the page's own word counts (frequency count) weighted by rarity from the inverted index, ranked by count × √idf, minus fees/admissions words, course codes and words that only appear inside links, one per rough stem ("computer", "computing", "computation" are one topic), at most six. The existing `/api/spell` request (same sign-in and CSRF rules, debounced 350 ms in `app.js`) takes the program id and returns which topics the statement mentions; matching is a hash-set lookup of the statement's words and stems, 0.04 ms for 2,000 characters. Topics are computed once per program and cached.

## Portal and security

**How are passwords and sessions handled?**
`AuthStore` stores PBKDF2-HMAC-SHA256 hashes with a random salt; old SHA-256 hashes are upgraded on the next sign-in, and the old `admin`/`admin` account is disabled. `SessionManager` issues 256-bit random ids, with an idle timeout (30 minutes) and a 12-hour absolute limit, and rotates the id at sign-in. Every POST carries a CSRF token: the session's token when signed in, or an anonymous cookie token on the sign-in and sign-up forms. `LoginThrottle` locks a username after 5 failures in 5 minutes and an IP after 30. The lock lives in memory: wait five minutes, or restart the portal, to clear it during a demo. The live field checks (`/api/validate`) and the statement spell check (`/api/spell`) need the same CSRF token as the forms.

**What happens to searches while a crawl refresh finishes?**
All search state lives in one immutable `Engine`: corpus, inverted index, AVL tree, trie and spell checker. `SearchService` holds it in an `AtomicReference`. A finished crawl builds a complete new `Engine` off to the side and publishes it with a single `engine.set(...)`. Each request reads the reference once (`Engine current = engine.get()`) and uses only that object. So a search that started before the swap finishes entirely on the old data, a search after it sees only the new data, and nobody sees a half-built index. No locks are needed on the read path. The old engine is garbage-collected when the last request using it ends. If the crawl stops with an error the swap never happens and the old engine keeps serving; a page that fails to download keeps its previous snapshot either way.

**What does a user see when something breaks?**
Never a stack trace. 404, 405 (with `Allow`), 401 redirects and 429 have their own pages. An unexpected exception logs the stack trace with a reference id and shows the user only that id (tested by turning `applications.csv` into a directory).

**How do you prevent duplicate applications?**
`ApplicationStore.submit` is synchronized and checks (user, program) before appending, so two simultaneous submissions create one application (`concurrentDuplicateSubmissionsCreateOneApplication`). The duplicate check runs before field validation, so a resubmission from a stale tab is told "you already applied" even if a field is now invalid.
