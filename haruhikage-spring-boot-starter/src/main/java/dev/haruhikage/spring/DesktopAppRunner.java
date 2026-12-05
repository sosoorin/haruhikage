package dev.haruhikage.spring;

import dev.haruhikage.core.WindowOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.URI;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * The real-path orchestration: it opens the placeholder window before Spring starts,
 * boots {@link SpringApplication} on a background virtual thread, loads the computed web
 * address once the server is initialized, and turns window closes, terminate requests,
 * context closes and startup failures into one deterministic exit sequence.
 *
 * <p>Exit codes: {@code 0} when the exit was initiated by the window or a terminate
 * request (including a window closed while Spring was still starting), {@code 1} when the
 * exit was initiated by a startup failure or the absence of a servlet web server. The end
 * flow runs once; whichever cause initiates it first decides the exit code.</p>
 */
final class DesktopAppRunner implements DesktopAppListener {

    private static final Logger LOG = LoggerFactory.getLogger(DesktopAppRunner.class);

    private final DesktopShell shell;
    private final AtomicBoolean finishing = new AtomicBoolean();
    private final AtomicBoolean shellExitStarted = new AtomicBoolean();
    private volatile boolean webUrlResolved;
    private volatile boolean contextStarted;
    private volatile int exitCode;
    private volatile ConfigurableApplicationContext context;

    DesktopAppRunner(DesktopShell shell) {
        this.shell = Objects.requireNonNull(shell, "shell");
    }

    /** Runs the desktop lifecycle on the UI main thread and returns the exit code; the
     * production entry point feeds it to {@code System.exit}. */
    int runBlocking(Class<?> source, String[] args, Consumer<WindowOptions.Builder> customizer) {
        shell.prepareAppObject();
        shell.onExit(this::closeContextFromShellExit);
        shell.openWindow(customizer);

        SpringApplication application = new SpringApplication(source);
        new DesktopSpringConfigurer().configure(application, this);
        Thread springThread = Thread.ofVirtual().name("haruhikage-spring")
                .unstarted(() -> startSpring(application, args));
        LOG.info("haruhikage: launching SpringApplication on thread '{}' (virtual: {})",
                springThread.getName(), springThread.isVirtual());
        springThread.start();

        shell.runEventLoop();
        return exitCode;
    }

    private void startSpring(SpringApplication application, String[] args) {
        try {
            context = application.run(args);
            contextStarted = true;
        } catch (Throwable t) {
            onSpringStartupFailed(t);
        }
    }

    private void onSpringStartupFailed(Throwable t) {
        // Spring Boot has already reported the failure with the original stack trace.
        if (!shellExitStarted.get()) {
            LOG.error("haruhikage: SpringApplication startup failed; ending the application");
            finishWith(1);
        }
    }

    /** The exit hook: runs once on the UI main thread, initiated by the shell's exit
     * sequence (last window closed or terminate request). */
    private void closeContextFromShellExit() {
        shellExitStarted.set(true);
        ConfigurableApplicationContext current = context;
        if (current != null) {
            current.close();
        }
    }

    @Override
    public void webAppUrlResolved(URI url) {
        LOG.info("haruhikage: web application ready at {}", url);
        webUrlResolved = true;
        shell.load(url.toString());
    }

    @Override
    public void applicationReady(ConfigurableApplicationContext readyContext) {
        context = readyContext;
        if (webUrlResolved) {
            return;
        }
        LOG.error("haruhikage: HaruSpring requires a web application, but no servlet web "
                + "server was initialized (check spring.main.web-application-type)");
        readyContext.close();
        finishWith(1);
    }

    @Override
    public void contextClosed() {
        if (shellExitStarted.get() || !contextStarted) {
            // Our own hook-initiated close, or the internal close of a failed startup.
            return;
        }
        finishWith(0);
    }

    /** Runs once: remember the exit code and close the window, which ends the core's
     * event loop and then the process. */
    private void finishWith(int code) {
        if (finishing.compareAndSet(false, true)) {
            exitCode = code;
            shell.closeWindow();
        }
    }

    /** The fully started context; test support for the orchestration tests. */
    ConfigurableApplicationContext contextForTesting() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (!contextStarted) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("SpringApplication startup did not complete in time");
            }
            Thread.sleep(10);
        }
        return context;
    }
}
