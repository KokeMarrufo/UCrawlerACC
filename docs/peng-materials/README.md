# Peng Guo presentation materials

Updated December 1, 2026. These files describe the shared-index version of PR #2.

- [Personal report (Word)](Peng_Guo_UCrawlerACC_Report.docx)
- [Personal presentation (PowerPoint)](Peng_Guo_UCrawlerACC_Presentation.pptx)
- [Demo notes (Word)](Peng_Guo_UCrawlerACC_Demo_Notes.docx)

Peng is responsible for Toronto crawling and parsing, frequency counting and inverted indexing. The existing shared index and counting implementation is retained. The report and slides include actual screenshots; the presentation speaker notes explain each slide.

Validation: 243 tests passed; the restarted portal shows computer ×7 on both the Toronto Computer Science result card and detail page.

The slides explicitly list TorontoCrawler.java, TorontoParser.java, InvertedIndex.java, Posting.java, FrequencyCount.java and SearchService.java. The report and speaker notes use the same file names and roles. The 243-test result is for this PR branch.
