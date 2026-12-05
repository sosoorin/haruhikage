package dev.haruhikage.core.internal.platform;

/**
 * Implemented by every platform backend. All methods except {@link #signal()},
 * {@link #isUIThread()} and {@link #checkAppCreationThread()} run on the UI main thread.
 */
public interface Backend {

    String name();

    /** Whether this backend runs a real native event loop and can open windows. */
    boolean nativeLoop();

    /**
     * Verifies that the calling thread is the UI main thread before any native
     * initialization happens. Throws {@link IllegalStateException} when the process was
     * not started with {@code -XstartOnFirstThread} on platforms that need it.
     */
    void checkAppCreationThread();

    boolean isUIThread();

    /**
     * Asks the backend to invoke {@link AppHandler#dispatch()} on the UI main thread as
     * soon as possible. Safe to call from any thread.
     */
    void signal();

    /** Prepares the native application. Called once, on the UI main thread, before {@link #run()}. */
    void init(AppHandler handler);

    /** Runs the native event loop until {@link #quit()} is called. */
    void run();

    /** Stops the event loop; makes {@link #run()} return. */
    void quit();

    /** Releases native resources after the event loop has returned. */
    void finish();

    /** Creates a native window. Main thread only, after the app is ready. */
    NativeWindow createWindow(WindowSpec spec, WindowHandler handler);

    /** Opens a URL with the platform's default browser. */
    void openExternal(String url);
}
