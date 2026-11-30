package finder.sources;

import finder.sources.alberta.AlbertaSource;
import finder.sources.mcgill.McGillSource;
import finder.sources.toronto.TorontoSource;
import finder.sources.ubc.UbcSource;
import finder.sources.windsor.WindsorSource;

import java.util.List;
import java.util.Locale;

/** The five university adapters, in display order. Adding a sixth school is one class and one line here. */
public final class SourceRegistry {
    private static final List<UniversitySource> ALL = List.of(
            new UbcSource(),
            new TorontoSource(),
            new AlbertaSource(),
            new WindsorSource(),
            new McGillSource());

    private SourceRegistry() {}

    public static List<UniversitySource> all() {
        return ALL;
    }

    /** Looks a source up by id, case-insensitively. Returns null for an unknown id. */
    public static UniversitySource byId(String id) {
        if (id == null) {
            return null;
        }
        String key = id.trim().toLowerCase(Locale.ROOT);
        for (UniversitySource source : ALL) {
            if (source.id().equals(key)) {
                return source;
            }
        }
        return null;
    }
}
