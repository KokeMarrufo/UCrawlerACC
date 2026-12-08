package finder.portal;

import finder.crawl.PageFetcher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The alumni journey over real HTTP against a portal on a temporary copy of the Windsor and McGill
 * data: sign up, search, open a program, apply, get a decision, and the error paths around it.
 */
class PortalFlowTest {
    private static final Pattern CSRF = Pattern.compile("name=\"csrf\" value=\"([^\"]+)\"");
    private static final Pattern FIRST_PROGRAM = Pattern.compile("href=\"/program\\?id=([A-Z0-9-]+)");

    @TempDir
    Path dir;
    private final List<PortalServer> started = new ArrayList<>();

    @AfterEach
    void stopAll() {
        started.forEach(PortalServer::stop);
    }

    private PortalServer portal(Duration idle, java.util.function.Supplier<PageFetcher> fetchers) throws IOException {
        Path data = copyData();
        PortalServer server = new PortalServer(new PortalServer.Config(data, data.resolve("pages"), "127.0.0.1", 0,
                idle, Duration.ofHours(12), "Alumni#2026", "Advisor#2026", 1_000,
                fetchers, 0, 3)).start();
        started.add(server);
        return server;
    }

    /** A temporary copy of the Windsor and McGill catalogs and saved pages (made once per test). */
    private Path copyData() throws IOException {
        Path data = dir.resolve("data");
        if (Files.notExists(data)) {
            Files.createDirectories(data);
            for (String id : List.of("windsor", "mcgill")) {
                Files.copy(Path.of("data", id + "_programs.csv"), data.resolve(id + "_programs.csv"));
                Path from = Path.of("data", "pages", id);
                Path to = data.resolve("pages").resolve(id);
                Files.createDirectories(to);
                try (Stream<Path> pages = Files.list(from)) {
                    for (Path page : pages.toList()) {
                        Files.copy(page, to.resolve(page.getFileName()), StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            }
        }
        return data;
    }

    private PortalServer portal() throws IOException {
        return portal(Duration.ofMinutes(30), () -> url -> PageFetcher.FetchResult.failed(url, 0, "offline", 1));
    }

    /** A tiny browser: keeps cookies, does not follow redirects, remembers the last CSRF token. */
    static final class Browser {
        final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
        final String base;
        final Map<String, String> cookies = new LinkedHashMap<>();
        String csrf = "";

        Browser(PortalServer server) {
            base = "http://127.0.0.1:" + server.port();
        }

        HttpResponse<String> get(String path) throws Exception {
            return send(HttpRequest.newBuilder(URI.create(base + path)).GET());
        }

        HttpResponse<String> post(String path, Map<String, String> form) throws Exception {
            Map<String, String> body = new LinkedHashMap<>(form);
            body.putIfAbsent("csrf", csrf);
            StringBuilder encoded = new StringBuilder();
            body.forEach((k, v) -> encoded.append(encoded.isEmpty() ? "" : "&")
                    .append(URLEncoder.encode(k, StandardCharsets.UTF_8)).append('=')
                    .append(URLEncoder.encode(v, StandardCharsets.UTF_8)));
            return send(HttpRequest.newBuilder(URI.create(base + path))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(encoded.toString())));
        }

        HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
            if (!cookies.isEmpty()) {
                StringBuilder header = new StringBuilder();
                cookies.forEach((k, v) -> header.append(header.isEmpty() ? "" : "; ").append(k).append('=').append(v));
                request.header("Cookie", header.toString());
            }
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            for (String setCookie : response.headers().allValues("Set-Cookie")) {
                String pair = setCookie.split(";", 2)[0];
                String name = pair.substring(0, pair.indexOf('='));
                String value = pair.substring(pair.indexOf('=') + 1);
                if (value.isEmpty() || setCookie.contains("Max-Age=0")) {
                    cookies.remove(name);
                } else {
                    cookies.put(name, value);
                }
            }
            Matcher token = CSRF.matcher(response.body());
            if (token.find()) {
                csrf = token.group(1);
            }
            return response;
        }

        String location(HttpResponse<String> response) {
            return response.headers().firstValue("Location").orElse("");
        }

        /** Signs in and opens the landing page, as a browser following the redirect would. */
        HttpResponse<String> signIn(String username, String password) throws Exception {
            get("/");
            HttpResponse<String> response = post("/login", Map.of("username", username, "password", password));
            if (response.statusCode() == 303) {
                get(location(response));
            }
            return response;
        }
    }

    private static Map<String, String> applicationForm(String programId) {
        Map<String, String> form = new LinkedHashMap<>(PortalStoresTest.application());
        form.put("id", programId);
        form.put("startTerm", "Fall " + (LocalDate.now().getYear() + 1));
        return form;
    }

    @Test
    void alumniJourneyFromSignUpToDecision() throws Exception {
        PortalServer server = portal();
        Browser ana = new Browser(server);

        HttpResponse<String> landing = ana.get("/");
        assertEquals(200, landing.statusCode());
        assertTrue(landing.headers().firstValue("Content-Security-Policy").orElse("").contains("script-src 'self'"));
        assertEquals("DENY", landing.headers().firstValue("X-Frame-Options").orElse(""));

        Map<String, String> bad = new LinkedHashMap<>(PortalStoresTest.signup("ana", "not-an-email"));
        HttpResponse<String> invalid = ana.post("/signup", bad);
        assertEquals(422, invalid.statusCode());
        assertTrue(invalid.body().contains("aria-invalid=\"true\""));
        assertFalse(invalid.body().contains("Secret123"), "passwords are not echoed back");

        HttpResponse<String> created = ana.post("/signup", PortalStoresTest.signup("ana", "ana@example.ca"));
        assertEquals(303, created.statusCode());
        assertEquals("/app?flash=welcome", ana.location(created));
        assertTrue(ana.cookies.containsKey(Web.SESSION_COOKIE));

        HttpResponse<String> home = ana.get("/app?flash=welcome");
        assertTrue(home.body().contains("Welcome, Ana"));
        assertTrue(home.body().contains("data-complete=\"/api/complete\""));

        HttpResponse<String> corrected = ana.get("/app?q=enginering");
        assertTrue(corrected.body().contains("Showing results for <strong>engineering</strong>"), "spelling is fixed in the search");
        assertTrue(corrected.body().contains("Why this rank?"));
        assertTrue(corrected.body().contains("come first; then those that use your words as a phrase; then those with more "
                + "of your words in the program name; then more phrase uses; then the most mentions."),
                "the rank explanation follows KeywordRanker.ORDER");
        assertTrue(corrected.body().contains("Recent:"), "search history sits next to the search bar");

        HttpResponse<String> complete = ana.get("/api/complete?q=engin");
        assertTrue(complete.body().contains("\"word\":\"engineering\""), complete.body());
        HttpResponse<String> fix = ana.get("/api/complete?q=enginering");
        assertTrue(fix.body().contains("\"fix\":true"), fix.body());
        HttpResponse<String> finished = ana.get("/api/complete?q=enginering+");
        assertTrue(finished.body().startsWith("[{\"word\":\"engineering\""), finished.body());

        HttpResponse<String> filtered = ana.get("/app?q=science&uni=mcgill");
        assertTrue(filtered.body().contains("McGill"));
        assertFalse(filtered.body().contains("class=\"uni-badge u-windsor\""), "the university filter applies to results");

        HttpResponse<String> results = ana.get("/app?q=computer+science&uni=windsor");
        Matcher first = FIRST_PROGRAM.matcher(results.body());
        assertTrue(first.find());
        String programId = first.group(1);
        HttpResponse<String> program = ana.get("/program?id=" + programId + "&q=computer+science");
        assertEquals(200, program.statusCode());
        assertTrue(program.body().contains("Your search “computer science” on this page"));
        assertTrue(program.body().contains("From the official page"));
        for (String row : List.of("Maximum time", "Minimum admission average", "English requirement")) {
            assertTrue(program.body().contains("<dt>" + row + "</dt>"), row + " is a Key facts row");
        }
        assertTrue(program.body().contains("id=\"similar\""), "same program at other universities, on the same page");
        assertFalse(program.body().contains("Find similar programs"), "the old name-words link is gone");

        assertTrue(program.body().contains("data-spell=\"/api/spell\""), "the statement box checks spelling as you type");
        HttpResponse<String> spell = ana.post("/api/spell", Map.of("text", "I want to deepen my knowlege of reserch."));
        assertEquals(200, spell.statusCode());
        assertTrue(spell.body().contains("{\"word\":\"knowlege\",\"start\":20,\"end\":28,\"suggestions\":[\"knowledge\""),
                spell.body());
        assertTrue(spell.body().contains("\"word\":\"reserch\""), spell.body());
        assertEquals("{\"issues\":[]}", ana.post("/api/spell", Map.of("text", "I love research.")).body());
        assertEquals(403, ana.post("/api/spell", Map.of("text", "knowlege", "csrf", "forged")).statusCode());
        assertEquals(413, ana.post("/api/spell", Map.of("text", "a".repeat(2001))).statusCode());

        assertTrue(program.body().contains("data-program=\"" + programId + "\""), "the statement box knows its program");
        assertTrue(program.body().contains("id=\"e-statement-topics\""), "topic hints sit under the statement");
        assertTrue(program.body().contains("This program's main topics: <b>"), "first paint lists the topics");
        List<String> topics = server.search().programTopics(programId);
        assertFalse(topics.isEmpty());
        HttpResponse<String> hinted = ana.post("/api/spell", Map.of("text", "I enjoy " + topics.get(0) + " a lot.",
                "program", programId));
        assertEquals(200, hinted.statusCode());
        assertTrue(hinted.body().contains("\"topics\":{\"mentioned\":[\"" + topics.get(0) + "\"],\"missing\":["),
                hinted.body());
        assertEquals("{\"issues\":[]}", ana.post("/api/spell", Map.of("text", "I love research.", "program", "NOPE")).body(),
                "an unknown program adds no hint");
        assertEquals(403, ana.post("/api/spell", Map.of("text", "x", "program", programId, "csrf", "forged")).statusCode());

        Map<String, String> badApplication = applicationForm(programId);
        badApplication.put("gpa", "5.0");
        HttpResponse<String> rejected = ana.post("/apply", badApplication);
        assertEquals(422, rejected.statusCode());
        assertTrue(rejected.body().contains("4.33"));

        HttpResponse<String> applied = ana.post("/apply", applicationForm(programId));
        assertEquals(303, applied.statusCode());
        assertTrue(ana.location(applied).startsWith("/applications?flash=submitted&id=APP-00001"));
        HttpResponse<String> duplicate = ana.post("/apply", applicationForm(programId));
        assertEquals(422, duplicate.statusCode());
        assertTrue(duplicate.body().contains("You already applied to this program"));
        assertTrue(duplicate.body().contains("<p class=\"form-error\" role=\"alert\">You already applied"),
                "the message sits in the application panel, not only in the banner");
        Map<String, String> staleTab = applicationForm(programId);
        staleTab.put("gpa", "9");
        HttpResponse<String> staleDuplicate = ana.post("/apply", staleTab);
        assertEquals(422, staleDuplicate.statusCode());
        assertTrue(staleDuplicate.body().contains("You already applied to this program"),
                "a second submission with a bad field still explains why it was refused");
        assertEquals(1, server.applications().all().size());

        HttpResponse<String> oldFit = ana.get("/match?run=1&interests=computer+science&maxTuition=30000&residency=domestic");
        assertEquals(303, oldFit.statusCode(), "Program fit is part of search now; old links redirect");
        assertEquals("/app?q=computer+science&sort=fit&maxTuition=30000", ana.location(oldFit));
        HttpResponse<String> fit = ana.get(ana.location(oldFit));
        assertEquals(200, fit.statusCode());
        assertTrue(fit.body().contains("<details class=\"fitpanel card\" open>"), "the filters sit in the results");
        assertTrue(fit.body().contains("Compare universities"));
        assertTrue(fit.body().contains("% fit</strong> = ("), "Why this rank? shows the fit breakdown");
        assertFalse(fit.body().contains("href=\"/match\""), "no separate Program fit page in the navigation");
        HttpResponse<String> browse = ana.get("/app?sort=fit&openOnly=on&level=master");
        assertTrue(browse.body().contains("fit your filters"), "filters alone list every program that fits");
        HttpResponse<String> badBudget = ana.get("/app?q=data&maxTuition=lots");
        assertEquals(200, badBudget.statusCode());
        assertTrue(badBudget.body().contains("aria-invalid=\"true\""), "a bad budget is shown on its field");
        HttpResponse<String> abc = ana.get("/app?q=data&sort=fit&maxTuition=abc");
        assertFalse(abc.body().contains("≤ abc"), "a bad budget is never echoed as if it were an amount");
        assertTrue(abc.body().contains("Filters not applied:"), "the page says why the budget was ignored");
        assertTrue(abc.body().contains("budget ignored (not an amount)"));

        assertEquals(403, ana.get("/admin").statusCode(), "alumni cannot open the advisor desk");

        Browser advisor = new Browser(server);
        HttpResponse<String> advisorIn = advisor.signIn("advisor", "Advisor#2026");
        assertEquals("/admin", advisor.location(advisorIn));
        HttpResponse<String> desk = advisor.get("/admin");
        assertTrue(desk.body().contains("APP-00001"));
        assertTrue(desk.body().contains("Next run: "), "the desk tells the last run's method apart from today's setup");
        assertEquals(303, advisor.post("/admin/decide", Map.of("id", "APP-00001", "status", "accepted", "note", "Welcome")).statusCode());
        assertEquals(ApplicationStore.ACCEPTED, server.applications().byId("APP-00001").status());
        assertTrue(ana.get("/applications").body().contains("Welcome"));

        HttpResponse<String> out = ana.post("/logout", Map.of());
        assertEquals("/?bye=1", ana.location(out));
    }

    @Test
    void advisorDeskFlagsCopiedStatementsAndHighlightsThePassage() throws Exception {
        PortalServer server = portal();
        String mac = "UW8A6F79DF61";
        String term = finder.regex.FieldValidator.upcomingTerms(java.time.LocalDate.now(), 6).get(1);
        String original = "During four years of tutoring first-year students in Kingston I learned that explaining recursion "
                + "with drawings works better than code, and I want to build teaching tools for large introductory courses.";
        String copied = "I learned that explaining recursion with drawings works better than code, and I want to build teaching "
                + "tools for large introductory courses, after four years of tutoring in Sudbury.";
        String unrelated = "I would like to join the Applied Computing program to move from network administration into "
                + "cloud software development, and the internship term is the main reason I chose it.";
        String mcgill = server.search().corpus().programs().stream().filter(p -> p.getUniversityId().equals("mcgill"))
                .findFirst().orElseThrow().getId();
        var store = server.applications();
        var program = server.search().corpus().programById(mac);
        var other = server.search().corpus().programById(mcgill);
        assertTrue(store.submit("u.first", mac, program.getUniversityId(), program.getName(), form("Ada First", term, original)).ok());
        assertTrue(store.submit("u.second", mcgill, other.getUniversityId(), other.getName(), form("Ben Second", term, copied)).ok());
        assertTrue(store.submit("u.third", mac, program.getUniversityId(), program.getName(), form("Cy Third", term, unrelated)).ok());
        assertEquals(1, DemoApplications.seed(store, server.search().corpus(), java.time.LocalDate.now()),
                "only Lena's seed fits the Windsor and McGill test data");
        assertEquals(0, DemoApplications.seed(store, server.search().corpus(), java.time.LocalDate.now()),
                "seeding twice adds nothing");
        assertEquals(4, store.all().size());

        Browser advisor = new Browser(server);
        advisor.signIn("advisor", "Advisor#2026");
        String desk = advisor.get("/admin").body();
        assertTrue(desk.contains("% overlap with APP-00001 (Ada First, sent earlier)"), "the copy names its source");
        assertTrue(desk.contains("% overlap with APP-00002 (Ben Second, sent later)"), "the source sees the later copy");
        assertTrue(desk.contains("Copies the program page: "), "Lena's statement copies the MAC page");
        assertTrue(desk.contains("<mark class=\"copied\">I learned that explaining recursion with drawings works better than code"),
                desk.substring(Math.max(0, desk.indexOf("mark class") - 200), Math.min(desk.length(), desk.indexOf("mark class") + 400)));
        assertTrue(desk.contains("<mark class=\"copied\">course-based, professional program that will provide students"));
        String third = desk.substring(desk.indexOf("APP-00003"), desk.indexOf("APP-00003") + 3000);
        String row = third.substring(0, third.contains("</tr>") ? third.indexOf("</tr>") : third.length());
        assertFalse(row.contains("pill overlap"), "an original statement sharing only short phrases is not flagged");
    }

    private static Map<String, String> form(String name, String term, String statement) {
        return Map.of("fullName", name, "email", name.toLowerCase(Locale.ROOT).replace(' ', '.') + "@example.com",
                "phone", "4165550123", "gpa", "3.50", "startTerm", term, "website", "", "statement", statement);
    }

    @Test
    void noPageOrNavItemIsNamedAfterACourseFeature() throws Exception {
        PortalServer server = portal();
        Browser alumni = new Browser(server);
        alumni.signIn("alumni", "Alumni#2026");
        Browser advisor = new Browser(server);
        advisor.signIn("advisor", "Advisor#2026");
        String programId = server.search().corpus().programs().get(0).getId();
        List<String> pages = new ArrayList<>();
        pages.add(new Browser(server).get("/").body());
        pages.add(new Browser(server).get("/?tab=signup").body());
        for (String path : List.of("/app", "/app?q=enginering", "/app?q=zzzqqq", "/program?id=" + programId + "&q=data",
                "/app?sort=fit&maxTuition=20000&openOnly=on", "/app?q=data&sort=fit&level=master", "/applications",
                "/app?q=civil+engineering&cmp=MG065B4ACD2D&cmp=UWDC8D2C9246",
                "/program?id=MG065B4ACD2D&cmp=UWDC8D2C9246")) {
            pages.add(alumni.get(path).body());
        }
        DemoApplications.seed(server.applications(), server.search().corpus(), java.time.LocalDate.now());
        pages.add(advisor.get("/admin").body());
        for (String html : pages) {
            String text = html.toLowerCase(Locale.ROOT);
            for (String banned : List.of("spell check", "regex", "regular expression", "inverted index", "pattern search",
                    "pattern finder", "edit distance", "binary heap", "mergesort", "avl tree", "search frequency",
                    "frequency count", "word completion", "benchmark", "cosine", "longest common subsequence", "knuth",
                    "boyer")) {
                assertFalse(text.contains(banned), "UI mentions \"" + banned + "\"");
            }
        }
        HttpResponse<String> oldTool = advisor.get("/admin?pattern=IELTS&bench=thesis");
        assertEquals(200, oldTool.statusCode());
        assertFalse(oldTool.body().contains("IELTS"), "the removed advisor tools stay removed");
    }

    @Test
    void alumniCompareProgramsSideBySide() throws Exception {
        PortalServer server = portal();
        Browser alumni = new Browser(server);
        alumni.signIn("alumni", "Alumni#2026");

        // There is no separate comparison page: it opens inside the results page and the program page.
        assertEquals(404, alumni.get("/compare?id=MG065B4ACD2D&id=UWDC8D2C9246").statusCode(), "no /compare page");

        // Every result card can be picked; the tray reloads the same results with the picks.
        String results = alumni.get("/app?q=civil+engineering").body();
        assertTrue(results.contains("id=\"compareform\" class=\"comparetray\" method=\"get\" action=\"/app#compare\""),
                "results page has the compare tray, submitting to itself");
        assertTrue(results.contains("name=\"cmp\" form=\"compareform\" value=\""), "cards have a Compare box");
        assertFalse(results.contains("id=\"compare\""), "no comparison until programs are picked");

        HttpResponse<String> page = alumni.get(
                "/app?q=civil+engineering&cmp=MG065B4ACD2D&cmp=UWDC8D2C9246&cmp=MGD54130A4CE");
        assertEquals(200, page.statusCode());
        String html = page.body();
        assertTrue(html.indexOf("id=\"compareform\"") < html.indexOf("id=\"compare\""), "the panel opens under the tray");
        assertTrue(html.contains("<details class=\"fitpanel card sbspanel\" id=\"compare\" open"), "expandable panel");
        for (String expected : List.of("Compare programs", "Civil Engineering (PhD, MASc",
                "Civil Engineering (M.Sc., Thesis)", "Degree type", "Department / faculty", "Description", "Keywords",
                "What they have in common", "Where they differ", "% alike", "Close comparison")) {
            assertTrue(html.contains(expected), "comparison shows " + expected);
        }
        assertTrue(html.contains("class=\"same\"") || html.contains("class=\"diff\""));
        assertTrue(html.contains("value=\"MG065B4ACD2D\" data-name=") && html.contains("\" checked> Compare"),
                "picked cards stay ticked");
        // Removing one of three keeps the other two and the search; the residency switch keeps the picks.
        assertTrue(html.contains("/app?q=civil+engineering&amp;cmp=UWDC8D2C9246&amp;cmp=MGD54130A4CE#compare"), "remove link");
        assertTrue(html.contains("cmpres=international"), "residency switch");

        // On a program page, "Compare side by side" opens the comparison inside the similar programs.
        String program = alumni.get("/program?id=MG065B4ACD2D").body();
        assertTrue(program.contains("/program?id=MG065B4ACD2D&amp;cmp="), "similar programs link to an inline comparison");
        String inline = alumni.get("/program?id=MG065B4ACD2D&cmp=UWDC8D2C9246").body();
        int similar = inline.indexOf("id=\"similar\"");
        assertTrue(similar >= 0 && similar < inline.indexOf("id=\"compare\""), "panel sits inside Same program at other universities");
        assertTrue(inline.contains("Where they differ"));

        // Bad picks are reported inside the panel; the page itself still works.
        HttpResponse<String> one = alumni.get("/app?q=civil+engineering&cmp=MG065B4ACD2D");
        assertEquals(200, one.statusCode());
        assertTrue(one.body().contains("Pick at least two programs to compare."));
        String bad = alumni.get("/app?q=civil+engineering&cmp=MG065B4ACD2D&cmp=%3Cscript%3E").body();
        assertTrue(bad.contains("We could not find program"));
        assertFalse(bad.contains("<script>"), "ids are escaped");
        assertTrue(alumni.get("/app?q=civil+engineering&cmp=MG065B4ACD2D,UWDC8D2C9246").body().contains("Where they differ"),
                "comma-separated ids work too");
    }

    @Test
    void formsWithoutTheirTokenAreRefused() throws Exception {
        PortalServer server = portal();
        Browser ana = new Browser(server);
        ana.signIn("alumni", "Alumni#2026");
        ana.csrf = "forged";
        HttpResponse<String> forged = ana.post("/apply", applicationForm(server.search().corpus().programs().get(0).getId()));
        assertEquals(403, forged.statusCode());
        assertTrue(forged.body().contains("This form expired"));
        assertTrue(server.applications().all().isEmpty());

        Browser stranger = new Browser(server);
        assertEquals(403, stranger.post("/login", Map.of("username", "alumni", "password", "Alumni#2026", "csrf", "x")).statusCode());
    }

    @Test
    void wrongPasswordsAreThrottledAndOldDefaultsDoNotWork() throws Exception {
        PortalServer server = portal();
        Browser guesser = new Browser(server);
        guesser.get("/");
        assertEquals(401, guesser.post("/login", Map.of("username", "admin", "password", "admin")).statusCode());
        for (int i = 0; i < 5; i++) {
            assertEquals(401, guesser.post("/login", Map.of("username", "alumni", "password", "wrong" + i)).statusCode());
        }
        HttpResponse<String> locked = guesser.post("/login", Map.of("username", "alumni", "password", "Alumni#2026"));
        assertEquals(429, locked.statusCode());
        assertTrue(locked.body().contains("Too many failed attempts"));
    }

    @Test
    void unknownPagesWrongMethodsAndApiAccessAreHandled() throws Exception {
        PortalServer server = portal();
        Browser anonymous = new Browser(server);
        assertEquals(404, anonymous.get("/nowhere").statusCode());
        HttpResponse<String> wrongMethod = anonymous.post("/app", Map.of());
        assertEquals(405, wrongMethod.statusCode());
        assertEquals("GET", wrongMethod.headers().firstValue("Allow").orElse(""));
        assertEquals(401, anonymous.get("/api/complete?q=data").statusCode());
        assertEquals(401, anonymous.post("/api/spell", Map.of("text", "knowlege")).statusCode());
        assertEquals("/", anonymous.location(anonymous.get("/app")));
        assertEquals(200, anonymous.get("/static/app.css").statusCode());
        assertEquals(404, anonymous.get("/static/../pom.xml").statusCode());

        Browser alumni = new Browser(server);
        alumni.signIn("alumni", "Alumni#2026");
        assertEquals(404, alumni.get("/program?id=NOPE").statusCode());
        assertEquals(403, alumni.get("/api/crawl/status").statusCode());
        HttpResponse<String> validate = alumni.post("/api/validate", Map.of("field", "gpa", "value", "4.5"));
        assertTrue(validate.body().contains("4.33"), validate.body());
        String unknownUni = alumni.get("/app?q=data&uni=harvard").body();
        assertTrue(unknownUni.contains("Unknown university filter."), "an unknown filter is reported, not dropped");
        assertTrue(unknownUni.contains("Search all universities"));
        assertTrue(alumni.get("/app?uni=harvard").body().contains("Unknown university filter."));
        String advisorTitle = alumni.get("/program?id=" + server.search().corpus().programs().get(0).getId()).body();
        Matcher title = Pattern.compile("<title>([^<]*)</title>").matcher(advisorTitle);
        assertTrue(title.find() && title.group(1).length() <= 60, "tab titles stay short");
        assertEquals(403, alumni.post("/api/validate", Map.of("field", "gpa", "value", "3", "csrf", "forged")).statusCode(),
                "field checks need the page's CSRF token");
        Browser visitor = new Browser(server);
        visitor.get("/");
        HttpResponse<String> signupCheck = visitor.post("/api/validate", Map.of("field", "email", "value", "nope"));
        assertEquals(200, signupCheck.statusCode(), "the sign-up form's anonymous token works");
        assertTrue(signupCheck.body().contains("\"ok\":false"), signupCheck.body());
    }

    @Test
    void programsWhoseDeadlineHasPassedCannotBeAppliedTo() throws Exception {
        Path catalog = copyData().resolve("windsor_programs.csv");
        List<List<String>> rows = new ArrayList<>(finder.crawl.CsvRows.read(catalog));
        List<String> header = rows.get(0);
        List<String> first = new ArrayList<>(rows.get(1));
        first.set(header.indexOf(finder.crawl.Columns.CANADIAN_DEADLINE), "1 January 2020");
        first.set(header.indexOf(finder.crawl.Columns.INTERNATIONAL_DEADLINE), "1 January 2020");
        rows.set(1, first);
        StringBuilder csv = new StringBuilder();
        for (List<String> row : rows) {
            csv.append(String.join(",", row.stream().map(finder.crawl.CsvRows::quote).toList())).append('\n');
        }
        Files.writeString(catalog, csv);
        String closed = first.get(header.indexOf(finder.crawl.Columns.PROGRAM_ID));

        PortalServer server = portal();
        assertTrue(server.search().corpus().profile(closed).closed(LocalDate.now()));
        Browser ana = new Browser(server);
        ana.signIn("alumni", "Alumni#2026");
        HttpResponse<String> page = ana.get("/program?id=" + closed);
        assertTrue(page.body().contains("Applications closed on"));
        assertTrue(page.body().contains("disabled>Applications closed</button>"));
        assertFalse(page.body().contains("action=\"/apply\""), "no form to submit");
        HttpResponse<String> forced = ana.post("/apply", applicationForm(closed));
        assertEquals(422, forced.statusCode(), "the server refuses it too");
        assertTrue(forced.body().contains("Nothing was submitted."));
        assertTrue(server.applications().all().isEmpty());
    }

    @Test
    void storageFailureShowsAReferenceAndNoStackTrace() throws Exception {
        PortalServer server = portal();
        Path applications = dir.resolve("data").resolve("applications.csv");
        Files.deleteIfExists(applications);
        Files.createDirectories(applications.resolve("blocker"));
        Browser ana = new Browser(server);
        ana.signIn("alumni", "Alumni#2026");
        // The failure is deliberate: keep its SEVERE record out of the build output, but check it was logged.
        java.util.logging.Logger log = java.util.logging.Logger.getLogger(PortalServer.class.getName());
        List<java.util.logging.LogRecord> records = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.logging.Handler capture = new java.util.logging.Handler() {
            @Override public void publish(java.util.logging.LogRecord record) { records.add(record); }
            @Override public void flush() {}
            @Override public void close() {}
        };
        boolean parents = log.getUseParentHandlers();
        log.setUseParentHandlers(false);
        log.addHandler(capture);
        HttpResponse<String> failed;
        try {
            failed = ana.post("/apply", applicationForm(server.search().corpus().programs().get(0).getId()));
        } finally {
            log.removeHandler(capture);
            log.setUseParentHandlers(parents);
        }
        assertEquals(500, failed.statusCode());
        assertTrue(failed.body().contains("Reference <code>"));
        assertFalse(failed.body().contains("Exception"));
        assertFalse(failed.body().contains("at finder."));
        assertTrue(server.applications().all().isEmpty(), "nothing was changed");
        Matcher reference = Pattern.compile("Reference <code>([^<]+)</code>").matcher(failed.body());
        assertTrue(reference.find());
        assertTrue(records.stream().anyMatch(r -> r.getLevel() == java.util.logging.Level.SEVERE
                && r.getMessage().contains(reference.group(1)) && r.getThrown() != null),
                "the details and stack trace go to the server log under the same reference");
    }

    @Test
    void idleSessionsExpire() throws Exception {
        PortalServer server = portal(Duration.ofMillis(300), () -> url -> PageFetcher.FetchResult.failed(url, 0, "offline", 1));
        Browser ana = new Browser(server);
        ana.signIn("alumni", "Alumni#2026");
        assertEquals(200, ana.get("/app").statusCode());
        Thread.sleep(700);
        HttpResponse<String> expired = ana.get("/app");
        assertEquals(303, expired.statusCode());
        assertEquals("/?expired=1", ana.location(expired));
        assertTrue(ana.get("/?expired=1").body().contains("Your session ended"));
    }

    @Test
    void advisorRefreshMakesNewPageTextSearchable() throws Exception {
        String marker = "quuxglacier";
        PortalServer server = portal(Duration.ofMinutes(30), () -> url -> PageFetcher.FetchResult.ok(url, url, 200,
                "<html><head><title>Refreshed</title></head><body><h1>Refreshed program</h1><p>Now with " + marker
                        + " fieldwork.</p></body></html>", 1));
        Browser advisor = new Browser(server);
        advisor.signIn("advisor", "Advisor#2026");
        advisor.get("/admin");
        assertEquals(0, server.search().search(SearchService.Request.of(marker)).total());
        HttpResponse<String> start = advisor.post("/admin/crawl", Map.of("uni", "mcgill"));
        assertEquals(303, start.statusCode());
        long deadline = System.currentTimeMillis() + 15_000;
        while (server.crawler().running() && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        assertFalse(server.crawler().running());
        assertEquals(3, server.search().search(SearchService.Request.of(marker)).total(), "the crawl limit is three pages");
        HttpResponse<String> status = advisor.get("/api/crawl/status");
        assertNotNull(status.body());
        assertTrue(status.body().contains("\"running\":false"), status.body());
    }

    @Test
    void rankingChartsAppearInsideRankExplanations() throws Exception {
        PortalServer server = portal();
        Browser alumni = new Browser(server);
        alumni.signIn("alumni", "Alumni#2026");

        HttpResponse<String> response =
                alumni.get("/app?q=computer+science");

        assertEquals(200, response.statusCode());

        String html = response.body();

        assertFalse(html.contains("ranking-dashboard"));
        assertFalse(html.contains("Search Ranking Overview"));

        assertTrue(html.contains("data-ranking-action=\"expand\""));
        assertTrue(html.contains("data-ranking-action=\"collapse\""));

        Matcher panels = Pattern.compile(
                "<details class=\"rankwhy\">(.*?)</details>",
                Pattern.DOTALL).matcher(html);

        int count = 0;

        while (panels.find()) {
            String panel = panels.group(1);

            assertTrue(panel.contains("Why this rank?"));
            assertTrue(panel.contains("ranking-chart-item"));
            assertTrue(panel.contains("ranking-bar-fill"));
            assertTrue(panel.contains("Exact phrase"));

            count++;
        }

        assertTrue(count > 0, "Search results contain ranking charts");
    }

}
