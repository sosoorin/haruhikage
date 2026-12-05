package dev.haruhikage.core.internal;

import java.net.URI;
import java.util.Locale;

/**
 * v0.1 only accepts absolute http(s) URLs: the web view hosts one application origin,
 * everything else either goes to the system browser or is rejected at the boundary.
 */
public final class CoreUrlValidation {

    private CoreUrlValidation() {}

    public static void requireAbsoluteHttpUrl(String url) {
        if (url == null) {
            throw new IllegalArgumentException("v0.1 只支持绝对的 http(s) 地址：url 未设置");
        }
        URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("v0.1 只支持绝对的 http(s) 地址：" + url, e);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if ((!scheme.equals("http") && !scheme.equals("https")) || uri.getHost() == null) {
            throw new IllegalArgumentException("v0.1 只支持绝对的 http(s) 地址：" + url);
        }
    }
}
