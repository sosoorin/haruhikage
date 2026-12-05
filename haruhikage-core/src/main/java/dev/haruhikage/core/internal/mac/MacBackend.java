package dev.haruhikage.core.internal.mac;

import dev.haruhikage.core.internal.platform.AppHandler;
import dev.haruhikage.core.internal.platform.Backend;
import dev.haruhikage.core.internal.platform.NativeWindow;
import dev.haruhikage.core.internal.platform.WindowHandler;
import dev.haruhikage.core.internal.platform.WindowSpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * The macOS backend: AppKit and WKWebView are driven through the Objective-C runtime
 * with Java FFM. All native handles stay inside this package. One process holds exactly
 * one backend; {@link #theBackend} is the singleton the upcall stubs dispatch through.
 */
public final class MacBackend implements Backend {

    private static final Logger LOG = LoggerFactory.getLogger(MacBackend.class);

    private static volatile MacBackend theBackend;

    // A lookup created in this class can see its own private upcall methods.
    private static final java.lang.invoke.MethodHandles.Lookup LOOKUP =
            java.lang.invoke.MethodHandles.lookup();

    private AppHandler handler;
    private Arena appArena;
    private volatile boolean appArenaClosed;
    private MemorySegment nsApp;
    private MemorySegment appDelegate;
    private MemorySegment runLoop;
    private MemorySegment runLoopSource;
    private final Map<Long, MacWindow> windowsByDelegate = new HashMap<>();
    private volatile Consumer<String> externalUrlOpenerForTesting;

    @Override
    public String name() {
        return "macos/wkwebview";
    }

    @Override
    public boolean nativeLoop() {
        return true;
    }

    @Override
    public void checkAppCreationThread() {
        if (!Objc.isMainThreadProcess()) {
            throw new IllegalStateException(
                    "The Haruhikage native shell must be created on the UI main thread (Thread 0); "
                            + "start the JVM with -XstartOnFirstThread");
        }
    }

    @Override
    public boolean isUIThread() {
        return Objc.isMainThreadProcess();
    }

    @Override
    public void init(AppHandler handler) {
        Objects.requireNonNull(handler);
        this.handler = handler;
        theBackend = this;
        appArena = Arena.ofConfined();
        Objc.loadLibraries();
        registerDelegateClasses();
        Objc.withPool(() -> {
            nsApp = Objc.sendObj(Objc.cls("NSApplication"), "sharedApplication");
            Objc.sendObj(nsApp, "setActivationPolicy:", Objc.NS_APPLICATION_ACTIVATION_POLICY_REGULAR);
            appDelegate = Objc.alloc(appDelegateClass);
            Objc.sendObj(nsApp, "setDelegate:", appDelegate);
        });
        setupRunLoopSource();
        LOG.info("haruhikage: macOS backend initialized ({})", name());
    }

    @Override
    public void signal() {
        MemorySegment source = runLoopSource;
        if (source != null) {
            Objc.invoke(Objc.downcall(Objc.libCf(), "CFRunLoopSourceSignal",
                    Objc.descriptor(void.class, MemorySegment.class)), source);
            Objc.invoke(Objc.downcall(Objc.libCf(), "CFRunLoopWakeUp",
                    Objc.descriptor(void.class, MemorySegment.class)), runLoop);
        }
    }

    @Override
    public void run() {
        Objc.sendVoid(nsApp, "run");
    }

    @Override
    public void quit() {
        Objc.withPool(() -> {
            // stop: takes effect after the next event; post one so Run returns immediately.
            Objc.sendVoid(nsApp, "stop:", MemorySegment.NULL);
            postWakeEvent();
        });
    }

    @Override
    public void finish() {
        try {
            appArena.close();
        } catch (Throwable t) {
            LOG.warn("haruhikage: closing the app arena failed", t);
        } finally {
            appArenaClosed = true;
        }
        theBackend = null;
    }

    @Override
    public NativeWindow createWindow(WindowSpec spec, WindowHandler handler) {
        return MacWindow.create(this, spec, this.handler, handler);
    }

    @Override
    public void openExternal(String url) {
        Consumer<String> opener = externalUrlOpenerForTesting;
        if (opener != null) {
            opener.accept(url);
            return;
        }
        Objc.withPool(() -> {
            try (Arena temp = Arena.ofConfined()) {
                MemorySegment nsUrl = Objc.sendObj(Objc.cls("NSURL"), "URLWithString:",
                        Objc.nsString(temp, url));
                if (nsUrl.address() == 0) {
                    LOG.warn("haruhikage: cannot build an NSURL for {}", url);
                    return;
                }
                MemorySegment workspace = Objc.sendObj(Objc.cls("NSWorkspace"), "sharedWorkspace");
                boolean opened = Objc.sendBool(workspace, "openURL:", nsUrl);
                if (!opened) {
                    LOG.warn("haruhikage: no application can open {}", url);
                }
            }
        });
    }

    // ---- test hooks (internal, used by this module's GUI smoke tests) ----

    /** Replaces the system-browser handoff with a recorder; must be set before {@link #init}. */
    public void setExternalUrlOpenerForTesting(Consumer<String> opener) {
        this.externalUrlOpenerForTesting = opener;
    }

    public boolean isAppArenaClosedForTesting() {
        return appArenaClosed;
    }

    /** Sends the AppKit terminate request ([NSApp terminate:]), as the Quit menu item does. Main thread only. */
    public void sendTerminateRequestForTesting() {
        Objc.withPool(() -> Objc.sendVoid(nsApp, "terminate:", MemorySegment.NULL));
    }

    // ---- window registry (main thread only) ----

    void registerWindow(long delegateAddress, MacWindow window) {
        windowsByDelegate.put(delegateAddress, window);
    }

    void unregisterWindow(long delegateAddress) {
        windowsByDelegate.remove(delegateAddress);
    }

    private MacWindow windowFor(MemorySegment self) {
        return self == null ? null : windowsByDelegate.get(self.address());
    }

    MemorySegment windowDelegateClass() {
        return windowDelegateClass;
    }

    private MemorySegment appDelegateClass;
    private MemorySegment windowDelegateClass;

    private void registerDelegateClasses() {
        appDelegateClass = Objc.registerClass(appArena, "HaruAppDelegate", "NSObject",
                List.of("NSApplicationDelegate"),
                method("applicationWillFinishLaunching:", "v@:@", "upWillFinishLaunching", VOID3),
                method("applicationDidFinishLaunching:", "v@:@", "upDidFinishLaunching", VOID3),
                method("applicationShouldTerminate:", "q@:@", "upShouldTerminate", LONG3),
                method("haruhikageHandleQuitEvent:withReplyEvent:", "v@:@@", "upQuitAppleEvent", VOID4),
                method("applicationSupportsSecureRestorableState:", "B@:@", "upSecureRestorableState", BOOL3),
                method("applicationShouldTerminateAfterLastWindowClosed:", "B@:@", "upTerminateAfterLastWindowClosed", BOOL3));
        windowDelegateClass = Objc.registerClass(appArena, "HaruWindowDelegate", "NSObject",
                List.of("NSWindowDelegate", "WKNavigationDelegate", "WKUIDelegate"),
                method("windowWillClose:", "v@:@", "upWindowWillClose", VOID3),
                method("webView:decidePolicyForNavigationAction:decisionHandler:", "v@:@@@?",
                        "upDecidePolicy", VOID5),
                method("webView:createWebViewWithConfiguration:forNavigationAction:windowFeatures:",
                        "@@:@@@@", "upCreateWebView", OBJ6));
    }

    private static final MethodType VOID3 = MethodType.methodType(void.class,
            MemorySegment.class, MemorySegment.class, MemorySegment.class);
    private static final MethodType VOID4 = MethodType.methodType(void.class,
            MemorySegment.class, MemorySegment.class, MemorySegment.class, MemorySegment.class);
    private static final MethodType VOID5 = MethodType.methodType(void.class,
            MemorySegment.class, MemorySegment.class, MemorySegment.class, MemorySegment.class, MemorySegment.class);
    private static final MethodType OBJ6 = MethodType.methodType(MemorySegment.class,
            MemorySegment.class, MemorySegment.class, MemorySegment.class, MemorySegment.class,
            MemorySegment.class, MemorySegment.class);
    private static final MethodType LONG3 = MethodType.methodType(long.class,
            MemorySegment.class, MemorySegment.class, MemorySegment.class);
    private static final MethodType BOOL3 = MethodType.methodType(boolean.class,
            MemorySegment.class, MemorySegment.class, MemorySegment.class);

    private Objc.ObjcMethod method(String selector, String encoding, String upcall, MethodType type) {
        try {
            return new Objc.ObjcMethod(selector, encoding, LOOKUP.findStatic(MacBackend.class, upcall, type));
        } catch (Throwable t) {
            throw new IllegalStateException("cannot look up the upcall " + upcall, t);
        }
    }

    // ---- CF run loop source: delivers posted tasks to the UI main thread ----

    private void setupRunLoopSource() {
        runLoop = (MemorySegment) Objc.invoke(Objc.downcall(Objc.libCf(), "CFRunLoopGetMain",
                Objc.descriptor(MemorySegment.class)));
        MethodHandle perform;
        try {
            perform = LOOKUP.findStatic(MacBackend.class, "upRunLoopPerform",
                    MethodType.methodType(void.class, MemorySegment.class));
        } catch (Throwable t) {
            throw new IllegalStateException("cannot look up upRunLoopPerform", t);
        }
        MemorySegment performStub = Objc.LINKER.upcallStub(perform,
                FunctionDescriptor.ofVoid(Objc.ADDRESS), appArena);
        MemorySegment context = appArena.allocate(10 * 8, 8);
        context.set(Objc.ADDRESS, 72, performStub);
        runLoopSource = (MemorySegment) Objc.invoke(Objc.downcall(Objc.libCf(), "CFRunLoopSourceCreate",
                Objc.descriptor(MemorySegment.class, MemorySegment.class, long.class, MemorySegment.class)),
                MemorySegment.NULL, 0L, context);
        Objc.invoke(Objc.downcall(Objc.libCf(), "CFRunLoopAddSource",
                Objc.descriptor(void.class, MemorySegment.class, MemorySegment.class, MemorySegment.class)),
                runLoop, runLoopSource, kCFRunLoopCommonModes());
    }

    private MemorySegment kCFRunLoopCommonModes() {
        return Objc.libCf().find("kCFRunLoopCommonModes").orElseThrow()
                .reinterpret(8).get(Objc.ADDRESS, 0);
    }

    private void postWakeEvent() {
        try (Arena temp = Arena.ofConfined()) {
            MethodHandle otherEvent = Objc.msgSend(FunctionDescriptor.of(Objc.ADDRESS, Objc.ADDRESS, Objc.ADDRESS,
                    ValueLayout.JAVA_LONG, Objc.NSRECT, ValueLayout.JAVA_LONG, ValueLayout.JAVA_DOUBLE,
                    ValueLayout.JAVA_LONG, Objc.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG));
            MemorySegment event = (MemorySegment) Objc.invoke(otherEvent, Objc.cls("NSEvent"),
                    Objc.sel("otherEventWithType:location:modifierFlags:timestamp:windowNumber:context:subtype:data1:data2:"),
                    Objc.NS_EVENT_TYPE_APPLICATION_DEFINED, Objc.allocRect(temp, 0, 0), 0L, 0.0, 0L,
                    MemorySegment.NULL, Objc.WAKE_EVENT_SUBTYPE, 0L, 0L);
            Objc.sendVoid(nsApp, "postEvent:atStart:", event, true);
        }
    }

    // ---- upcalls: never let a Java exception cross into native code ----

    private static void upRunLoopPerform(MemorySegment info) {
        try {
            Objc.withPool(() -> {
                try {
                    theBackend.handler.dispatch();
                } catch (Throwable t) {
                    LOG.error("haruhikage: dispatch failed", t);
                }
            });
        } catch (Throwable t) {
            LOG.error("haruhikage: run loop perform failed", t);
        }
    }

    private static void upWillFinishLaunching(MemorySegment self, MemorySegment cmd, MemorySegment note) {
        try {
            Objc.withPool(() -> {
                MemorySegment manager = Objc.sendObj(Objc.cls("NSAppleEventManager"), "sharedAppleEventManager");
                Objc.sendVoid(manager, "setEventHandler:andSelector:forEventClass:andEventID:",
                        self, Objc.sel("haruhikageHandleQuitEvent:withReplyEvent:"),
                        Objc.APPLE_EVENT_CLASS, Objc.APPLE_EVENT_QUIT);
            });
        } catch (Throwable t) {
            LOG.error("haruhikage: registering the quit Apple Event handler failed", t);
        }
    }

    private static void upDidFinishLaunching(MemorySegment self, MemorySegment cmd, MemorySegment note) {
        try {
            Objc.sendVoid(theBackend.nsApp, "activateIgnoringOtherApps:", true);
        } catch (Throwable t) {
            LOG.error("haruhikage: activation failed", t);
        }
        try {
            theBackend.handler.ready();
        } catch (Throwable t) {
            LOG.error("haruhikage: ready callback failed", t);
        }
    }

    private static long upShouldTerminate(MemorySegment self, MemorySegment cmd, MemorySegment app) {
        try {
            // The core runs the exit sequence (quit hooks once) and calls quit(),
            // which stops the run loop; AppKit must not end the process itself.
            theBackend.handler.quitRequested();
        } catch (Throwable t) {
            LOG.error("haruhikage: quit-requested callback failed", t);
        }
        return 0L; // NSTerminateCancel
    }

    private static void upQuitAppleEvent(MemorySegment self, MemorySegment cmd, MemorySegment event, MemorySegment reply) {
        try {
            theBackend.handler.quitRequested();
        } catch (Throwable t) {
            LOG.error("haruhikage: quit Apple Event handling failed", t);
        }
    }

    private static boolean upSecureRestorableState(MemorySegment self, MemorySegment cmd, MemorySegment app) {
        return true;
    }

    private static boolean upTerminateAfterLastWindowClosed(MemorySegment self, MemorySegment cmd, MemorySegment app) {
        // The core counts windows itself and quits when none is left.
        return false;
    }

    private static void upWindowWillClose(MemorySegment self, MemorySegment cmd, MemorySegment note) {
        try {
            MacWindow window = theBackend.windowFor(self);
            if (window != null) {
                window.onWillClose();
            }
        } catch (Throwable t) {
            LOG.error("haruhikage: windowWillClose handling failed", t);
        }
    }

    private static void upDecidePolicy(MemorySegment self, MemorySegment cmd, MemorySegment web,
                                       MemorySegment action, MemorySegment decisionHandler) {
        MacWindow window = theBackend.windowFor(self);
        if (window == null) {
            Objc.callBlock(decisionHandler, 1L); // allow: the window is gone
            return;
        }
        try {
            window.decidePolicy(action, decisionHandler);
        } catch (Throwable t) {
            LOG.error("haruhikage: navigation decision failed", t);
            try {
                Objc.callBlock(decisionHandler, 0L); // cancel on internal failure
            } catch (Throwable ignored) {
                // no way to report across the boundary
            }
        }
    }

    private static MemorySegment upCreateWebView(MemorySegment self, MemorySegment cmd, MemorySegment web,
                                                 MemorySegment configuration, MemorySegment action,
                                                 MemorySegment features) {
        try {
            MacWindow window = theBackend.windowFor(self);
            if (window != null) {
                window.newWindowRequested(action);
            }
        } catch (Throwable t) {
            LOG.error("haruhikage: new-window handling failed", t);
        }
        return MemorySegment.NULL; // deny the new web view
    }
}
