package dev.haruhikage.spring;

import dev.haruhikage.testapp.orchestration.OrchestrationTestApp;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Orchestration tests on a fake shell with a real embedded servlet server; the tests never
 * open a window. {@link OrchestrationTestApp} records its progress on a shared timeline.
 */
@ExtendWith(OutputCaptureExtension.class)
class DesktopAppRunnerTest {

    private static final Duration WAIT = Duration.ofSeconds(30);

    private ExecutorService executor;

    @BeforeEach
    void setUp() {
        OrchestrationTestApp.TIMELINE.clear();
        executor = Executors.newCachedThreadPool();
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    @Test
    void theWindowOpensBeforeSpringBootsAndTheShellExitClosesTheContext() throws Exception {
        List<String> timeline = OrchestrationTestApp.TIMELINE;
        FakeDesktopShell shell = new FakeDesktopShell(timeline);
        DesktopAppRunner runner = new DesktopAppRunner(shell);
        Future<Integer> exit = submit(runner, new String[0]);

        awaitTimeline(() -> firstIndexStartingWith(timeline, "app:spring-thread") >= 0, "Spring booting");
        assertThat(timeline.indexOf("shell:window-opened"))
                .as("the placeholder window opens before Spring boots")
                .isLessThan(firstIndexStartingWith(timeline, "app:spring-thread"));

        awaitTimeline(() -> !shell.loads.isEmpty(), "the computed address reached the shell");
        String url = shell.loads.get(0);
        assertThat(url).startsWith("http://127.0.0.1:").endsWith("/");
        assertThat(httpStatus(url)).isEqualTo(200);
        awaitTimeline(() -> timeline.contains("app:context-ready"), "the application became ready");

        shell.fireExitSequence();
        assertThat(exit.get(WAIT.toSeconds(), TimeUnit.SECONDS)).as("exit code").isZero();
        assertThat(timeline).contains("app:context-closed");
        assertThat(shell.exitHookExecutionCount()).as("the exit hook ran exactly once").isEqualTo(1);
    }

    @Test
    void aWindowClosedWhileSpringStillStartsExitsZero() throws Exception {
        List<String> timeline = OrchestrationTestApp.TIMELINE;
        FakeDesktopShell shell = new FakeDesktopShell(timeline);
        DesktopAppRunner runner = new DesktopAppRunner(shell);
        Future<Integer> exit = submit(runner, new String[] {"--test.startup-delay-ms=1500"});

        awaitTimeline(() -> timeline.contains("shell:on-exit"), "the exit hook registration");
        shell.fireExitSequence();
        assertThat(exit.get(WAIT.toSeconds(), TimeUnit.SECONDS)).as("exit code").isZero();
        assertThat(shell.exitHookExecutionCount()).isEqualTo(1);

        awaitTimeline(() -> firstIndexStartingWith(timeline, "app:spring-thread") >= 0, "Spring booting");
        // Production closes the still-starting context through Spring's shutdown hook at
        // System.exit; the test closes it directly to leave the JVM clean.
        runner.contextForTesting().close();
        assertThat(timeline).contains("app:context-closed");
    }

    @Test
    void aSpringStartupFailureExitsNonZeroAndReportsTheOriginalException(CapturedOutput output) throws Exception {
        FakeDesktopShell shell = new FakeDesktopShell(OrchestrationTestApp.TIMELINE);
        DesktopAppRunner runner = new DesktopAppRunner(shell);
        Future<Integer> exit = submit(runner, new String[] {"--test.fail-startup=true"});

        assertThat(exit.get(WAIT.toSeconds(), TimeUnit.SECONDS)).as("exit code").isEqualTo(1);
        assertThat(output).contains("boom-test-startup-failure");
        assertThat(shell.closeWindowRequested).isTrue();
    }

    @Test
    void anApplicationWithoutWebServerExitsNonZero(CapturedOutput output) throws Exception {
        FakeDesktopShell shell = new FakeDesktopShell(OrchestrationTestApp.TIMELINE);
        DesktopAppRunner runner = new DesktopAppRunner(shell);
        Future<Integer> exit = submit(runner, new String[] {"--spring.main.web-application-type=none"});

        assertThat(exit.get(WAIT.toSeconds(), TimeUnit.SECONDS)).as("exit code").isEqualTo(1);
        assertThat(output).contains("requires a web application");
        assertThat(OrchestrationTestApp.TIMELINE).contains("app:context-closed");
        assertThat(shell.closeWindowRequested).isTrue();
    }

    @Test
    void anExternalContextCloseClosesTheWindowAndExitsZero() throws Exception {
        FakeDesktopShell shell = new FakeDesktopShell(OrchestrationTestApp.TIMELINE);
        DesktopAppRunner runner = new DesktopAppRunner(shell);
        Future<Integer> exit = submit(runner, new String[0]);

        awaitTimeline(() -> !shell.loads.isEmpty(), "the computed address reached the shell");
        runner.contextForTesting().close();

        assertThat(exit.get(WAIT.toSeconds(), TimeUnit.SECONDS)).as("exit code").isZero();
        assertThat(shell.closeWindowRequested).as("the shell closed the window").isTrue();
        assertThat(shell.exitHookExecutionCount()).isEqualTo(1);
        assertThat(OrchestrationTestApp.TIMELINE).contains("app:context-closed");
    }

    @Test
    void theEndFlowRunsOnlyOnceWhenTheWindowClosesBeforeAFailure() throws Exception {
        List<String> timeline = OrchestrationTestApp.TIMELINE;
        FakeDesktopShell shell = new FakeDesktopShell(timeline);
        DesktopAppRunner runner = new DesktopAppRunner(shell);
        Future<Integer> exit = submit(runner,
                new String[] {"--test.fail-startup=true", "--test.startup-delay-ms=1500"});

        awaitTimeline(() -> timeline.contains("shell:on-exit"), "the exit hook registration");
        shell.fireExitSequence();
        assertThat(exit.get(WAIT.toSeconds(), TimeUnit.SECONDS))
                .as("the window close decides the exit code; the later startup failure is ignored")
                .isZero();
        assertThat(shell.exitHookExecutionCount()).as("the exit hook ran exactly once").isEqualTo(1);
        assertThat(shell.closeWindowRequested).as("the runner never requested a second close").isFalse();
    }

    private Future<Integer> submit(DesktopAppRunner runner, String[] args) {
        return executor.submit(() -> runner.runBlocking(OrchestrationTestApp.class, args, builder -> {}));
    }

    private static void awaitTimeline(java.util.function.BooleanSupplier condition, String what)
            throws InterruptedException {
        long deadline = System.nanoTime() + WAIT.toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("timed out waiting for " + what + "; timeline so far: "
                        + OrchestrationTestApp.TIMELINE);
            }
            Thread.sleep(20);
        }
    }

    private static int firstIndexStartingWith(List<String> timeline, String prefix) {
        for (int i = 0; i < timeline.size(); i++) {
            if (timeline.get(i).startsWith(prefix)) {
                return i;
            }
        }
        return -1;
    }

    private static int httpStatus(String url) throws Exception {
        HttpResponse<Void> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(url)).GET().build(),
                HttpResponse.BodyHandlers.discarding());
        return response.statusCode();
    }
}
