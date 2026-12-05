package dev.haruhikage.core;

import dev.haruhikage.core.internal.CoreUrlValidation;

import java.util.Objects;

/**
 * Options for a native window. Created with {@link #builder()}. When {@code url} is left
 * unset the window opens showing blank content; the app loads an address later with
 * {@link Window#load(String)}.
 */
public final class WindowOptions {

    private final String title;
    private final int width;
    private final int height;
    private final String url;

    private WindowOptions(Builder builder) {
        this.title = builder.title;
        this.width = builder.width;
        this.height = builder.height;
        this.url = builder.url;
    }

    public static Builder builder() {
        return new Builder();
    }

    public String title() {
        return title;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public String url() {
        return url;
    }

    public static final class Builder {

        private String title = "Haruhikage";
        private int width = 1280;
        private int height = 800;
        private String url;

        private Builder() {}

        public Builder title(String title) {
            this.title = Objects.requireNonNull(title, "title");
            return this;
        }

        public Builder size(int width, int height) {
            if (width <= 0 || height <= 0) {
                throw new IllegalArgumentException("window size must be positive: " + width + "x" + height);
            }
            this.width = width;
            this.height = height;
            return this;
        }

        public Builder url(String url) {
            CoreUrlValidation.requireAbsoluteHttpUrl(url);
            this.url = url;
            return this;
        }

        public WindowOptions build() {
            if (url != null) {
                CoreUrlValidation.requireAbsoluteHttpUrl(url);
            }
            return new WindowOptions(this);
        }
    }
}
