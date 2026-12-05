package dev.haruhikage.spring;

import dev.haruhikage.testapp.fallback.FallbackTestApp;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the fallback path of {@code HaruSpring.run} in a fresh child JVM with
 * {@code -Dharuhikage.headless=true}: it behaves like {@code SpringApplication.run}, never
 * opens a window, applies no desktop defaults, and returns the running context.
 *
 * <p>The child JVM is required because the core's platform selection happens once per JVM:
 * setting the system property inside the test JVM would race other tests' first use of the
 * core API.</p>
 */
class HaruSpringFallbackTest {

    @Test
    void headlessRunBehavesLikeSpringApplicationRun() throws Exception {
        Path stdout = Files.createTempFile("haru-fallback-stdout-", ".log");
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("-Dharuhikage.headless=true");
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add(FallbackChildMain.class.getName());
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectOutput(stdout.toFile());
        builder.redirectError(ProcessBuilder.Redirect.INHERIT);
        Process process = builder.start();

        assertThat(process.waitFor(60, TimeUnit.SECONDS))
                .as("the fallback child finished in time").isTrue();
        String out = Files.readString(stdout, StandardCharsets.UTF_8);

        assertThat(process.exitValue())
                .as("child output:\n%s", out)
                .isZero();
        assertThat(out).contains("EVIDENCE fallback=ok");
        assertThat(out)
                .contains("EVIDENCE running=true", "EVIDENCE address-unmodified=true",
                        "EVIDENCE port-unmodified=true", "EVIDENCE endpoint=200");
    }

    /** Child entry point: runs the fallback and prints its evidence. */
    public static final class FallbackChildMain {

        public static void main(String[] args) throws Exception {
            ConfigurableApplicationContext context = HaruSpring.run(FallbackTestApp.class, new String[0]);
            System.out.println("EVIDENCE running=" + context.isActive());
            var environment = context.getEnvironment();
            System.out.println("EVIDENCE address-unmodified=" + (environment.getProperty("server.address") == null));
            System.out.println("EVIDENCE port-unmodified=" + (environment.getProperty("server.port") == null));
            var webServer = org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext.class
                    .cast(context).getWebServer();
            URI url = URI.create("http://localhost:" + webServer.getPort() + "/");
            HttpResponse<Void> response = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(url).GET().build(), HttpResponse.BodyHandlers.discarding());
            System.out.println("EVIDENCE endpoint=" + response.statusCode());
            boolean ok = context.isActive()
                    && environment.getProperty("server.address") == null
                    && environment.getProperty("server.port") == null
                    && response.statusCode() == 200;
            context.close();
            System.out.println("EVIDENCE fallback=" + (ok ? "ok" : "failed"));
            System.exit(ok ? 0 : 2);
        }
    }
}
