package dev.haruhikage.core;

/**
 * Entry point of the standalone desktop shell.
 *
 * <pre>{@code
 * Haru.app()
 *     .whenReady(() -> Haru.newWindow(WindowOptions.builder()
 *         .title("Hello App")
 *         .size(1024, 720)
 *         .url("http://127.0.0.1:8080/")
 *         .build()))
 *     .run();
 * }</pre>
 *
 * <p>On macOS the process must be started with {@code -XstartOnFirstThread} and {@code
 * --enable-native-access=ALL-UNNAMED}. On platforms without a native shell (or with the
 * system property {@code haruhikage.headless=true}) {@link #isNativeAvailable()} returns
 * {@code false} and {@link #newWindow(WindowOptions)} throws.</p>
 */
public final class Haru {

    private Haru() {}

    /** Returns the application object. On macOS this checks that the caller runs on the
     * UI main thread and throws {@link IllegalStateException} (naming {@code
     * -XstartOnFirstThread}) before any native initialization otherwise. */
    public static HaruApp app() {
        return CoreRuntime.global().app();
    }

    /** Opens a native window showing the options' URL. Safe from any thread: creation is
     * delivered to the UI main thread. */
    public static Window newWindow(WindowOptions options) {
        return CoreRuntime.global().newWindow(options);
    }

    /** Whether the real native shell is available on this platform: macOS without
     * {@code haruhikage.headless=true}. */
    public static boolean isNativeAvailable() {
        return CoreRuntime.global().isNativeAvailable();
    }
}
