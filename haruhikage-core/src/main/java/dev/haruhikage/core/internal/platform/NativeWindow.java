package dev.haruhikage.core.internal.platform;

/** A native window hosted by a backend. Main thread only. */
public interface NativeWindow {

    /** Loads an absolute http(s) URL in this window's web view. */
    void load(String url);

    /** Closes the window, as if the user clicked its close button. */
    void close();
}
