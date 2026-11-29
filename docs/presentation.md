# Presentation script (target 8½ minutes, window 7–10)

> Fill in the `[[speaker]]` slots. The script follows one alumnus through the portal, so every feature appears in context. Each speaker explains the module they own when the demo reaches it (rubric: Teamwork, where "separate modules presented" scores 0). The spoken text is about 1,000 words including the members' one-sentence crawler lines: roughly 7 minutes at 140 words per minute, plus 1–1½ minutes of clicking. Rehearse with a timer.

**Before you start:** run `mvn -q compile exec:java`, open <http://127.0.0.1:8747/>, delete `data/users.tsv`, `data/applications.csv` and `data/search-*.tsv` for a clean demo, and do two or three warm-up searches so *Trending* is not empty. Keep a second tab signed in as `advisor`.

---

### 0:00 – 0:45 · Opening — `[[speaker 1]]`

"We are `[[group name]]`. Our variant is graduate programs at five Canadian universities: UBC, Toronto, Alberta, Windsor and McGill. Our users are alumni looking for their next degree, as the TA suggested. Instead of five separate tools, we built one portal: an alumnus searches the official program pages, compares what fits, and applies, and an advisor reviews it. Everything you will see runs offline on 408 programs and 406 crawled pages that ship with the project."

*Show the landing page: the five university counts.*

### 0:45 – 1:30 · Sign-up and regex validation — `[[owner of validation]]`

*Click "Create alumni account". Type `maria@uwindsor` in Email, `2031-13` in Graduated, `short` in Password, tabbing between fields.*

"Validation happens on the form, as you type. Each field has an anchored regular expression: the email needs a domain with a dot, the graduation month must be a real month that is not in the future, and the password needs eight characters with a letter and a digit. The browser asks the server, so there is one set of patterns, and the server runs the same checks again on submit, because the browser can't be trusted."

*Switch to Sign in: `alumni` / `Alumni#2026`.*

### 1:30 – 2:45 · Search box: completion, spelling, history — `[[owner of completion]]`, `[[owner of spell check]]`, `[[owner of search frequency]]`

"Beside the search box are this alumnus's recent searches and what is trending with all alumni. That is **search frequency**: every searched word is counted in a hash map and saved to disk, and the trending list is the top k popped from a binary heap."

*Type `mach`.*

"**Word completion** comes from a trie built from every word on the crawled pages. Each node keeps a count, so *machine*, which appears 176 times, comes first."

*Type `machne lea`.*

"Now I misspelled *machine*. **Spell checking** uses an AVL tree of the vocabulary to see that *machne* is unknown, then walks the trie of the vocabulary carrying one row of the edit-distance table per node. A swap of two letters counts as one edit, and a whole branch is dropped as soon as every value in its row is over two, so only a small part of the 10,000 words is ever compared. The completion for *lea* is ranked by how often each word follows *machine* on the pages, which uses the inverted index's word positions, so *machine learning* comes first."

*Search `enginering`.*

"A word that is on no page is corrected, the search runs on the correction and says so. If I insist on the misspelling…" *(click "Search for enginering anyway")* "…I get alternatives within two edits, closest first."

### 2:45 – 4:15 · Results: index, ranking, frequency — `[[owner of inverted index]]`, `[[owner of page ranking]]`, `[[owner of frequency count]]`

*Search `data science`. Point at the university chips.*

"The **inverted index** maps each word to the pages and positions where it occurs. A search reads only the posting lists of its own words, which is why this takes a few milliseconds and the chips can show the count for each university. Our benchmark counts the same word by scanning all 408 pages: about 43 milliseconds per lookup by scan, a few microseconds by index."

*Point at `data ×34 science ×23` on the first card.*

"**Frequency count** is the number of occurrences of a word in one URL: the length of one posting list, so it costs O(1) after two hash lookups."

*Open "Why this rank?".*

"**Page ranking** uses a binary max-heap built over all matching pages in linear time. We pop only the ten results on the screen. The order is: pages that mention more of your words, then pages with the exact phrase, then words in the program name, then total occurrences. This small detail explains it for each card."

*Switch the sort to Best value.*

"For alumni on a budget, *Best value* keeps the closest matches first and orders them by tuition, minimum time and offer rate, using the same heap with a different comparator."

*Open "Fits my budget" above the results: `20000`, domestic fees, Master's, Deadline not passed yet → Apply filters.*

"This is our recommendation feature, and it lives inside the search. The same results are filtered by budget, level, format, delivery and open deadline, and the line above says what was left out and why. The sort becomes *Fits my budget*: pages with every search word first, then a score of interest, cost, deadline and admission, weighted 45, 30, 15 and 10 percent. Each card shows its percentage and why, and *Compare universities* puts each school's best match side by side. Missing data never hides a program; it is flagged."

