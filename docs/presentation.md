# Presentation script (target 8 minutes, window 7–10)

> Fill in the `[[speaker]]` slots. The script follows one alumnus through the portal, so every feature appears in context. Each speaker explains the module they own when the demo reaches it (rubric: Teamwork, where "separate modules presented" scores 0). The scripted lines are about 950 words, plus about 15 words for each member's one-sentence crawler line: roughly 7 minutes at 140 words per minute, plus about a minute of clicking. Rehearse with a timer.

**Before you start:** run `mvn -q compile exec:java`, open <http://127.0.0.1:8747/>, delete `data/users.tsv`, `data/applications.csv` and `data/search-*.tsv` for a clean demo, and do two or three warm-up searches so *Trending* is not empty. Keep a second tab signed in as `advisor`.

---

### 0:00 – 0:45 · Opening — `[[speaker 1]]`

"We are `[[group name]]`. Our variant is graduate programs at five Canadian universities: UBC, Toronto, Alberta, Windsor and McGill. Our users are alumni looking for their next degree. We built one portal: an alumnus searches the official program pages, compares what fits and applies, and an advisor reviews it. Everything you will see runs offline on 408 programs and 406 crawled pages that ship with the project."

*Show the landing page: the five university counts.*

### 0:45 – 1:30 · Sign-up and regex validation — `[[owner of validation]]`

*Click "Create alumni account". Type `maria@uwindsor` in Email, `2031-13` in Graduated, `short` in Password, tabbing between fields.*

"Validation happens on the form, as you type. Each field has an anchored regular expression: the email needs a domain with a dot, the graduation month must be a real month that is not in the future, and the password needs eight characters with a letter and a digit. The browser asks the server, so there is one set of patterns, and the server runs the same checks again on submit, because the browser can't be trusted."

*Switch to Sign in: `alumni` / `Alumni#2026`.*

### 1:30 – 2:45 · Search box: completion, spelling, history — `[[owner of completion]]`, `[[owner of spell check]]`, `[[owner of search frequency]]`

"Beside the search box are this alumnus's recent searches and what is trending with all alumni. That is **search frequency**: every searched word is counted in a red-black tree, adapted from our lab, and saved to disk; we measured it against an AVL tree, and it needs about 17 percent fewer rotations because these counts change on every search, and the trending list is the top k popped from a binary heap."

*Type `mach`.*

"**Word completion** comes from a trie built from every word on the crawled pages. Each node keeps a count, so *machine*, which appears 174 times, comes first."

*Type `machne lea`.*

"Now I misspelled *machine*. **Spell checking** uses an AVL tree of the vocabulary to see that *machne* is unknown, then walks the trie carrying one row of the edit-distance table per node. A swap counts as one edit, and a branch is dropped once its whole row is over two, so only a small part of the vocabulary is compared. *lea* is completed by how often each word follows *machine* on the pages, from the index's word positions, so *machine learning* comes first."

*Search `enginering`.*

"A word that is on no page is corrected, the search runs on the correction and says so. If I insist on the misspelling…" *(click "Search for enginering anyway")* "…I get alternatives within two edits, closest first."

### 2:45 – 4:15 · Results: index, ranking, frequency — Peng Guo (index and frequency), `[[owner of page ranking]]`

*Search `data science`. Point at the university chips.*

"The **inverted index** maps each word to the pages and positions where it occurs. A search reads only its own words' posting lists, so it takes milliseconds and the chips can count each university. Scanning all 408 pages for one word takes about 43 milliseconds; the index takes microseconds."

*Point at `data ×25 science ×22` on the first card.*

"**Frequency count** shows how often a word appears in one saved source page. I connected FrequencyCount to the saved text in Corpus and to Meng Wang’s shared Boyer–Moore matcher. The result card and detail page both count whole-word matches in the saved page text. The shared inverted index still finds candidate pages. Toronto Computer Science currently shows computer seven times."

*Open "Why this rank?".*

"**Page ranking** uses a binary max-heap built over all matching pages in linear time. We pop only the ten results on the screen. The order is: pages that mention more of your words, then pages with the exact phrase, then words in the program name, then total occurrences. This small detail explains it for each card."

*Switch the sort to Best value.*

"*Best value* keeps the closest matches first and orders them by tuition, minimum time and offer rate: the same heap, another comparator."

*Open "Fits my budget" above the results: `20000`, domestic fees, Master's, Deadline not passed yet → Apply filters.*

