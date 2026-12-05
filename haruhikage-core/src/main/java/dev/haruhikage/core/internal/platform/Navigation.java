package dev.haruhikage.core.internal.platform;

/** A navigation request reported by the web view. */
public record Navigation(String url, boolean mainFrame) {}
