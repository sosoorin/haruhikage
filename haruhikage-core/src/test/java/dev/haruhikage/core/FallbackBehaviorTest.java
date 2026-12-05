package dev.haruhikage.core;

import dev.haruhikage.core.internal.Backends;
import dev.haruhikage.core.internal.fallback.FallbackBackend;
import dev.haruhikage.core.internal.mac.MacBackend;
import dev.haruhikage.core.internal.platform.Backend;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FallbackBehaviorTest {

    @Test
    void platformSelectionFollowsOsAndHeadlessFlag() {
        assertThat(Backends.selectFor("Mac OS X", false)).isInstanceOf(MacBackend.class);
        assertThat(Backends.selectFor("Mac OS X", true)).isInstanceOf(FallbackBackend.class);
        assertThat(Backends.selectFor("Linux", false)).isInstanceOf(FallbackBackend.class);
        assertThat(Backends.selectFor("Windows 11", false)).isInstanceOf(FallbackBackend.class);
        assertThat(Backends.selectFor(null, false)).isInstanceOf(FallbackBackend.class);
    }

    @Test
    void fallbackWhenReadyRunsTheActionImmediately() {
        CoreRuntime runtime = CoreRuntime.createForTesting(new FallbackBackend());
        AtomicBoolean ran = new AtomicBoolean(false);
        HaruApp app = runtime.app();
        assertThat(app.whenReady(() -> ran.set(true))).isSameAs(app);
        assertThat(ran).isTrue();
    }

    @Test
    void fallbackRunReturnsImmediately() {
        CoreRuntime runtime = CoreRuntime.createForTesting(new FallbackBackend());
        runtime.app().run();
        assertThat(runtime.isNativeAvailable()).isFalse();
    }

    @Test
    void fallbackNewWindowIsRefused() {
        CoreRuntime runtime = CoreRuntime.createForTesting(new FallbackBackend());
        WindowOptions options = WindowOptions.builder().url("http://127.0.0.1:8080/").build();
        assertThatThrownBy(() -> runtime.newWindow(options))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void theHeadlessPropertyKeepsTheNativeShellOff() {
        System.setProperty("haruhikage.headless", "true");
        try {
            Backend selected = Backends.select();
            assertThat(selected).isInstanceOf(FallbackBackend.class);
            assertThat(selected.nativeLoop()).isFalse();
        } finally {
            System.clearProperty("haruhikage.headless");
        }
        Backend restored = Backends.select();
        Backend expected = Backends.selectFor(System.getProperty("os.name"), false);
        assertThat(restored.name())
                .as("the property is restored; the selection matches a headless=false selection on this platform")
                .isEqualTo(expected.name());
    }
}
