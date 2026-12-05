package dev.haruhikage.core.internal.fallback;

import dev.haruhikage.core.internal.platform.AppHandler;
import dev.haruhikage.core.internal.platform.Backend;
import dev.haruhikage.core.internal.platform.NativeWindow;
import dev.haruhikage.core.internal.platform.WindowHandler;
import dev.haruhikage.core.internal.platform.WindowSpec;

/**
 * The platform fallback: no windows, no native calls. {@code whenReady} actions run
 * immediately, {@code run()} returns immediately, and window creation is refused.
 */
public final class FallbackBackend implements Backend {

    @Override
    public String name() {
        return "fallback";
    }

    @Override
    public boolean nativeLoop() {
        return false;
    }

    @Override
    public void checkAppCreationThread() {
        // no native requirements on this platform
    }

    @Override
    public boolean isUIThread() {
        return true;
    }

    @Override
    public void init(AppHandler handler) {
        // nothing to initialize
    }

    @Override
    public void run() {
        // no event loop
    }

    @Override
    public void quit() {
        // no event loop
    }

    @Override
    public void finish() {
        // nothing to release
    }

    @Override
    public NativeWindow createWindow(WindowSpec spec, WindowHandler handler) {
        throw new UnsupportedOperationException(
                "Haru.newWindow is not supported on this platform in v0.1 (the native shell only ships for macOS)");
    }

    @Override
    public void signal() {
        // no event loop to wake
    }

    @Override
    public void openExternal(String url) {
        // windows never exist on this platform, so no navigation can reach here
    }
}
