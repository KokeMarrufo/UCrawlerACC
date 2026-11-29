package finder.crawl;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One host's robots.txt (RFC 9309), reduced to the rules that apply to this crawler.
 *
 * <ul>
 *   <li>Lines are read with one regular expression, {@code field: value # comment}; anything else is
 *       ignored, so a malformed file never stops a crawl.</li>
 *   <li>A group is one or more {@code User-agent} lines followed by its rules. The groups naming our
 *       product token are used; if none does, the {@code *} groups.</li>
 *   <li>{@code Allow}/{@code Disallow} paths become regular expressions ({@code *} is any run of
 *       characters, a final {@code $} anchors the end). The longest matching path wins; on a tie,
 *       Allow wins. No matching rule means allowed.</li>
 *   <li>{@code Crawl-delay} is honoured, capped at {@value #MAX_CRAWL_DELAY_SECONDS} s.</li>
 * </ul>
 */
public final class RobotsTxt {
    public static final String PRODUCT_TOKEN = "COMP8547-GradFinder";
    static final int MAX_CRAWL_DELAY_SECONDS = 10;
    private static final Pattern LINE = Pattern.compile("^\\s*([A-Za-z-]+)\\s*:\\s*([^#]*?)\\s*(?:#.*)?$");

    private final List<Rule> rules;
    private final long crawlDelayMillis;
    private final String blockedReason;

    private RobotsTxt(List<Rule> rules, long crawlDelayMillis, String blockedReason) {
        this.rules = List.copyOf(rules);
        this.crawlDelayMillis = crawlDelayMillis;
        this.blockedReason = blockedReason;
    }

    public static RobotsTxt allowAll() {
        return new RobotsTxt(List.of(), 0, null);
    }

    /** Used when robots.txt could not be read (5xx, network error): RFC 9309 says assume full disallow. */
    public static RobotsTxt disallowAll(String reason) {
        return new RobotsTxt(List.of(), 0, reason == null ? "robots.txt unreachable" : reason);
    }

    public static RobotsTxt parse(String body) {
        return parse(body, PRODUCT_TOKEN);
    }

    public static RobotsTxt parse(String body, String productToken) {
        String token = productToken == null ? "" : productToken.toLowerCase(Locale.ROOT);
        List<Group> groups = new ArrayList<>();
        Group current = null;
        for (String raw : (body == null ? "" : body).split("\r\n|\r|\n")) {
            Matcher line = LINE.matcher(raw);
            if (!line.matches()) {
                continue;
            }
            String field = line.group(1).toLowerCase(Locale.ROOT);
            String value = line.group(2);
            switch (field) {
                case "user-agent" -> {
                    if (current == null || current.hasRules) {
                        current = new Group();
                        groups.add(current);
                    }
                    current.agents.add(value.toLowerCase(Locale.ROOT));
                }
                case "allow", "disallow" -> {
                    if (current != null) {
                        current.hasRules = true;
                        if (!value.isEmpty()) {
                            current.rules.add(new Rule(field.equals("allow"), value, toRegex(value)));
                        }
                    }
                }
                case "crawl-delay" -> {
                    if (current != null) {
                        current.crawlDelaySeconds = Math.max(current.crawlDelaySeconds, seconds(value));
                    }
                }
                default -> { }
            }
        }
        List<Rule> rules = new ArrayList<>();
        double delay = 0;
        boolean named = groups.stream().anyMatch(g -> g.names(token));
        for (Group group : groups) {
            if (named ? group.names(token) : group.agents.contains("*")) {
                rules.addAll(group.rules);
                delay = Math.max(delay, group.crawlDelaySeconds);
            }
        }
        long millis = (long) (Math.min(delay, MAX_CRAWL_DELAY_SECONDS) * 1000);
        return new RobotsTxt(rules, millis, null);
    }

    /** True when this crawler may fetch the URL (its path and query are checked). */
    public boolean allows(String url) {
        if (blockedReason != null) {
            return false;
        }
        String path = pathOf(url);
        if (path == null || path.equals("/robots.txt")) {
            return path != null;
        }
        Rule best = null;
        for (Rule rule : rules) {
            if (rule.pattern().matcher(path).lookingAt()) {
                if (best == null || rule.path().length() > best.path().length()
                        || (rule.path().length() == best.path().length() && rule.allow())) {
                    best = rule;
                }
            }
        }
        return best == null || best.allow();
    }

    public long crawlDelayMillis() {
        return crawlDelayMillis;
    }

    public int ruleCount() {
        return rules.size();
    }

    /** Why everything is blocked, or null when the rules decide per path. */
    public String blockedReason() {
        return blockedReason;
    }

    static Pattern toRegex(String path) {
        boolean anchored = path.endsWith("$");
        String body = anchored ? path.substring(0, path.length() - 1) : path;
        StringBuilder regex = new StringBuilder();
        int start = 0;
        for (int star = body.indexOf('*'); star >= 0; star = body.indexOf('*', start)) {
            regex.append(Pattern.quote(body.substring(start, star))).append(".*");
            start = star + 1;
        }
        regex.append(Pattern.quote(body.substring(start)));
        if (anchored) {
            regex.append('$');
        }
        return Pattern.compile(regex.toString());
    }

    private static String pathOf(String url) {
        try {
            URI uri = URI.create(url.trim());
            String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
            return uri.getRawQuery() == null ? path : path + "?" + uri.getRawQuery();
        } catch (IllegalArgumentException | NullPointerException ex) {
            return null;
        }
    }

    private static double seconds(String value) {
        try {
            double seconds = Double.parseDouble(value);
            return Double.isFinite(seconds) && seconds > 0 ? seconds : 0;
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private record Rule(boolean allow, String path, Pattern pattern) {}

    private static final class Group {
        final List<String> agents = new ArrayList<>();
        final List<Rule> rules = new ArrayList<>();
        boolean hasRules;
        double crawlDelaySeconds;

        boolean names(String token) {
            for (String agent : agents) {
                String name = agent.contains("/") ? agent.substring(0, agent.indexOf('/')) : agent;
                if (!name.equals("*") && !name.isEmpty() && name.equals(token)) {
                    return true;
                }
            }
            return false;
        }
    }
}
