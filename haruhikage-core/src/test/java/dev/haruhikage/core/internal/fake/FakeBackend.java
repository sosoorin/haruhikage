package dev.haruhikage.core.internal.fake;

import dev.haruhikage.core.internal.platform.AppHandler;
import dev.haruhikage.core.internal.platform.Backend;
import dev.haruhikage.core.internal.platform.NavDecision;
import dev.haruhikage.core.internal.platform.NativeWindow;
import dev.haruhikage.core.internal.platform.Navigation;
import dev.haruhikage.core.internal.platform.WindowHandler;
import dev.haruhikage.core.internal.platform.WindowSpec;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A test backend that simulates the event loop without native calls: {@link #run()}
 * announces readiness, drains the core queue until a quit was requested, and records
 * every call it sees. Only used by this module's tests; it is never part of the
 * shipped artifact.
 */
public final class FakeBackend implements Backend {

    private AppHandler handler;
    private volatile boolean quitRequested;
    public final List<String> events = new CopyOnWriteArrayList<>();
    public final List<FakeWindow> windows = new CopyOnWriteArrayList<>();
    public final List<String> openedExternal = new CopyOnWriteArrayList<>();

    @Override
    public String name() {
        return "fake";
    }

    @Override
    public boolean nativeLoop() {
        return true;
    }

    @Override
    public void checkAppCreationThread() {
        // tests run on any thread
    }

    @Override
    public boolean isUIThread() {
        return true;
    }

    @Override
    public void init(AppHandler handler) {
        this.handler = handler;
        events.add("init");
    }

    @Override
    public void signal() {
        events.add("signal");
    }

    @Override
    public void run() {
        events.add("run-start");
        handler.ready();
        while (!quitRequested) {
            handler.dispatch();
            if (!quitRequested) {
                try {
                    Thread.sleep(1);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
        events.add("run-end");
    }

    @Override
    public void quit() {
        events.add("quit");
        quitRequested = true;
    }

    @Override
    public void finish() {
        events.add("finish");
    }

    @Override
    public NativeWindow createWindow(WindowSpec spec, WindowHandler handler) {
        FakeWindow window = new FakeWindow(spec, handler);
        windows.add(window);
        events.add("create-window " + spec.url());
        if (spec.url() != null) {
            window.loads.add(spec.url()); // mirrors the real backend's initial load
        }
        return window;
    }

    @Override
    public void openExternal(String url) {
        openedExternal.add(url);
    }

    public static final class FakeWindow implements NativeWindow {

        public final WindowSpec spec;
        private final WindowHandler handler;
        public final List<String> loads = new CopyOnWriteArrayList<>();
        public volatile boolean closed;

        private FakeWindow(WindowSpec spec, WindowHandler handler) {
            this.spec = spec;
            this.handler = handler;
        }

        @Override
        public void load(String url) {
            loads.add(url);
        }

        /** Feeds a page-initiated main-frame navigation through the core's policy. */
        public NavDecision requestNavigation(String url) {
            return handler.navigationRequested(new Navigation(url, true));
        }

        @Override
        public void close() {
            closed = true;
            handler.closed();
        }
    }
}
