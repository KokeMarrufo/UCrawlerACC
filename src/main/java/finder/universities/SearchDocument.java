package finder.universities;

/**
 * One indexed program page.
 *
 * @param docId        the program id, which is also the inverted-index document id
 * @param universityId registry id of the university ("ubc", "toronto", ...)
 * @param name         program name from the catalog
 * @param url          the page the text came from
 * @param text         title, description and visible text of the saved page; the catalog fields
 *                     when no page snapshot exists
 * @param source       where {@code text} came from
 * @param snapshot     path of the parsed snapshot relative to the pages directory, or ""
 * @param fetchedAt    when the snapshot was fetched (ISO-8601), or ""
 */
public record SearchDocument(
        String docId,
        String universityId,
        String name,
        String url,
        String text,
        TextSource source,
        String snapshot,
        String fetchedAt) {

    public enum TextSource {
        PAGE_SNAPSHOT("Parsed from the saved program page"),
        TEXT_SNAPSHOT("Parsed from the original collector's saved page text"),
        CATALOG_FIELDS("Catalog fields only (no saved page yet)");

        private final String label;

        TextSource(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public boolean savedPage() {
        return source == TextSource.PAGE_SNAPSHOT || source == TextSource.TEXT_SNAPSHOT;
    }
}
