package finder.portal;

import com.sun.net.httpserver.HttpExchange;

import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/** Per-request state: the exchange, its session, query parameters and the CSRF token for forms. */
final class Ctx {

    final HttpExchange ex;
    final String method;
    final String path;
    final SessionManager.Session session;
    final boolean hadSessionCookie;
    private final SessionManager sessions;
    private final Supplier<String> footer;
    String anonymousCsrf;
    Map<String, String> query;

    Ctx(HttpExchange ex, SessionManager sessions, Supplier<String> footer) {
        this.sessions = sessions;
        this.footer = footer;
        this.ex = ex;
        this.method = ex.getRequestMethod().toUpperCase(Locale.ROOT);
        this.path = ex.getRequestURI().getPath();
        String sessionId = Web.cookie(ex, Web.SESSION_COOKIE);
        this.hadSessionCookie = !sessionId.isEmpty();
        this.session = sessions.get(sessionId);
    }

    AuthStore.User user() {
        return session == null ? null : session.user();
    }

    Map<String, String> query() {
        if (query == null) {
            query = Web.query(ex);
        }
        return query;
    }

    String param(String name) {
        return query().getOrDefault(name, "").trim();
    }

    String csrf() {
        if (session != null) {
            return session.csrf();
        }
        if (anonymousCsrf == null) {
            anonymousCsrf = Web.cookie(ex, Web.CSRF_COOKIE);
            if (!anonymousCsrf.matches("[A-Za-z0-9_-]{43}")) {
                anonymousCsrf = sessions.token();
                Web.addCookie(ex, Web.setCookie(Web.CSRF_COOKIE, anonymousCsrf, 2 * 60 * 60));
            }
        }
        return anonymousCsrf;
    }

    Views.Page page(String title, String nav) {
        return page(title, nav, null, null);
    }

    Views.Page page(String title, String nav, String flash, String flashKind) {
        return new Views.Page(title, user(), csrf(), nav, flash, flashKind, footer.get());
    }
}
