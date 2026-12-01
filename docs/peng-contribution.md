# Peng Guo contribution

Peng Guo · 110217821 · Group 8 · December 1, 2026

This branch adapts my Toronto crawler, parsing and Boyer–Moore counting work to the current Graduate Program Finder. It keeps the shared search, program detail and advisor workflow. No separate course-feature page was added.

## What I added

1. **Toronto refresh:** `finder.sources.toronto.TorontoCrawler` groups degree records by source URL, then uses the shared HTTP fetcher once per page. It follows robots.txt, delays, cancellation and the page limit. A failed fetch leaves the old snapshot available. Each degree keeps its own id and saved snapshot.
2. **Toronto parsing:** `TorontoParser` uses Jsoup to extract the main content and overview, remove navigation and scripts, and reject empty or blocked pages. The shared `PageStore` and `HtmlParser` still handle storage and corpus loading. Two missing MBA bodies were recovered from the original collector's text files, with their URLs and October 30 UTC capture times preserved. The UI identifies these as original saved text, not newly downloaded HTML.
3. **Frequency count:** `finder.text.WordCounter` counts whole words using Boyer–Moore's bad-character rule. `SearchService.frequency` calls it for query-word counts on a program detail page. Shared `Tokens` makes case and accents consistent with the search index; words contain letters and have at least two characters. An individual count can include common words such as `the`.

The site-specific parsing rules are my contribution; Jsoup is an external library. Integration changes also include the refresh/save hooks, the schema-preserving CSV overload, the cached-degree merge fix, and original-text loading/source labels in the corpus.

The result cards retain the shared inverted-index counts. Top topics retain the shared `FrequencyCount` and binary heap, including their existing filters. The shared index, ranking, login, application workflow and high-frequency topic algorithm are team work, not new modules authored by me in this integration.

## Data and merge behavior

Toronto has 157 degree records and 38 CSV columns. All 157 records now have saved source-page text. Across the five universities, all 408 records have saved text: 406 HTML snapshots and two original Toronto text snapshots. These are per-record snapshot counts, not unique URL counts.

The original Toronto CSV is byte-for-byte unchanged. Its SHA-256 is `0c9017f3a3342d6da202d14e6c0f4a78069594ada7bca73516202ca67f02f2b1`.

The shared discovery merge now preserves all cached degrees, including degrees sharing a URL. Toronto's catalog writer retains its 38-column schema when discovery adds a row. Refreshing page text does not replace the detailed fees or dates in the CSV. Missing or non-comparable values stay empty. The optional shared discovery finds program pages; it does not fully extract all 38 fields for new degrees.

## Verification

- All **245 JUnit tests** passed on December 1, 2026, with zero failures, errors or skips, including 10 new test methods for this integration.
- A December 1 runtime check started the portal with `run-local.command`, signed in as both demo roles, searched Toronto, verified `computer ×7` on the MSc Computer Science page, loaded both original MBA text pages and opened the advisor desk. The launcher allows Maven to download missing plugins instead of forcing offline mode.
- Four selected words were checked for every one of the **408 records**: independent token counts, Boyer–Moore counts and index counts agree.
- Additional randomized cases check adjacent words, punctuation, case and accents. Invalid words and unknown records are rejected.
- Tests verify shared-URL fetching, degree preservation, original text provenance, robots.txt, cancellation and failed-refresh behavior.
- A real advisor-page refresh on November 30 fetched and saved **one Toronto source page**, retained **157 programs**, and reported **zero failures**. The screenshot records a 1.6-second run. This was a one-page live check, not a new live download of all 157 records.
- Toronto MSc Computer Science (`UTFC27E12259`) shows **computer ×7** on the search card and detail page. The count uses the current saved corpus, including the shared title/description/body preparation.

Actual screenshots are in `peng-screenshots/`: `toronto-refresh.jpg`, `word-count.jpg`, `original-text-source.jpg`, and `word-counter-source.jpg`. They are captures of the local app and the actual VS Code file. Cropped versions in the personal report only remove surrounding UI.

## Local demonstration

Run `./run-local.command` and open `http://127.0.0.1:8748/`. On this Mac the script uses the existing sibling Java/Maven tools; elsewhere it uses installed Java and Maven. The first build needs internet access if Maven dependencies or plugins are not cached. It limits a demonstration crawl to one source page by default. Set `FINDER_MAX_PAGES` to a different positive value to change that limit.

Sign in as the existing demo alumni account (`alumni` / `Alumni#2026`), choose Toronto and search `computer`. Open MSc Computer Science and show **What this page talks about**. The current count is seven. The actual matching loop is in `src/main/java/finder/text/WordCounter.java`.

For crawling, sign in as the existing advisor account (`advisor` / `Advisor#2026`), select Toronto under **Program data**, leave discovery unchecked, and start a refresh. The shared page displays progress and rebuilds the index afterwards. Do not describe this HTTP refresh as Selenium; the earlier standalone collector used Selenium.

Run `./test-local.command` for the complete test suite. The tests use local servers and saved fixtures; the separate live refresh uses the official website.

## Remaining group work

This contribution is proposed for review before merging into main. The group report still has placeholders for other members and shared-module ownership. Those are separate from the implemented Toronto and counting work. The personal Word report and demonstration notes describe this local integration; the old standalone GradFinder report describes a different implementation and should not be used for this branch.

The personal contribution covers a crawler, HTML parsing and frequency count. These correspond to the project's required feature categories and the feature combination described in the Excellent rubric band. The rubric also judges implementation complexity, explanation, presentation and the complete group submission; a category count is not itself a score.
