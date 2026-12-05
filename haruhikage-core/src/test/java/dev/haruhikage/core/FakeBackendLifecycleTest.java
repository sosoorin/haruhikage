package dev.haruhikage.core;

import dev.haruhikage.core.internal.fake.FakeBackend;
import dev.haruhikage.core.internal.platform.NavDecision;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FakeBackendLifecycleTest {

    @Test
    void whenReadyRunsInOrderAndTheWindowReceivesLoadAndClose() throws Exception {
        FakeBackend backend = new FakeBackend();
        CoreRuntime runtime = CoreRuntime.createForTesting(backend);
        List<String> order = new CopyOnWriteArrayList<>();
        List<String> hooks = new CopyOnWriteArrayList<>();

        runtime.whenReady(() -> order.add("ready-1"));
        runtime.whenReady(() -> {
            runtime.newWindow(WindowOptions.builder().url("http://127.0.0.1:8080/").build());
            order.add("ready-2");
        });
        runtime.onExit(() -> hooks.add("hook"));

        Thread loop = new Thread(() -> runtime.app().run(), "fake-ui-loop");
        loop.start();

        FakeBackend.FakeWindow window = awaitWindow(backend);
        awaitCondition(() -> !window.loads.isEmpty(), "the initial load reached the fake window");
        window.loads.clear();
        window.close();

        loop.join(TimeUnit.SECONDS.toMillis(5));
        assertThat(loop.isAlive()).as("run() returned").isFalse();

        assertThat(order).containsExactly("ready-1", "ready-2");
        assertThat(hooks).as("the exit hook ran exactly once").containsExactly("hook");
        assertThat(window.closed).isTrue();
        assertThat(backend.events).contains("init", "run-start", "quit", "finish", "run-end");
        assertThat(backend.events.indexOf("quit")).isLessThan(backend.events.indexOf("run-end"));
    }

    @Test
    void loadCloseAndOpenExternalReachTheBackend() throws Exception {
        FakeBackend backend = new FakeBackend();
        CoreRuntime runtime = CoreRuntime.createForTesting(backend);

        Thread loop = new Thread(() -> runtime.app().run(), "fake-ui-loop");
        loop.start();

        Window window = runtime.newWindow(WindowOptions.builder().url("http://127.0.0.1:9001/").build());
        FakeBackend.FakeWindow fake = awaitWindow(backend);
        awaitCondition(() -> !fake.loads.isEmpty(), "the initial load reached the fake window");

        window.load("http://127.0.0.1:9001/settings");
        awaitCondition(() -> fake.loads.contains("http://127.0.0.1:9001/settings"), "load reached the backend");

        window.close();
        loop.join(TimeUnit.SECONDS.toMillis(5));
        assertThat(loop.isAlive()).as("run() returned").isFalse();
    }

    @Test
    void runCannotBeCalledTwice() throws Exception {
        FakeBackend backend = new FakeBackend();
        CoreRuntime runtime = CoreRuntime.createForTesting(backend);
        Thread loop = new Thread(() -> runtime.app().run(), "fake-ui-loop");
        loop.start();
        awaitCondition(() -> backend.events.contains("run-start"), "the loop started");
        assertThatThrownBy(() -> runtime.app().run())
                .isInstanceOf(IllegalStateException.class);
        runtime.prepareExit("test");
        loop.join(TimeUnit.SECONDS.toMillis(5));
        assertThat(loop.isAlive()).isFalse();
    }

    @Test
    void newWindowRequestsOpenHttpSUrlsOnTheBackendAndDenyTheRest() {
        FakeBackend backend = new FakeBackend();
        CoreRuntime runtime = CoreRuntime.createForTesting(backend);

        runtime.openExternal("https://example.org/page");
        runtime.openExternal("http://example.org/page");
        runtime.openExternal("file:///etc/hosts");
        runtime.openExternal("mailto:someone@example.org");
        runtime.openExternal(null);

        assertThat(backend.openedExternal).containsExactly("https://example.org/page", "http://example.org/page");
    }

    @Test
    void aBlankPlaceholderWindowLoadsNothingAndFollowsTheFirstAppLoad() throws Exception {
        FakeBackend backend = new FakeBackend();
        CoreRuntime runtime = CoreRuntime.createForTesting(backend);

        Thread loop = new Thread(() -> runtime.app().run(), "fake-ui-loop");
        loop.start();

        Window window = runtime.newWindow(WindowOptions.builder().title("placeholder").build());
        FakeBackend.FakeWindow fake = awaitWindow(backend);
        awaitCondition(() -> backend.events.stream().anyMatch(e -> e.startsWith("create-window")),
                "the placeholder window was created");
        assertThat(fake.loads).as("a blank placeholder window performs no initial load").isEmpty();

        assertThat(fake.requestNavigation("http://127.0.0.1:9001/"))
                .as("before any load the window has no origin; page navigations are cross-origin")
                .isEqualTo(NavDecision.OPEN_EXTERNAL);

        window.load("http://127.0.0.1:9001/");
        awaitCondition(() -> fake.loads.contains("http://127.0.0.1:9001/"), "the app load reached the backend");
        assertThat(fake.requestNavigation("http://127.0.0.1:9001/settings"))
                .as("after the app load, same-origin page navigations load")
                .isEqualTo(NavDecision.LOAD);
        assertThat(fake.requestNavigation("https://example.org/"))
                .isEqualTo(NavDecision.OPEN_EXTERNAL);

        window.close();
        loop.join(TimeUnit.SECONDS.toMillis(5));
        assertThat(loop.isAlive()).as("run() returned").isFalse();
    }

    private static FakeBackend.FakeWindow awaitWindow(FakeBackend backend) throws InterruptedException {
        awaitCondition(() -> !backend.windows.isEmpty(), "a window was created");
        return backend.windows.get(0);
    }

    private static void awaitCondition(Condition condition, String what) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.test()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("timed out waiting for " + what);
            }
            Thread.sleep(5);
        }
    }

    private interface Condition {
        boolean test();
    }
}
