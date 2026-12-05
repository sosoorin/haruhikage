package dev.haruhikage.core;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * GUI smoke tests against the real macOS backend. They fork child JVMs that open real
 * windows, so they only run under the {@code gui} Maven profile on a macOS machine with
 * a logged-in desktop session:
 *
 * <pre>{@code
 * mvn -pl haruhikage-core test -Pgui
 * }</pre>
 */
@Tag("gui")
class GuiSmokeTest {

    private static final Duration CHILD_TIMEOUT = Duration.ofSeconds(60);

    @Test
    void scenario1LoadsALocalPage() throws Exception {
        Result result = runChild("load");
        assertThat(result.exitCode()).as("child result:\n" + result).isZero();
        assertThat(result.stdout()).contains("EVIDENCE requests=[/");
        assertThat(result.stdout()).contains("EVIDENCE run-returned=true");
        assertThat(result.stdout()).contains("EVIDENCE arena-closed=true");
        assertThat(result.stdout()).contains("EVIDENCE exit-hook-count=1");
    }

    @Test
    void scenario2PersistsCookiesAndLocalStorageAcrossRestarts() throws Exception {
        Path home = Files.createTempDirectory("haru-gui-home");
        int port = freePort();
        Result first = runChild("persist-write", port, home, List.of("-XstartOnFirstThread"));
        assertThat(first.exitCode()).as("first launch\n" + first).isZero();
        Result second = runChild("persist-read", port, home, List.of("-XstartOnFirstThread"));
        assertThat(second.stdout()).contains("EVIDENCE persistence=ok");
        assertThat(second.exitCode()).as("second launch\n" + second).isZero();
    }

    @Test
    void scenario3HandsExternalLinksAndNewWindowRequestsToTheBrowser() throws Exception {
        Result result = runChild("external-links");
        assertThat(result.exitCode()).as("child result:\n" + result).isZero();
        assertThat(result.stdout()).contains("EVIDENCE external=https://example.org/");
        assertThat(result.stdout()).contains("EVIDENCE run-returned=true");
        assertThat(result.stdout()).contains("EVIDENCE arena-closed=true");
        assertThat(result.stdout()).contains("EVIDENCE exit-hook-count=1");
    }

    @Test
    void scenario4ClosingTheLastWindowRunsTheExitHookOnce() throws Exception {
        Result result = runChild("close-quit");
        assertThat(result.exitCode()).as("child result:\n" + result).isZero();
        assertThat(result.stdout()).contains("EVIDENCE exit-hook=1");
        assertThat(result.stdout()).contains("EVIDENCE run-returned=true");
        assertThat(result.stdout()).contains("EVIDENCE arena-closed=true");
        assertThat(result.stdout()).contains("EVIDENCE exit-hook-count=1");
    }

    @Test
    void scenario5TerminateRequestRunsTheExitHookOnce() throws Exception {
        Result result = runChild("terminate-quit");
        assertThat(result.exitCode()).as("child result:\n" + result).isZero();
        assertThat(result.stdout()).contains("EVIDENCE exit-hook=1");
        assertThat(result.stdout()).contains("EVIDENCE run-returned=true");
        assertThat(result.stdout()).contains("EVIDENCE arena-closed=true");
        assertThat(result.stdout()).contains("EVIDENCE exit-hook-count=1");
    }

    @Test
    void scenario6WithoutXstartOnFirstThreadAppCreationFails() throws Exception {
        Result result = runChild("missing-flag", 0, Files.createTempDirectory("haru-gui-home"), List.of());
        assertThat(result.stderr())
                .as("scenario6 result:\n" + result)
                .contains("-XstartOnFirstThread");
        assertThat(result.exitCode()).as("exit code\n" + result).isNotZero();
    }

    // ---- child process plumbing ----

    private Result runChild(String mode) throws Exception {
        return runChild(mode, 0, Files.createTempDirectory("haru-gui-home"), List.of("-XstartOnFirstThread"));
    }

    private Result runChild(String mode, int port, Path home, List<String> jvmArgs) throws Exception {
        Path stdout = Files.createTempFile("haru-gui-stdout-", ".log");
        Path stderr = Files.createTempFile("haru-gui-stderr-", ".log");
        int resolvedPort = port == 0 ? freePort() : port;
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.addAll(jvmArgs);
        command.add("--enable-native-access=ALL-UNNAMED");
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add("dev.haruhikage.core.GuiChildMain");
        command.add(mode);
        command.add(String.valueOf(resolvedPort));
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.environment().put("HOME", home.toString());
        // The macOS java launcher propagates JAVA_STARTED_ON_FIRST_THREAD_<pid> to child
        // processes; strip it so every child is controlled by its own explicit JVM flags.
        builder.environment().keySet().removeIf(name -> name.startsWith("JAVA_STARTED_ON_FIRST_THREAD"));
        builder.redirectOutput(stdout.toFile());
        builder.redirectError(stderr.toFile());
        Process process = builder.start();
        boolean finished = process.waitFor(CHILD_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            return new Result(mode, -1, "TIMEOUT after " + CHILD_TIMEOUT,
                    Files.readString(stderr));
        }
        return new Result(mode, process.exitValue(), Files.readString(stdout), Files.readString(stderr));
    }

    private static int freePort() throws IOException {
        try (var socket = new java.net.ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private record Result(String mode, int exitCode, String stdout, String stderr) {
        @Override
        public String toString() {
            return "mode=" + mode + " exit=" + exitCode + "\n--stdout--\n" + stdout + "\n--stderr--\n" + stderr;
        }
    }
}
