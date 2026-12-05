package dev.haruhikage.spring;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * GUI smoke tests for {@code HaruSpring.run} against the real macOS shell. They fork child
 * JVMs that open a real window, so they run only under the {@code gui} Maven profile on a
 * macOS (arm64) machine with a logged-in desktop session:
 *
 * <pre>{@code
 * mvn -pl haruhikage-spring-boot-starter test -Pgui
 * }</pre>
 */
@Tag("gui")
class GuiSmokeTest {

    private static final Duration CHILD_TIMEOUT = Duration.ofSeconds(120);
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
    private static final Pattern EVENT_LINE =
            Pattern.compile("\\{\"ts\":\"([^\"]+)\",\"event\":\"([^\"]+)\"(?:,(.*))?\\}");
    private static final Pattern LOG_TIMESTAMP = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}) ");

    @Test
    void scenario1NormalExit() throws Exception {
        Child child = startChild("normal", true);
        int exit = awaitExit(child);
        List<Event> events = events(child.stdoutText());
        assertThat(exit)
                .as("child result:\n%s%s", child.stdoutText(), child.stderrText())
                .isZero();

        LocalDateTime windowCreated = logTimestamp(child.stdoutText(), "haruhikage: window created");
        LocalDateTime contextReady = eventTime(events, "context-ready");
        assertThat(windowCreated)
                .as("the window is created before the context startup completes")
                .isBefore(contextReady);

        Event springThread = event(events, "spring-thread");
        assertThat(springThread.fields()).contains("\"virtual\":true");
        assertThat(springThread.fields()).doesNotContain("\"thread\":\"main\"");

        assertThat(events).anySatisfy(e -> {
            assertThat(e.name()).isEqualTo("page-requested");
            assertThat(e.fields()).contains("\"path\":\"/\"");
        });
        assertThat(events).anySatisfy(e -> {
            assertThat(e.name()).isEqualTo("context-closed");
        });
        assertThat(events).anySatisfy(e -> assertThat(e.name()).isEqualTo("window-close-requested"));
    }

    @Test
    void scenario2WindowClosedBeforeTheServerIsReady() throws Exception {
        Child child = startChild("early-close", true);
        int exit = awaitExit(child);
        List<Event> events = events(child.stdoutText());
        assertThat(exit)
                .as("child result:\n%s%s", child.stdoutText(), child.stderrText())
                .isZero();

        assertThat(events).anySatisfy(e -> assertThat(e.name()).isEqualTo("window-close-requested"));
        assertThat(events).anySatisfy(e -> assertThat(e.name()).isEqualTo("context-closed"));
        assertThat(events)
                .as("the web view never loaded because the window closed before the server was ready")
                .noneSatisfy(e -> assertThat(e.name()).isEqualTo("page-requested"));
    }

    @Test
    void scenario3StartupFailure() throws Exception {
        Child child = startChild("startup-failure", true);
        int exit = awaitExit(child);
        assertThat(exit).as("child stderr:\n%s", child.stderrText()).isNotZero();
        String combined = child.stdoutText() + child.stderrText();
        assertThat(combined).contains("haruhikage-gui-startup-failure");
    }

    @Test
    void scenario4NoWebServer() throws Exception {
        Child child = startChild("no-web-server", true);
        int exit = awaitExit(child);
        String combined = child.stdoutText() + child.stderrText();
        assertThat(exit).as("combined output:\n%s", combined).isNotZero();
        assertThat(combined).contains("requires a web application");
    }

    @Test
    void scenario5MissingXstartOnFirstThread() throws Exception {
        Child child = startChild("missing-flag", false);
        int exit = awaitExit(child);
        assertThat(exit).as("child stderr:\n%s", child.stderrText()).isNotZero();
        assertThat(child.stderrText()).contains("-XstartOnFirstThread");
    }

    @Test
    void scenario6SigtermClosesTheContextWith143() throws Exception {
        Child child = startChild("sigterm", true);
        long deadline = System.currentTimeMillis() + 60_000;
        while (!child.stdoutText().contains("\"event\":\"page-requested\"")) {
            if (System.currentTimeMillis() > deadline) {
                child.process().destroyForcibly();
                throw new AssertionError("the child never served its page; stdout:\n" + child.stdoutText());
            }
            Thread.sleep(200);
        }
        child.process().destroy(); // SIGTERM on POSIX
        assertThat(child.process().waitFor(CHILD_TIMEOUT.toSeconds(), TimeUnit.SECONDS)).isTrue();
        int exit = child.process().exitValue();
        assertThat(exit).as("child stdout:\n%s", child.stdoutText()).isEqualTo(143);
        assertThat(events(child.stdoutText())).anySatisfy(e -> assertThat(e.name()).isEqualTo("context-closed"));
    }

    // ---- child process plumbing ----

    private int awaitExit(Child child) throws Exception {
        if (!child.process().waitFor(CHILD_TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
            child.process().destroyForcibly();
            throw new AssertionError("the child timed out; stdout:\n" + child.stdoutText());
        }
        return child.process().exitValue();
    }

    private Child startChild(String mode, boolean withStartOnFirstThread) throws IOException {
        Path home = Files.createTempDirectory("haru-gui-home");
        Path stdout = Files.createTempFile("haru-gui-stdout-", ".log");
        Path stderr = Files.createTempFile("haru-gui-stderr-", ".log");
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        if (withStartOnFirstThread) {
            command.add("-XstartOnFirstThread");
        }
        command.add("--enable-native-access=ALL-UNNAMED");
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add(GuiChildMain.class.getName());
        command.add(mode);
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.environment().put("HOME", home.toString());
        // The macOS java launcher propagates JAVA_STARTED_ON_FIRST_THREAD_<pid> to child
        // processes; strip it so every child is controlled by its own explicit JVM flags.
        builder.environment().keySet().removeIf(name -> name.startsWith("JAVA_STARTED_ON_FIRST_THREAD"));
        builder.redirectOutput(stdout.toFile());
        builder.redirectError(stderr.toFile());
        return new Child(builder.start(), stdout, stderr);
    }

    private record Child(Process process, Path stdout, Path stderr) {

        String stdoutText() throws IOException {
            return Files.readString(stdout, StandardCharsets.UTF_8);
        }

        String stderrText() throws IOException {
            return Files.readString(stderr, StandardCharsets.UTF_8);
        }
    }

    private record Event(LocalDateTime time, String name, String fields) {}

    private static List<Event> events(String stdout) {
        List<Event> result = new ArrayList<>();
        for (String line : stdout.split("\n")) {
            Matcher matcher = EVENT_LINE.matcher(line.trim());
            if (matcher.matches()) {
                result.add(new Event(LocalDateTime.parse(matcher.group(1), TIMESTAMP),
                        matcher.group(2), matcher.group(3) == null ? "" : matcher.group(3)));
            }
        }
        return result;
    }

    private static LocalDateTime eventTime(List<Event> events, String name) {
        return event(events, name).time();
    }

    private static Event event(List<Event> events, String name) {
        return events.stream().filter(e -> e.name().equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("no " + name + " event in " + events));
    }

    private static LocalDateTime logTimestamp(String stdout, String marker) {
        for (String line : stdout.split("\n")) {
            if (line.contains(marker)) {
                Matcher matcher = LOG_TIMESTAMP.matcher(line);
                if (matcher.find()) {
                    return LocalDateTime.parse(matcher.group(1), TIMESTAMP);
                }
            }
        }
        throw new AssertionError("no log line containing '" + marker + "' in:\n" + stdout);
    }
}
