package dev.haruhikage.core.internal;

import dev.haruhikage.core.internal.fallback.FallbackBackend;
import dev.haruhikage.core.internal.mac.MacBackend;
import dev.haruhikage.core.internal.platform.Backend;

import java.util.Locale;

/**
 * Platform selection. Happens once, at the first use of the public API.
 * {@code haruhikage.headless=true} forces the fallback on every platform.
 */
public final class Backends {

    private Backends() {}

    static boolean isMacPlatform(String osName) {
        return osName != null && osName.toLowerCase(Locale.ROOT).contains("mac");
    }

    static boolean headlessProperty() {
        return Boolean.parseBoolean(System.getProperty("haruhikage.headless", "false"));
    }

    public static Backend selectFor(String osName, boolean headless) {
        return isMacPlatform(osName) && !headless ? new MacBackend() : new FallbackBackend();
    }

    public static Backend select() {
        return selectFor(System.getProperty("os.name"), headlessProperty());
    }
}
