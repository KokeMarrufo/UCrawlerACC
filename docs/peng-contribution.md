# Peng Guo contribution

Peng Guo · Group 8 · December 1, 2026

## Responsibilities

I am responsible for University of Toronto crawling and data integration, Toronto-specific HTML parsing, frequency counting and inverted indexing. I connected the page word count to Meng Wang’s shared Boyer–Moore matcher. It uses the saved document from Corpus. The project retains its shared inverted index for search and ranking. My integration work covers the Toronto refresh and parser, saved text loading, catalog compatibility and checks across the shared corpus.

## Toronto crawling and parsing

`TorontoCrawler` groups degree records by normalized source URL and uses the shared HTTP fetcher once per source page. Each degree keeps its own ID and snapshot. Robots rules, delay, cancellation and the page limit are respected. A failed fetch leaves the old snapshot available.

`TorontoParser` selects the Toronto main section and uses the shared HtmlParser to remove non-content blocks, extract the title and read the overview. It rejects empty or blocked pages. The shared storage and HTML parser load the result. Two missing MBA bodies are restored from original text snapshots, with their source URLs and capture times preserved.

The discovery merge preserves existing degrees that share a URL. The Toronto catalog writer keeps the 38-column format. Refreshing text does not replace the detailed CSV fees or dates. Missing or non-comparable values stay empty. Discovery adds basic page information; it does not fill all 38 fields for new degrees.

## Inverted indexing and frequency count

`InvertedIndex.java` stores a HashMap from each word to a LinkedHashMap of document IDs and Posting records. `Posting.java` stores word positions in a growable integer array. The index is built when the corpus loads and rebuilt after a completed refresh.

For example, computer -> page A -> [0, 2] means that computer occurs twice on page A. `FrequencyCount` validates the query and searches the selected page’s normalized text with Boyer–Moore. Spaces around the word enforce whole-word matching. On a mismatch, the last-occurrence table determines the shift. Both result cards and program details call this counter. Phrase matching checks consecutive positions using binary search.

The most-mentioned topics retain the existing HashMap counting and binary heap. Search-frequency tracking and page ranking remain separate shared modules. My tests check the Boyer–Moore counts against the shared index and independent token counts.

## Data and validation

Toronto has 157 degree records and 38 CSV columns. All 408 records across five universities have saved text: 406 HTML snapshots and two original Toronto text snapshots. These are per-record counts, not unique URLs. The original Toronto catalog remains unchanged.

The suite passed all 257 tests with the shared matcher, including eight integration test methods added by this PR. The frequency regression compares four selected words across all 408 records against independent token counts and checks invalid input and unknown documents. Toronto integration tests cover shared URLs, degree preservation, CSV schema, failed refreshes, robots rules, cancellation and original-text provenance.

Actual local screenshots show Toronto Computer Science with computer ×7 and a one-page Toronto refresh retaining 157 records with zero failures. The one-page demonstration does not represent a fresh download of all 157 records. Screenshots of the retained index implementation are in `peng-screenshots/`.

## Demonstration

1. Start `./run-local.command` and open http://127.0.0.1:8748/. The demo refresh limit defaults to one source page.
2. Sign in with the existing demo account, search computer, then choose Toronto.
3. Open MSc Computer Science (`UTFC27E12259`) and show computer ×7. Both card and detail counts come from Boyer–Moore.
4. In VS Code, show `FrequencyCount.countWord`. Follow its call to BoyerMoore.evaluateFrequency and trace a right-to-left comparison and a bad-character shift. Then show the independent index check in `FrequencyIntegrationTest`.
5. In the advisor desk, select Toronto and start a refresh with discovery unchecked. Show the result and rebuilt corpus.

Run `./test-local.command` for verification. The tests use saved fixtures and local servers. First-time builds may need internet access for Maven dependencies and plugins.

## Group documentation

My section documents the shared index integration and the page word count using Meng Wang’s shared matcher. Other members' final ownership remains for the group to complete. Historical team performance measurements are labelled as baseline results. The personal report, slides, speaker notes and demo script cover the shared matcher and the document lookup in Corpus. The screenshots show the earlier portal run.

Editable personal materials: [Word report, PowerPoint slides and demo notes](peng-materials/README.md).
