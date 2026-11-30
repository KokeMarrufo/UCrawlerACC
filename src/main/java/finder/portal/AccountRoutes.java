package finder.portal;

import finder.AppConfig;
import finder.universities.Corpus;

import java.io.IOException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import static finder.portal.Routes.postForm;

/** Sign in, create an alumni account, sign out. */
final class AccountRoutes {
    private final AuthStore auth;
    private final SessionManager sessions;
    private final LoginThrottle userThrottle;
    private final LoginThrottle addressThrottle;
    private final SearchService search;

    AccountRoutes(AuthStore auth, SessionManager sessions, LoginThrottle userThrottle, LoginThrottle addressThrottle, SearchService search) {
        this.auth = auth;
        this.sessions = sessions;
        this.userThrottle = userThrottle;
        this.addressThrottle = addressThrottle;
        this.search = search;
    }

    void landing(Ctx c) throws IOException {
        if (c.user() != null) {
            Web.redirect(c.ex, c.user().isAdmin() ? "/admin" : "/app");
            return;
        }
        String notice = c.query().containsKey("expired") ? "Your session ended after " + sessions.idleMinutes()
                + " minutes without activity. Please sign in again."
                : c.query().containsKey("bye") ? "You are signed out." : "";
        String tab = "signup".equals(c.param("tab")) ? "signup" : "signin";
        renderLanding(c, 200, tab, "", "", Map.of(), Map.of(), notice);
    }

    void renderLanding(Ctx c, int status, String tab, String loginError, String username,
                               Map<String, String> signup, Map<String, String> errors, String notice) throws IOException {
        Corpus corpus = search.corpus();
        LandingPage.Model model = new LandingPage.Model(c.csrf(), tab, loginError, username, signup, errors, notice,
                corpus.stats(), corpus.programs().size(), corpus.savedPageCount(), corpus.index().termCount());
        Web.html(c.ex, status, LandingPage.render(c.page("Welcome", ""), model));
    }

    void login(Ctx c) throws IOException {
        Map<String, String> form = postForm(c);
        String username = form.getOrDefault("username", "").trim();
        String password = form.getOrDefault("password", "");
        String userKey = "u:" + username.toLowerCase(Locale.ROOT);
        String ipKey = "ip:" + c.ex.getRemoteAddress().getAddress().getHostAddress();
        long wait = Math.max(userThrottle.retryAfterSeconds(userKey), addressThrottle.retryAfterSeconds(ipKey));
        if (wait > 0) {
            renderLanding(c, 429, "signin", "Too many failed attempts. Try again in " + wait + " seconds.", username,
                    Map.of(), Map.of(), "");
            return;
        }
        AuthStore.User user = auth.login(username, password);
        if (user == null) {
            userThrottle.failed(userKey);
            addressThrottle.failed(ipKey);
            renderLanding(c, 401, "signin", "That username and password do not match an account.", username,
                    Map.of(), Map.of(), "");
            return;
        }
        userThrottle.succeeded(userKey);
        signIn(c, user, user.isAdmin() ? "/admin" : "/app");
    }

    void signup(Ctx c) throws IOException {
        Map<String, String> form = postForm(c);
        AuthStore.Registration registration = auth.register(form, AppConfig.today());
        if (!registration.ok()) {
            Map<String, String> keep = new HashMap<>(form);
            keep.remove("password");
            keep.remove("confirm");
            keep.remove("csrf");
            renderLanding(c, 422, "signup", "", "", keep, registration.errors(), "");
            return;
        }
        signIn(c, registration.user(), "/app?flash=welcome");
    }

    void signIn(Ctx c, AuthStore.User user, String target) throws IOException {
        if (c.session != null) {
            sessions.invalidate(c.session.id());
        }
        SessionManager.Session session = sessions.create(user);
        Web.addCookie(c.ex, Web.setCookie(Web.SESSION_COOKIE, session.id(), -1));
        Web.addCookie(c.ex, Web.clearCookie(Web.CSRF_COOKIE));
        Web.redirect(c.ex, target);
    }

    void logout(Ctx c) throws IOException {
        if (c.session == null) {
            Web.addCookie(c.ex, Web.clearCookie(Web.SESSION_COOKIE));
            Web.redirect(c.ex, "/");
            return;
        }
        postForm(c);
        sessions.invalidate(c.session.id());
        Web.addCookie(c.ex, Web.clearCookie(Web.SESSION_COOKIE));
        Web.redirect(c.ex, "/?bye=1");
    }
}
