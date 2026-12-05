package dev.haruhikage.core;

import dev.haruhikage.core.internal.Backends;
import dev.haruhikage.core.internal.NavigationPolicy;
import dev.haruhikage.core.internal.platform.AppHandler;
import dev.haruhikage.core.internal.platform.Backend;
import dev.haruhikage.core.internal.platform.NavDecision;
import dev.haruhikage.core.internal.platform.NativeWindow;
import dev.haruhikage.core.internal.platform.Navigation;
import dev.haruhikage.core.internal.platform.WindowHandler;
import dev.haruhikage.core.internal.platform.WindowSpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * The public layer on top of a {@link Backend}: platform selection, the FIFO queue of
 * tasks waiting for the UI main thread, application readiness, window accounting, and
 * the exit sequence (quit hooks run exactly once, whether the last window closed or a
 * terminate request arrived). Package-private on purpose; the public surface of the
 * package is only {@link Haru}, {@link HaruApp}, {@link WindowOptions} and {@link Window}.
 */
final class CoreRuntime {

    private static final Logger LOG = LoggerFactory.getLogger(CoreRuntime.class);

    private static final CoreRuntime GLOBAL = new CoreRuntime(Backends.select());

    private final Backend backend;
    private final Object lock = new Object();
    private final ConcurrentLinkedQueue<Runnable> queue = new ConcurrentLinkedQueue<>();
    private final Set<CoreWindow> windows = new CopyOnWriteArraySet<>();

    private HaruApp app;
    private volatile boolean started;
    private volatile boolean ready;
    private volatile boolean exiting;
    private volatile boolean finished;

    private List<Runnable> whenReadyActions = new ArrayList<>();
    private List<Runnable> exitHooks = new ArrayList<>();
    private List<Runnable> pendingWindowTasks = new ArrayList<>();

    CoreRuntime(Backend backend) {
        this.backend = Objects.requireNonNull(backend);
    }

    static CoreRuntime global() {
        return GLOBAL;
    }

    /** Creates an isolated runtime for this module's tests; never used by the public API. */
    static CoreRuntime createForTesting(Backend backend) {
        return new CoreRuntime(backend);
    }

    Backend backend() {
        return backend;
    }

    HaruApp app() {
        HaruApp a = app;
        if (a == null) {
            synchronized (lock) {
                if (app == null) {
                    backend.checkAppCreationThread();
                    app = new HaruApp(this);
                }
                a = app;
            }
        }
        return a;
    }

    boolean isNativeAvailable() {
        return backend.nativeLoop();
    }

    Window newWindow(WindowOptions options) {
        Objects.requireNonNull(options, "options");
        if (!backend.nativeLoop()) {
            throw new UnsupportedOperationException(
                    "Haru.newWindow is not supported on this platform in v0.1 (the native shell only ships for macOS)");
        }
        WindowSpec spec = new WindowSpec(options.title(), options.width(), options.height(), options.url());
        CoreWindow coreWindow = new CoreWindow(this, spec);
        Window window = new Window(coreWindow);
        Runnable create = () -> createWindowOnMainThread(coreWindow);
        synchronized (lock) {
            if (!ready) {
                pendingWindowTasks.add(create);
            } else {
                post(create);
            }
        }
        return window;
    }

    /** Schedules a task on the UI main thread. Safe from any thread. */
    void post(Runnable task) {
        Objects.requireNonNull(task);
        queue.add(task);
        backend.signal();
    }

    void whenReady(Runnable action) {
        Objects.requireNonNull(action, "action");
        if (!backend.nativeLoop()) {
            action.run();
            return;
        }
        synchronized (lock) {
            if (ready) {
                post(action);
            } else {
                whenReadyActions.add(action);
            }
        }
    }

    void onExit(Runnable hook) {
        Objects.requireNonNull(hook, "hook");
        synchronized (lock) {
            exitHooks.add(hook);
        }
    }

