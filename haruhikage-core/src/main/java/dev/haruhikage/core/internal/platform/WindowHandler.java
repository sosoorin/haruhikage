package dev.haruhikage.core.internal.platform;

/**
 * Receives window and web view events from the backend. Called on the UI main thread.
 */
public interface WindowHandler {

    /** Called after the native window has been destroyed. */
    void closed();

    /** Called before a page-initiated navigation; the result decides its fate. */
    NavDecision navigationRequested(Navigation navigation);

    /** Called for window.open() and target="_blank" requests. v0.1 hands http(s) URLs
     * to the system browser and denies the new web view. */
    void newWindowRequested(String url);
}
