package dev.haruhikage.core;

/**
 * A native window hosting the system web view. {@link #load(String)} and {@link #close()}
 * are safe to call from any thread; the work happens on the UI main thread.
 */
public final class Window {

    private final CoreWindow coreWindow;

    Window(CoreWindow coreWindow) {
        this.coreWindow = coreWindow;
    }

    /** Loads an absolute http(s) URL in this window. Relative or non-http(s) URLs throw
     * {@link IllegalArgumentException}. */
    public void load(String url) {
        coreWindow.load(url);
    }

    /** Closes the window, as if the user clicked its close button. */
    public void close() {
        coreWindow.close();
    }
}
