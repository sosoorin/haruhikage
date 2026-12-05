package dev.haruhikage.core.internal;

import dev.haruhikage.core.internal.platform.NavDecision;

import java.net.URI;
import java.util.Locale;

/**
 * The v0.1 navigation policy, implemented as a pure function over URLs.
 *
 * <p>"Same origin" means protocol, host and port are all equal; an omitted port counts
 * as the scheme's default port. A window that has not loaded an address yet (blank
 * placeholder window) has no origin: every http(s) navigation it sees is treated as
 * cross-origin.</p>
 */
public final class NavigationPolicy {

    private NavigationPolicy() {}

    public static NavDecision decide(String initialUrl, String requestedUrl) {
        URI requested = parseOrNull(requestedUrl);
        if (requested == null) {
            return NavDecision.DENY;
        }
        String scheme = requested.getScheme() == null ? "" : requested.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            return NavDecision.DENY;
        }
        URI initial = parseOrNull(initialUrl);
        return initial != null && sameOrigin(initial, requested)
                ? NavDecision.LOAD
                : NavDecision.OPEN_EXTERNAL;
    }

    public static boolean sameOrigin(URI a, URI b) {
        String schemeA = a.getScheme().toLowerCase(Locale.ROOT);
        String schemeB = b.getScheme().toLowerCase(Locale.ROOT);
        return schemeA.equals(schemeB)
                && a.getHost() != null && a.getHost().equalsIgnoreCase(b.getHost())
                && effectivePort(a) == effectivePort(b);
    }

    public static int effectivePort(URI uri) {
        int port = uri.getPort();
        if (port >= 0) {
            return port;
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private static URI parseOrNull(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        try {
            return URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