    void run() {
        synchronized (lock) {
            if (started || finished) {
                throw new IllegalStateException("HaruApp.run() can only be called once per application");
            }
            started = true;
        }
        if (backend.nativeLoop() && !backend.isUIThread()) {
            throw new IllegalStateException(
                    "The Haruhikage native shell must run on the UI main thread; start the JVM with -XstartOnFirstThread");
        }
        backend.init(appHandler());
        try {
            backend.run();
        } finally {
            backend.finish();
            finished = true;
        }
    }

    private AppHandler appHandler() {
        return new AppHandler() {
            @Override
            public void ready() {
                onReady();
            }

            @Override
            public void post(Runnable task) {
                CoreRuntime.this.post(task);
            }

            @Override
            public void dispatch() {
                drainQueue();
            }

            @Override
            public void quitRequested() {
                prepareExit("terminate request");
            }
        };
    }

    private void onReady() {
        List<Runnable> actions;
        List<Runnable> pending;
        synchronized (lock) {
            ready = true;
            actions = whenReadyActions;
            pending = pendingWindowTasks;
            whenReadyActions = new ArrayList<>();
            pendingWindowTasks = new ArrayList<>();
        }
        for (Runnable action : actions) {
            runGuarded(action, "whenReady action");
        }
        for (Runnable task : pending) {
            runGuarded(task, "pending window task");
        }
    }

    private void drainQueue() {
        Runnable task;
        while ((task = queue.poll()) != null) {
            runGuarded(task, "main thread task");
        }
    }

    private void runGuarded(Runnable task, String what) {
        try {
            task.run();
        } catch (Throwable t) {
            LOG.error("haruhikage: {} failed", what, t);
        }
    }

    private void createWindowOnMainThread(CoreWindow coreWindow) {
        if (finished) {
            throw new IllegalStateException("the application has exited; newWindow is no longer available");
        }
        NativeWindow nativeWindow = backend.createWindow(coreWindow.spec(), windowHandler(coreWindow));
        coreWindow.bind(nativeWindow);
        windows.add(coreWindow);
        LOG.info("haruhikage: window created: {}", coreWindow.spec().title());
    }

    private WindowHandler windowHandler(CoreWindow coreWindow) {
        return new WindowHandler() {
            @Override
            public void closed() {
                onWindowClosed(coreWindow);
            }

            @Override
            public NavDecision navigationRequested(Navigation navigation) {
                NavDecision decision = NavigationPolicy.decide(coreWindow.currentUrl(), navigation.url());
                if (decision == NavDecision.DENY) {
                    LOG.info("haruhikage: navigation to a non-http(s) address is not handled in v0.1: {}", navigation.url());
                }
                return decision;
            }

            @Override
            public void newWindowRequested(String url) {
                openExternal(url);
            }
        };
    }

    /** Runs on the UI main thread when a window's native window closed. */
    void onWindowClosed(CoreWindow coreWindow) {
        windows.remove(coreWindow);
        if (windows.isEmpty() && backend.nativeLoop() && !exiting) {
            prepareExit("last window closed");
        }
    }

    /** Runs the exit sequence exactly once: quit hooks on the UI main thread, then stop the loop. */
    void prepareExit(String reason) {
        synchronized (lock) {
            if (exiting) {
                return;
            }
            exiting = true;
        }
        LOG.debug("haruhikage: exiting ({})", reason);
        List<Runnable> hooks;
        synchronized (lock) {
            hooks = exitHooks;
            exitHooks = new ArrayList<>();
        }
        for (Runnable hook : hooks) {
            runGuarded(hook, "exit hook");
        }
        backend.quit();
    }

    /** Opens a URL with the system default browser; only http(s) URLs are handled in v0.1. */
    void openExternal(String url) {
        if (url == null) {
            return;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            LOG.info("haruhikage: ignoring a request to open a non-http(s) address: {}", url);
            return;
        }
        backend.openExternal(url);
    }
}
