package dev.haruhikage.spring;

import dev.haruhikage.core.WindowOptions;
import org.springframework.boot.SpringApplication;

import java.util.Objects;
import java.util.function.Consumer;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Entry point that fuses a Spring Boot web application with the Haruhikage desktop
 * shell:
 *
 * <pre>{@code
 * public static void main(String[] args) {
 *     HaruSpring.run(MyApplication.class, args);
 * }
 * }</pre>
 *
 * <p>Run the process with {@code -XstartOnFirstThread --enable-native-access=ALL-UNNAMED}
 * on macOS. The native window with blank placeholder content opens before Spring starts;
 * the {@link SpringApplication} then boots on a background virtual thread. Once the
 * servlet web server is initialized, the window loads {@code http(s)://host:port/context-path}
 * computed from the {@code WebServerInitializedEvent}.</p>
 *
 * <p>Defaults applied at the lowest property precedence: {@code server.address=127.0.0.1}
 * and {@code server.port=0} (ephemeral port on localhost). Any value the application
 * configures through a higher-precedence source wins. Closing the last window (or a
 * terminate request) closes the {@code ConfigurableApplicationContext} deterministically
 * and ends the process with exit code {@code 0}; a startup failure or an application
 * without a servlet web server ends it with exit code {@code 1}.</p>
 *
 * <p>On platforms without a native shell (non-macOS, or {@code haruhikage.headless=true})
 * {@link #run} behaves exactly like {@link SpringApplication#run(Class, String...)}: no
 * window is created, no defaults are applied, no extra thread is started, and the running
 * context is returned to the caller.</p>
 */
public final class HaruSpring {

    private HaruSpring() {}

    public static ConfigurableApplicationContext run(Class<?> source, String[] args) {
        return run(source, args, builder -> {});
    }

    /**
     * Runs {@code source} as a desktop application. The customizer receives the window
     * options builder before the placeholder window opens, so an application can adjust
     * the title and the initial size.
     *
     * @return the running context on the fallback path; the real desktop path blocks on
     *         the UI main thread until the application exits and then ends the process,
     *         so it never returns
     */
    public static ConfigurableApplicationContext run(Class<?> source, String[] args,
            Consumer<WindowOptions.Builder> customizer) {

        return run(source, args, customizer, new CoreDesktopShell());
    }

    /** The shell entry the GUI smoke test child uses to hold the shell of its own run. */
    static ConfigurableApplicationContext run(Class<?> source, String[] args,
            Consumer<WindowOptions.Builder> customizer, DesktopShell shell) {

        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(customizer, "customizer");
        Objects.requireNonNull(shell, "shell");
        String[] safeArgs = args == null ? new String[0] : args.clone();

        if (!shell.isNativeAvailable()) {
            return new SpringApplication(source).run(safeArgs);
        }
        int exitCode = new DesktopAppRunner(shell).runBlocking(source, safeArgs, customizer);
        System.exit(exitCode);
        throw new AssertionError("unreachable: System.exit just ended the process");
    }
}