### 4:15 – 5:30 · Program page: parser and pattern finding — `[[owner of HTML parser]]`, `[[owner of pattern finding]]`

*Open Master of Data Science (UBC).*

"Every page was saved by the crawler and read by our own **HTML parser**. It drops scripts, styles, navigation and footers, respects quotes inside attributes, and starts where the page marks its main content, so the word counts reflect the program, not the menu."

*Point at "From the official page".*

"**Regex pattern finding** reads facts out of that text: deadlines with their context, fees, other dates, links, and, when a page lists them, language-test scores such as IELTS or TOEFL, minimum GPAs, emails and phone numbers. Those requirements also appear as chips on the result cards. The deadline it found feeds the key facts: 31 January 2027, with the days left."

*Point at "What this page talks about".*

"Your search words are counted on this page, and these are the page's most frequent topics, again from a heap. Each one is a new search."

### 5:30 – 6:30 · Apply: validation and statement spell check — `[[owner of applications]]`, `[[owner of spell check]]`

*In the Apply form, type `alex@` in Email and `5.2` in GPA.*

"Same validation, inline. The GPA must be between 0 and 4.33; the phone must be a ten-digit Canadian number."

*In "Why this program?", type `I want to deepen my knowlege of applied reserch.`*

"The statement is spell-checked as you type with the same vocabulary, trie and edit distance as the search box. *knowlege* and *reserch* are underlined and the fix is one click. Names, capitalised words mid-sentence and endings like *worked* are left alone, and a fix must occur in the pages at least twice for a one-letter slip in a longer word, five times otherwise, so a one-off typo on a university page is never offered."

*Click the fixes, choose a term, submit.*

"You can apply only once per program; that holds even when two submissions arrive at the same time. And when a program's deadline has passed, the button is disabled and the server refuses the form too."

### 6:30 – 7:45 · Advisor and crawler — `[[owner of crawler modules]]` (each member names their university)

*Switch to the advisor tab.*

"Advisors review applications here: review, accept or reject, with a note. The alumnus sees the status change on their page without reloading."

*Point at Program data.*

"Each university is its own crawler module behind one interface. [[Each member, one sentence: 'I built the ___ adapter; its listing is ___, and it extracts ___.']] The shared engine is a **breadth-first web crawler**: an array-deque frontier, a hash set of visited URLs, limited to the host and path, with a delay between requests. The fetcher has timeouts, retries with backoff and a size limit, and it follows redirects itself. A failed page keeps its previous snapshot, and the catalog is written atomically, so a refresh can never leave us with less data than before."

*Start a Windsor refresh (45 pages, about 30 seconds) and show the progress line; it keeps running in the background while you talk.*

"Two honest limitations: the Alberta and McGill listings are built with JavaScript, so we refresh their known pages rather than discovering new ones. That is also why McGill has 25 programs and Toronto 157. The UBC listing needs a real browser: our Selenium crawler drives Chrome through its faculty and degree filters, and Selenium Manager supplies the driver, so it runs on any machine with Chrome."

### 7:45 – 8:30 · Quality and close — `[[speaker 1]]`

"Behind this are 212 JUnit tests: every data structure, 60 regex cases, the crawler against a fake site and a local HTTP server, and the full alumni journey over HTTP, including a test that fails if anyone adds a page named after a course feature, and one that fails if feature code uses a library sort instead of our own heap and merge sort. Errors never show a stack trace: users see a reference id, and the details go to the server log. Passwords use PBKDF2, every form has a CSRF token, and sign-in is throttled. Thank you; we're happy to take questions."

---

## Click list (for the person driving)

1. Landing → *Create alumni account* → bad email, month, password → *Sign in* as `alumni`.
2. Search page → type `mach` → type `machne lea` → search `enginering` → *Search for enginering anyway*.
3. Search `data science` → open *Why this rank?* on card 1 → sort *Best value* → open *Fits my budget*: `20000`, domestic, Master's, *Deadline not passed yet* → *Apply filters* → *Compare universities*.
4. Open *Master of Data Science (MDS)* → facts → topics.
5. Apply: bad email and GPA → fix → statement `I want to deepen my knowlege of applied reserch.` → click the two fixes → choose a term → submit.
6. Advisor tab → accept the application → *Program data* → *Start crawl* for Windsor. To make it shorter, start the portal with `-Dfinder.maxPages=10`.
7. (If asked) alumnus tab → *My applications* shows *Accepted*.
