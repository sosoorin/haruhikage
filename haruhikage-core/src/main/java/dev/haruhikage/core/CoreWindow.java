package dev.haruhikage.core;

import dev.haruhikage.core.internal.CoreUrlValidation;
import dev.haruhikage.core.internal.platform.NativeWindow;
import dev.haruhikage.core.internal.platform.WindowSpec;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * The core-side state of one window. {@link #load(String)} and {@link #close()} are safe
 * from any thread: they are delivered asynchronously to the UI main thread, and when the
 * native window does not exist yet they are replayed in order once it is created.
 */
final class CoreWindow {

    private final CoreRuntime runtime;
    private final WindowSpec spec;
    private final Object lock = new Object();
    private final Deque<Runnable> deferredOps = new ArrayDeque<>();

    private volatile NativeWindow nativeWindow;
    // The origin the navigation policy compares page-initiated navigations against: the
    // initial URL while set, then the URL of the latest app-initiated load. Null while a
    // blank placeholder window has not loaded anything.
    private volatile String currentUrl;

    CoreWindow(CoreRuntime runtime, WindowSpec spec) {
        this.runtime = runtime;
        this.spec = spec;
        this.currentUrl = spec.url();
    }

    WindowSpec spec() {
        return spec;
    }

    String currentUrl() {
        return currentUrl;
    }

    /** Main thread only, from the window creation task. */
    void bind(NativeWindow nativeWindow) {
        Deque<Runnable> replay;
        synchronized (lock) {
            this.nativeWindow = nativeWindow;
            replay = new ArrayDeque<>(deferredOps);
            deferredOps.clear();
        }
        for (Runnable op : replay) {
            runtime.post(op);
        }
    }

    void load(String url) {
        CoreUrlValidation.requireAbsoluteHttpUrl(url);
        currentUrl = url;
        dispatch(() -> nativeWindow().load(url));
    }

    void close() {
        dispatch(() -> nativeWindow().close());
    }

    private NativeWindow nativeWindow() {
        NativeWindow nw = nativeWindow;
        if (nw == null) {
            throw new IllegalStateException("the window native is not bound yet");
        }
        return nw;
    }

    private void dispatch(Runnable op) {
        synchronized (lock) {
            if (nativeWindow == null) {
                deferredOps.add(op);
            } else {
                runtime.post(op);
            }
        }
    }
}
