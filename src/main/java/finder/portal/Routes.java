package finder.portal;

import java.io.IOException;
import java.util.Map;

/** Checks every route shares: HTTP method, signed-in user and role, CSRF token on forms. */
final class Routes {
    private Routes() {}

    static void requireMethod(Ctx c, String method) {
        boolean ok = c.method.equals(method) || ("GET".equals(method) && "HEAD".equals(c.method));
        if (!ok) {
            c.ex.getResponseHeaders().set("Allow", method);
            throw new Web.BadRequest(405, "This address does not accept " + c.method + " requests.");
        }
    }

    /** Signed-in user, or a redirect to the sign-in page (pages) / 401 (APIs). Returns null after redirecting. */
    static AuthStore.User requireUser(Ctx c) throws IOException {
        if (c.user() != null) {
            return c.user();
        }
        if (c.path.startsWith("/api/")) {
            Web.json(c.ex, 401, "{\"error\":\"Sign in first.\"}");
        } else {
            if (c.hadSessionCookie) {
                Web.addCookie(c.ex, Web.clearCookie(Web.SESSION_COOKIE));
            }
            Web.redirect(c.ex, c.hadSessionCookie ? "/?expired=1" : "/");
        }
        return null;
    }

    static AuthStore.User requireRole(Ctx c, boolean admin) throws IOException {
        AuthStore.User user = requireUser(c);
        if (user != null && user.isAdmin() != admin) {
            throw new Web.BadRequest(403, admin ? "Only graduate advisors can open the advisor desk."
                    : "Advisors review applications; they do not submit them.");
        }
        return user;
    }

    static Map<String, String> postForm(Ctx c) throws IOException {
        Map<String, String> form = Web.readForm(c.ex);
        String expected = c.session != null ? c.session.csrf() : Web.cookie(c.ex, Web.CSRF_COOKIE);
        if (!SessionManager.sameToken(expected, form.get("csrf"))) {
            throw new Web.BadRequest(403, "This form expired or did not come from the portal. Go back, reload the page and try again.");
        }
        return form;
    }

    static int parseInt(String value, int fallback) {
        try {
            int parsed = Integer.parseInt(value);
            return parsed > 0 && parsed < 10_000 ? parsed : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
