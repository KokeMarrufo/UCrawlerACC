# Peng Guo presentation materials

Updated December 8. These files cover the shared Boyer–Moore implementation from Meng Wang’s PR #3. For the demo steps, see [Peng’s contribution notes](../peng-contribution.md#demonstration).

- [Personal report (Word)](Peng_Guo_UCrawlerACC_Report.docx)
- [Personal presentation (PowerPoint)](Peng_Guo_UCrawlerACC_Presentation.pptx)
- [Demo notes (Word)](Peng_Guo_UCrawlerACC_Demo_Notes.docx)

Peng is responsible for Toronto crawling and parsing, frequency counting and inverted indexing. The result cards and program details count whole words with Boyer–Moore. The report and slides include actual screenshots; the presentation speaker notes explain each slide.

The integration test confirms computer ×7 on both the Toronto Computer Science result card and detail page.

Slide 3 explains the shared inverted index. Slide 4 shows how FrequencyCount reads from Corpus and calls Meng Wang’s BoyerMoore matcher. Slides 5 and 6 cover validation and the live demonstration. The report and speaker notes use the same file names and roles. With the shared matcher, all 257 tests passed, including checks for the count on both the result card and detail page.
