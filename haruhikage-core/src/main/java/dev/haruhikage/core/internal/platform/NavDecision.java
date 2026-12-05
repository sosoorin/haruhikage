package dev.haruhikage.core.internal.platform;

/** Outcome of the navigation policy for a navigation request. */
public enum NavDecision {
    /** Load the URL in the web view. */
    LOAD,
    /** Hand the URL to the system default browser; the web view must not load it. */
    OPEN_EXTERNAL,
    /** Do not load and do not open; record a log entry. */
    DENY
}
