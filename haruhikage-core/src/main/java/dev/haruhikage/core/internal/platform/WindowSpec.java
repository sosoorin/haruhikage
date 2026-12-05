package dev.haruhikage.core.internal.platform;

/** Fully resolved window options; the public layer fills every default before this reaches a backend. */
public record WindowSpec(String title, int width, int height, String url) {}
