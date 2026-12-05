package dev.haruhikage.spring;

import dev.haruhikage.core.WindowOptions;

import java.util.function.Consumer;

/**
 * The shell surface the orchestration logic uses, isolating it from the
 * {@code haruhikage-core} public API. The real implementation forwards to core; tests use
 * a fake that records calls and lets tests drive the lifecycle events.
 */
interface DesktopShell {

    /** Whether the real native shell is available on this platform. */
    boolean isNativeAvailable();

    /** Creates the application object. On macOS this checks the UI main thread and fails
     * fast before Spring starts. */
    void prepareAppObject();

    /** Opens the placeholder window; the options builder runs through the app's
     * customizer first. */
    void openWindow(Consumer<WindowOptions.Builder> customizer);

    /** Loads an address in the window; safe from any thread. */
    void load(String url);

    /** Closes the window, which ends the application through the core's exit sequence. */
    void closeWindow();

    /** Registers the hook that runs once on the UI main thread before the app exits. */
    void onExit(Runnable hook);

    /** Runs the native event loop on the UI main thread and blocks until the app exits. */
    void runEventLoop();
}