"**Fits my budget** is our recommendation feature, inside the same search. The results are filtered by budget, level, format, delivery and open deadline, and the line above says what was left out and why. Programs with more of your words come first, then a score of interest, cost, deadline and admission, weighted 45, 30, 15 and 10 percent; each card shows its percentage. *Compare universities* shows each school's best match, and says so when no program there mentions all your words. Missing data is flagged, never hidden."

### 4:15 – 5:30 · Program page: parser and pattern finding — `[[owner of HTML parser]]`, `[[owner of pattern finding]]`

*Open Master of Data Science (UBC).*

"Every page was saved by the crawler and read by our own **HTML parser**. It drops scripts, styles, navigation, footers and repeated statistics blocks, and starts at the page's main content, so the counts reflect the program, not the menu."

*Point at "From the official page".*

"**Regex pattern finding** reads facts out of that text: deadlines with their context, each fee on its own labelled line, dates, links, IELTS or TOEFL scores, minimum GPAs, emails and phones. The requirements also appear as chips on the result cards, and the deadline feeds the key facts with the days left."

*Point at "What this page talks about".*

"Your search words are counted on this page, and these are its most frequent topics, again from a heap."

*Scroll to "Same program at other universities".*

"Each page is a word-count vector weighted by rarity from the index. Cosine similarity finds Alberta's data-science certificates here, and civil programs at all four for UBC Civil."

### 5:30 – 6:30 · Apply: validation and statement spell check — `[[owner of applications]]`, `[[owner of spell check]]`

*In the Apply form, type `alex@` in Email and `5.2` in GPA.*

"Same validation, inline: the GPA must be between 0 and 4.33."

*In "Why this program?", type `I want to deepen my knowlege of applied reserch.`*

"The **statement is spell-checked** as you type, with the same vocabulary, trie and edit distance as the search box. *knowlege* and *reserch* are underlined; the fix is one click, and names are left alone. The line below says which of the program's main topics you mention."

*Click the fixes, choose a term, submit.*

"You can apply once per program, even if two submissions arrive together, and a passed deadline disables the button and the server refuses the form."

### 6:30 – 7:45 · Advisor and crawler — `[[owner of crawler modules]]` (each member names their university)

*Switch to the advisor tab.*

"Advisors accept or reject each application with a note. Omar's statement repeats Priya's: longest common subsequence over words gives 95%, and KMP highlights the copied passage."

*Point at Program data.*

"Each university is its own crawler module behind one interface. [[Each member, one sentence: 'I built the ___ adapter; its listing is ___, and it extracts ___.']] They share a **breadth-first web crawler**: an array-deque frontier, a hash set of visited URLs, one host, a delay between requests, timeouts and retries. A failed page keeps its old snapshot, so a refresh never loses data."

*Start a Windsor refresh (45 pages, about 30 seconds) and show the progress line; it keeps running in the background while you talk.*

"McGill builds its listing with JavaScript, so we refresh its known pages. UBC's and Alberta's listings need a browser: our Selenium crawlers drive Chrome through their filters, and the desk shows which method the last run used."

### 7:45 – 8:30 · Quality and close — `[[speaker 1]]`

"Behind this are 235 JUnit tests: every data structure, the regex patterns, the crawler against a fake site, and the full alumni journey over HTTP, plus tests that fail if a page is named after a course feature or feature code uses a library sort. Passwords use PBKDF2, forms carry CSRF tokens, and errors never show a stack trace. Thank you; we're happy to take questions."

---

## Click list (for the person driving)

1. Landing → *Create alumni account* → bad email, month, password → *Sign in* as `alumni`.
2. Search page → type `mach` → type `machne lea` → search `enginering` → *Search for enginering anyway*.
3. Search `data science` → open *Why this rank?* on card 1 → sort *Best value* → open *Fits my budget*: `20000`, domestic, Master's, *Deadline not passed yet* → *Apply filters* → *Compare universities*.
4. Open *Master of Data Science (MDS)* → facts → topics → *Same program at other universities*.
5. Apply: bad email and GPA → fix → statement `I want to deepen my knowlege of applied reserch.` → click the two fixes → choose a term → submit.
6. Advisor tab → open Omar Haddad's flagged statement → accept the application → *Program data* → *Start crawl* for Windsor. To make it shorter, start the portal with `-Dfinder.maxPages=5`.
7. (If asked) alumnus tab → *My applications* shows *Accepted*.

Peng’s updated local demonstration and attribution are in [peng-contribution.md](peng-contribution.md). Earlier performance and similarity examples in this team script are baseline examples; the local integration verification uses the screenshots in `peng-screenshots/`.
