package dev.haruhikage.core;

/**
 * The application object; obtained with {@link Haru#app()}.
 */
public final class HaruApp {

    private final CoreRuntime runtime;

    HaruApp(CoreRuntime runtime) {
        this.runtime = runtime;
    }

    /**
     * Registers an action that runs once, after the application is ready, on the UI main
     * thread. Actions registered before readiness run in registration order at readiness;
     * later ones run as soon as possible. On platforms without a native shell the action
     * runs immediately. Returns the same object for chaining.
     */
    public HaruApp whenReady(Runnable action) {
        runtime.whenReady(action);
        return this;
    }

    /**
     * Registers a hook that runs exactly once before the application exits, on the UI main
     * thread. The exit is triggered by closing the last window or by a terminate request.
     */
    public HaruApp onExit(Runnable hook) {
        runtime.onExit(hook);
        return this;
    }

    /**
     * Runs the native event loop on the UI main thread and blocks until the application
     * exits. Must be called from the thread that started the process ({@code
     * -XstartOnFirstThread} on macOS); may be called only once.
     */
    public void run() {
        runtime.run();
    }
}
