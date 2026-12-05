package dev.haruhikage.core.internal.mac;

import dev.haruhikage.core.internal.platform.AppHandler;
import dev.haruhikage.core.internal.platform.NavDecision;
import dev.haruhikage.core.internal.platform.NativeWindow;
import dev.haruhikage.core.internal.platform.Navigation;
import dev.haruhikage.core.internal.platform.WindowHandler;
import dev.haruhikage.core.internal.platform.WindowSpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

/**
 * One native NSWindow hosting a WKWebView. Lives on the UI main thread: {@link #load}
 * and {@link #close} are only reached through the core's main-thread queue.
 */
final class MacWindow implements NativeWindow {

    private static final Logger LOG = LoggerFactory.getLogger(MacWindow.class);

    private final MacBackend backend;
    private final WindowSpec spec;
    private final AppHandler appHandler;
    private final WindowHandler handler;

    private Arena windowArena;
    private MemorySegment nsWindow;
    private MemorySegment webView;
    private MemorySegment delegate;
    // Set when the core (not the page) starts a main-frame load; such loads bypass the
    // navigation policy, everything the page initiates is decided by it.
    private boolean programmatic;

    private MacWindow(MacBackend backend, WindowSpec spec, AppHandler appHandler, WindowHandler handler) {
        this.backend = backend;
        this.spec = spec;
        this.appHandler = appHandler;
        this.handler = handler;
    }

    static NativeWindow create(MacBackend backend, WindowSpec spec, AppHandler appHandler, WindowHandler handler) {
        MacWindow window = new MacWindow(backend, spec, appHandler, handler);
        window.createNative();
        return window;
    }

    private void createNative() {
        windowArena = Arena.ofConfined();
        Objc.withPool(() -> {
            delegate = Objc.alloc(backend.windowDelegateClass());
            MemorySegment contentRect = Objc.allocRect(windowArena, spec.width(), spec.height());
            nsWindow = (MemorySegment) Objc.invoke(Objc.msgSend(java.lang.foreign.FunctionDescriptor.of(
                            Objc.ADDRESS, Objc.ADDRESS, Objc.ADDRESS, Objc.NSRECT,
                            java.lang.foreign.ValueLayout.JAVA_LONG, java.lang.foreign.ValueLayout.JAVA_LONG,
                            java.lang.foreign.ValueLayout.JAVA_BOOLEAN)),
                    Objc.sendObj(Objc.cls("NSWindow"), "alloc"),
                    Objc.sel("initWithContentRect:styleMask:backing:defer:"),
                    contentRect,
                    Objc.NS_WINDOW_STYLE_TITLED_RESIZABLE_CLOSABLE_MINIATURIZABLE,
                    Objc.NS_BACKING_STORE_BUFFERED, true);
            Objc.sendVoid(nsWindow, "setReleasedWhenClosed:", false);
            Objc.sendVoid(nsWindow, "setTitle:", Objc.nsString(windowArena, spec.title()));
            Objc.sendVoid(nsWindow, "setDelegate:", delegate);

            MemorySegment configuration = Objc.alloc(Objc.cls("WKWebViewConfiguration"));
            MemorySegment defaultStore = Objc.sendObj(Objc.cls("WKWebsiteDataStore"), "defaultDataStore");
            Objc.sendVoid(configuration, "setWebsiteDataStore:", defaultStore);
            webView = (MemorySegment) Objc.invoke(Objc.msgSend(java.lang.foreign.FunctionDescriptor.of(
                            Objc.ADDRESS, Objc.ADDRESS, Objc.ADDRESS, Objc.NSRECT, Objc.ADDRESS)),
                    Objc.sendObj(Objc.cls("WKWebView"), "alloc"),
                    Objc.sel("initWithFrame:configuration:"),
                    Objc.allocRect(windowArena, spec.width(), spec.height()), configuration);
            Objc.release(configuration);
            Objc.sendVoid(webView, "setNavigationDelegate:", delegate);
            Objc.sendVoid(webView, "setUIDelegate:", delegate);
            Objc.sendVoid(nsWindow, "setContentView:", webView);
            Objc.sendVoid(nsWindow, "makeKeyAndOrderFront:", MemorySegment.NULL);

            backend.registerWindow(delegate.address(), this);
            programmatic = true;
            if (spec.url() != null && !loadInternal(spec.url())) {
                LOG.warn("haruhikage: window could not load its initial URL: {}", spec.url());
            }
        });
    }

