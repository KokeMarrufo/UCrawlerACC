# Peng Guo presentation materials

Updated December 6. These files cover the Boyer–Moore implementation in commit df4f2ae. For the demo steps, see [Peng’s contribution notes](../peng-contribution.md#demonstration).

- [Personal report (Word)](Peng_Guo_UCrawlerACC_Report.docx)
- [Personal presentation (PowerPoint)](Peng_Guo_UCrawlerACC_Presentation.pptx)
- [Demo notes (Word)](Peng_Guo_UCrawlerACC_Demo_Notes.docx)

Peng is responsible for Toronto crawling and parsing, frequency counting and inverted indexing. The result cards and program details count whole words with Boyer–Moore. The report and slides include actual screenshots; the presentation speaker notes explain each slide.

At the time of the presentation, 243 tests passed; the restarted portal shows computer ×7 on both the Toronto Computer Science result card and detail page.

Slide 3 introduces FrequencyCount.boyerMooreCount and distinguishes the shared index from the displayed count. The report and speaker notes use the same file names and roles. After merging main, all 257 tests passed, including checks for the count on both the result card and detail page.
