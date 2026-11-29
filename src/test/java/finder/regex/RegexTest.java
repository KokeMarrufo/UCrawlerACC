package finder.regex;

import finder.crawl.Columns;
import finder.crawl.Program;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Regex validation of user input and crawled cells, and regex pattern finding in pages. */
class RegexTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);

    @ParameterizedTest
    @ValueSource(strings = {"jane.doe@uwindsor.ca", "a+tag@mail.example.com", "x_y@sub-domain.org"})
    void validEmails(String email) {
        assertTrue(FieldValidator.validEmail(email));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "plain", "a@b", "a@b.c", "a b@c.ca", "@uwindsor.ca", "jane@-bad.ca", "jane@uwindsor..ca"})
    void invalidEmails(String email) {
        assertFalse(FieldValidator.validEmail(email));
    }

    @ParameterizedTest
    @CsvSource({
            "519-253-3000, 5192533000",
            "(519) 253-3000, 5192533000",
            "+1 519.253.3000, 5192533000",
            "5192533000, 5192533000"})
    void validCanadianPhonesNormaliseToDigits(String phone, String digits) {
        assertTrue(FieldValidator.validPhone(phone));
        assertEquals(digits, FieldValidator.normalizePhone(phone));
    }

    @ParameterizedTest
    @ValueSource(strings = {"123", "019-253-3000", "519-053-3000", "519-253-30000", "phone", "519 253 30a0"})
    void invalidPhones(String phone) {
        assertFalse(FieldValidator.validPhone(phone));
        assertEquals("", FieldValidator.normalizePhone(phone));
    }

    @ParameterizedTest
    @CsvSource({"0, true", "3.7, true", "3.70, true", "4.33, true", "4.3, true", "4.0, true",
            "4.34, false", "5, false", "3.777, false", "-1, false", "three, false", "'', false"})
    void gpaOnTheCanadianScale(String gpa, boolean valid) {
        assertEquals(valid, FieldValidator.validGpa(gpa));
    }

    @ParameterizedTest
    @CsvSource({"Secret123, true", "abcdefg1, true", "short1, false", "allletters, false", "12345678, false",
            "'with space1', false"})
    void passwordsNeedLengthLetterAndDigit(String password, boolean valid) {
        assertEquals(valid, FieldValidator.validPassword(password));
    }

    @ParameterizedTest
    @CsvSource({"jdoe, true", "j.doe_2026, true", "2cool, false", "ab, false", "bad name, false"})
    void usernames(String username, boolean valid) {
        assertEquals(valid, FieldValidator.validUsername(username));
    }

    @Test
    void graduationMustBeAPastOrCurrentMonth() {
        assertEquals("", FieldValidator.checkField("graduation", "2024-04", TODAY));
        assertEquals("", FieldValidator.checkField("graduation", "2026-11", TODAY));
        assertTrue(FieldValidator.checkField("graduation", "2027-05", TODAY).contains("future"));
        assertTrue(FieldValidator.checkField("graduation", "2024-13", TODAY).contains("YYYY-MM"));
    }

    @Test
    void startTermMustBeUpcoming() {
        assertEquals("", FieldValidator.checkField("startTerm", "Fall 2027", TODAY));
        assertTrue(FieldValidator.checkField("startTerm", "Fall 2026", TODAY).contains("already started"));
        assertTrue(FieldValidator.checkField("startTerm", "Fall 2035", TODAY).contains("three years"));
        assertTrue(FieldValidator.checkField("startTerm", "Autumn 2027", TODAY).contains("Choose"));
        assertEquals(List.of("Winter 2027", "Spring 2027", "Summer 2027", "Fall 2027"),
                FieldValidator.upcomingTerms(TODAY, 4));
    }

    @Test
    void statementLengthAndPlainText() {
        assertTrue(FieldValidator.checkField("statement", "Too short", TODAY).contains("at least 50"));
        assertEquals("", FieldValidator.checkField("statement", "x".repeat(60), TODAY));
        assertTrue(FieldValidator.checkField("statement", "<script>alert(1)</script>" + "x".repeat(60), TODAY)
                .contains("Plain text"));
        assertTrue(FieldValidator.checkField("statement", "y".repeat(2001), TODAY).contains("under 2000"));
    }

    @Test
    void optionalFieldsAcceptEmptyValues() {
        assertEquals("", FieldValidator.checkField("website", "", TODAY));
        assertEquals("", FieldValidator.checkField("website", "https://linkedin.com/in/jane", TODAY));
        assertFalse(FieldValidator.checkField("website", "javascript:alert(1)", TODAY).isEmpty());
        assertEquals("", FieldValidator.checkField("phoneOptional", "", TODAY));
        assertEquals("Unknown field.", FieldValidator.checkField("nope", "x", TODAY));
    }

    @Test
    void signupFormReportsEveryBadFieldAtOnce() {
        Map<String, String> form = new HashMap<>(Map.of("fullName", "J", "username", "1x", "email", "bad",
                "phone", "12", "graduation", "2030-01", "password", "abc", "confirm", "abc"));
        Map<String, String> errors = FieldValidator.validateSignup(form, TODAY);
        assertEquals(List.of("fullName", "username", "email", "phone", "graduation", "password"),
                List.copyOf(errors.keySet()));

        Map<String, String> good = new HashMap<>(Map.of("fullName", "Zoë O'Neil-Smith", "username", "zoe",
                "email", "zoe@example.ca", "phone", "", "graduation", "2023-06", "password", "Secret123",
                "confirm", "Secret124"));
        assertEquals(Map.of("confirm", "The two passwords do not match."), FieldValidator.validateSignup(good, TODAY));
    }

    @Test
    void moneyAndDateInputs() {
        assertEquals(15000.0, FieldValidator.parseMoneyInput("$15,000"), 1e-9);
        assertEquals(12000.5, FieldValidator.parseMoneyInput("12000.50"), 1e-9);
        assertNull(FieldValidator.parseMoneyInput("15k"));
        assertEquals(LocalDate.of(2027, 1, 15), FieldValidator.parseIsoDate("2027-01-15"));
        assertNull(FieldValidator.parseIsoDate("2027-02-30"));
    }

    @Test
    void catalogCellsAreCheckedAndEmptyCellsAreNotFailures() {
        Program good = new Program("", "Good", "", "https://example.test/good");
        good.setDetail(Columns.PROGRAM_ID, "VGMMSC-CA");
        good.setDetail(Columns.TUITION_DOMESTIC, "5,738.52");
        good.setDetail(Columns.CANADIAN_DEADLINE, "15 January 2027");
        Program bad = new Program("", "Bad", "", "https://example.test/bad");
        bad.setDetail(Columns.PROGRAM_ID, "bad id");
        bad.setDetail(Columns.TUITION_DOMESTIC, "about $5k");
        bad.setDetail(Columns.INTAKE, "Sept 2027");
        FieldValidator.Report report = FieldValidator.validate(List.of(good, bad));
        assertEquals(6, report.cellsChecked());
        assertEquals(List.of("program id", "tuition", "date"),
                report.failures().stream().map(FieldValidator.Failure::kind).toList());
        assertTrue(FieldValidator.check("date", "").valid());
        assertFalse(FieldValidator.check("other", "x").valid());
    }

    // ---------------------------------------------------------------- pattern finding

    private static final String PAGE = """
            Master of Glaciology. Application deadline: 15 January 2027 for September 2027 entry.
            International applicants: applications are due December 1, 2026. Tuition is $7,500.00 per term,
            about CA$22,500 per year. Contact grad.glacier@example.ca or call (519) 253-3000 ext. 2101.
            A minimum GPA of 3.30 is required; IELTS overall 6.5 or TOEFL iBT 92.
            More at https://example.ca/glaciology/apply.
            """;

    @Test
    void factsAreExtractedFromPageText() {
        PatternFinder.Facts facts = PatternFinder.extractFacts(PAGE);
        assertEquals(List.of(LocalDate.of(2027, 1, 15), LocalDate.of(2026, 12, 1)),
                facts.deadlines().stream().map(PatternFinder.Dated::date).toList());
        assertTrue(facts.amountTexts().containsAll(List.of("$7,500.00", "CA$22,500")));
        assertEquals(List.of("grad.glacier@example.ca"), facts.emails());
        assertEquals(List.of("(519) 253-3000 ext. 2101"), facts.phones());
        assertEquals(List.of("https://example.ca/glaciology/apply"), facts.urls());
        assertEquals(List.of("Minimum GPA 3.30", "IELTS 6.5", "TOEFL IBT 92"), facts.requirements());
        assertTrue(facts.dateTexts().contains("September 2027"));
        assertFalse(facts.isEmpty());
    }

    @Test
    void nextDeadlineSkipsPastDates() {
        assertEquals(LocalDate.of(2027, 1, 15), PatternFinder.nextDeadline(PAGE, LocalDate.of(2026, 12, 5)).date());
        assertNull(PatternFinder.nextDeadline(PAGE, LocalDate.of(2027, 6, 1)));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "15 January 2027|2027-01-15",
            "January 15, 2027|2027-01-15",
            "January 2027|2027-01-01",
            "2027-03-09|2027-03-09"})
    void datesInSeveralShapesParse(String text, String iso) {
        assertEquals(LocalDate.parse(iso), PatternFinder.parseDate(text));
    }

    @Test
    void impossibleDatesAreNotParsed() {
        assertNull(PatternFinder.parseDate("31 February 2027"));
        assertNull(PatternFinder.parseDate("soon"));
        assertTrue(PatternFinder.extractFacts(null).isEmpty());
    }

    @Test
    void deadlineSnippetsShowWhereTheDateCameFrom() {
        PatternFinder.Dated first = PatternFinder.deadlines(PAGE).get(0);
        assertEquals("15 January 2027", first.text());
        assertTrue(first.snippet().contains("Application deadline"), first.snippet());
    }

    @Test
    void repeatedFactsAreListedOnce() {
        PatternFinder.Facts facts = PatternFinder.extractFacts(
                "Email grad@example.ca. Questions: grad@example.ca. Fee $100. Fee $100.");
        assertEquals(List.of("grad@example.ca"), facts.emails());
        assertEquals(List.of("$100"), facts.amountTexts());
        assertEquals(2, facts.total());
    }

    @Test
    void socialMediaLinksAreNotFacts() {
        PatternFinder.Facts facts = PatternFinder.extractFacts("Follow https://www.facebook.com/uwindsor "
                + "https://twitter.com/uwindsor https://x.com/ubc https://www.linkedin.com/school/ubc "
                + "https://youtu.be/abc https://www.instagram.com/ubc and apply at https://grad.ubc.ca/apply. "
                + "Not social: https://xenon.example.com/x https://boxed.com/");
        assertEquals(List.of("https://grad.ubc.ca/apply", "https://xenon.example.com/x", "https://boxed.com/"), facts.urls());
    }

    @Test
    void feesKeepTheirContextAndPastDatesAreMarked() {
        PatternFinder.Facts facts = PatternFinder.extractFacts(PAGE);
        PatternFinder.Dated fee = facts.amounts().get(0);
        assertEquals("$7,500.00", fee.text());
        assertTrue(fee.snippet().contains("Tuition is $7,500.00 per term"), fee.snippet());
        PatternFinder.Dated december = facts.dates().stream().filter(d -> d.text().equals("December 1, 2026")).findFirst().orElseThrow();
        assertTrue(december.pastOn(LocalDate.of(2026, 12, 2)));
        assertFalse(december.pastOn(LocalDate.of(2026, 12, 1)), "the deadline day itself is not past");
        assertFalse(fee.pastOn(LocalDate.of(2030, 1, 1)), "amounts are never past");
    }

    @Test
    void feesAreOneLabelledLinePerAmount() {
        String ubc = "Fees Canadian Diplomat International Application Fee $120.75 $168.25 Tuition * Installments per "
                + "year 3 Tuition per installment $12,189.91 $19,922.64 Program Fee $36,569.73 $59,767.92 Other Fees "
                + "and Costs Student Fees (yearly) $1,203.20 (approx.) Costs of living offer (if admitted) Deposit "
                + "requirement $3000.00 * Regular tuition. Application Fee $120.75 again. The school administers over "
                + "$35 million in scholarships.";
        List<String> lines = PatternFinder.feeLines(ubc, 8).stream()
                .map(line -> line.label() + ": " + String.join(" · ", line.amounts())).toList();
        assertEquals(List.of("Application fee: $120.75 · $168.25", "Tuition per installment: $12,189.91 · $19,922.64",
                "Program fee: $36,569.73 · $59,767.92", "Student fees (yearly): $1,203.20", "Deposit requirement: $3,000"),
                lines, "each amount once, under its label; '$35 million' is not a fee");
        assertTrue(PatternFinder.feeLines(null, 8).isEmpty());
    }
}
