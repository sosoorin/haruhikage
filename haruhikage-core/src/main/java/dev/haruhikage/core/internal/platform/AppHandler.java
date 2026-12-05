package dev.haruhikage.core.internal.platform;

/**
 * Receives application level events from the backend.
 */
public interface AppHandler {

    /** Called once the application has finished launching, on the UI main thread. */
    void ready();

    /**
     * Schedules a task on the UI main thread. Safe to call from any thread.
     */
    void post(Runnable task);

    /**
     * Asks the core to drain its queue of tasks scheduled for the UI main thread.
     * Called from the backend's run loop source.
     */
    void dispatch();

    /** Called when the user or the OS asks the application to quit. The core runs its
     * exit sequence (quit hooks once) and calls {@link Backend#quit()}. */
    void quitRequested();
}
