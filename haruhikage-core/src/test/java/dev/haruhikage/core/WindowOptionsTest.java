package dev.haruhikage.core;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WindowOptionsTest {

    @Test
    void builderAcceptsTheThreeDocumentedCalls() {
        WindowOptions options = WindowOptions.builder()
                .title("Hello App")
                .size(1024, 720)
                .url("http://127.0.0.1:8080/")
                .build();
        assertThat(options.title()).isEqualTo("Hello App");
        assertThat(options.width()).isEqualTo(1024);
        assertThat(options.height()).isEqualTo(720);
        assertThat(options.url()).isEqualTo("http://127.0.0.1:8080/");
    }

    @Test
    void builderFillsDefaults() {
        WindowOptions options = WindowOptions.builder().url("https://example.org/").build();
        assertThat(options.title()).isEqualTo("Haruhikage");
        assertThat(options.width()).isEqualTo(1280);
        assertThat(options.height()).isEqualTo(800);
    }

    @Test
    void relativeUrlIsRejected() {
        assertThatThrownBy(() -> WindowOptions.builder().url("/"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("http(s)");
    }

    @Test
    void nonHttpSchemesAreRejected() {
        assertThatThrownBy(() -> WindowOptions.builder().url("file:///etc/hosts"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WindowOptions.builder().url("mailto:someone@example.org"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WindowOptions.builder().url("not a url"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WindowOptions.builder().url(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void buildWithoutUrlOpensABlankPlaceholderWindow() {
        WindowOptions options = WindowOptions.builder().title("x").build();
        assertThat(options.url()).isNull();
    }

    @Test
    void nonPositiveSizeIsRejected() {
        assertThatThrownBy(() -> WindowOptions.builder().size(0, 100))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WindowOptions.builder().size(100, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