    @Override
    public void load(String url) {
        programmatic = true;
        if (!loadInternal(url)) {
            LOG.warn("haruhikage: window could not load {}", url);
        }
    }

    private boolean loadInternal(String url) {
        try (Arena temp = Arena.ofConfined()) {
            MemorySegment nsUrl = Objc.sendObj(Objc.cls("NSURL"), "URLWithString:", Objc.nsString(temp, url));
            if (nsUrl.address() == 0) {
                return false;
            }
            MemorySegment request = Objc.sendObj(Objc.cls("NSURLRequest"), "requestWithURL:", nsUrl);
            if (request.address() == 0) {
                return false;
            }
            Objc.sendVoid(webView, "loadRequest:", request);
            return true;
        }
    }

    @Override
    public void close() {
        Objc.sendVoid(nsWindow, "performClose:", MemorySegment.NULL);
    }

    /** Runs on the UI main thread, from the windowWillClose upcall. */
    void onWillClose() {
        backend.unregisterWindow(delegate.address());
        Objc.sendVoid(nsWindow, "setDelegate:", MemorySegment.NULL);
        Objc.sendVoid(webView, "setNavigationDelegate:", MemorySegment.NULL);
        Objc.sendVoid(webView, "setUIDelegate:", MemorySegment.NULL);
        handler.closed();
        // Freeing the window's arena must not happen while this upcall's stub is on the
        // stack; defer the release to the next main-thread drain.
        appHandler.post(this::releaseNative);
    }

    private void releaseNative() {
        Objc.release(webView);
        Objc.release(nsWindow);
        Objc.release(delegate);
        webView = null;
        nsWindow = null;
        delegate = null;
        windowArena.close();
        windowArena = null;
    }

    /** Runs on the UI main thread, from the decidePolicyForNavigationAction upcall. */
    void decidePolicy(MemorySegment action, MemorySegment decisionHandler) {
        boolean mainFrame = isMainFrame(action);
        String url = requestUrl(action);
        if (mainFrame && programmatic) {
            programmatic = false;
            Objc.callBlock(decisionHandler, 1L);
            return;
        }
        NavDecision decision = handler.navigationRequested(new Navigation(url, mainFrame));
        switch (decision) {
            case LOAD -> Objc.callBlock(decisionHandler, 1L);
            case OPEN_EXTERNAL -> {
                Objc.callBlock(decisionHandler, 0L);
                if (mainFrame) {
                    handler.newWindowRequested(url);
                } else {
                    LOG.info("haruhikage: a sub-frame navigation to a different origin is blocked: {}", url);
                }
            }
            case DENY -> Objc.callBlock(decisionHandler, 0L);
        }
    }

    /** Runs on the UI main thread, from the createWebViewWithConfiguration upcall. */
    void newWindowRequested(MemorySegment action) {
        String url = requestUrl(action);
        handler.newWindowRequested(url);
    }

    private static boolean isMainFrame(MemorySegment action) {
        MemorySegment frame = Objc.sendObj(action, "targetFrame");
        return frame.address() != 0 && Objc.sendBool(frame, "isMainFrame");
    }

    private static String requestUrl(MemorySegment action) {
        try {
            MemorySegment request = Objc.sendObj(action, "request");
            if (request.address() == 0) {
                return "";
            }
            MemorySegment url = Objc.sendObj(request, "URL");
            if (url.address() == 0) {
                return "";
            }
            return Objc.javaString(Objc.sendObj(url, "absoluteString"));
        } catch (Throwable t) {
            LOG.warn("haruhikage: reading the navigation URL failed", t);
            return "";
        }
    }
}
