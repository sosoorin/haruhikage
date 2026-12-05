package dev.haruhikage.spring;

import dev.haruhikage.testapp.gui.GuiTestApp;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Child process entry point of the GUI smoke tests. One process runs one scenario;
 * timestamped JSON event lines on stdout carry the evidence, and the exit code reports
 * overall success. The window close for the {@code normal} scenario is triggered by the
 * child's own watcher, simulating the user closing the window after the page appeared.
 */
public final class GuiChildMain {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
    private static final CountDownLatch PAGE_REQUESTED = new CountDownLatch(1);
    private static final AtomicBoolean WINDOW_CLOSE_SENT = new AtomicBoolean();

    static volatile CoreDesktopShell shell;

    private GuiChildMain() {}

    public static void main(String[] args) throws Exception {
        String mode = args[0];
        List<String> springArgs = new ArrayList<>();
        for (int i = 1; i < args.length; i++) {
            springArgs.add(args[i]);
        }
        springArgs.add("--server.servlet.context-path=/app");
        switch (mode) {
            case "normal" -> springArgs.add("--haruhikage.test.startup-delay-ms=2000");
            case "early-close" -> {
                // close the window as soon as its handle exists; the server is not ready yet
            }
            case "startup-failure" -> springArgs.add("--haruhikage.test.fail-startup=true");
            case "no-web-server" -> springArgs.add("--spring.main.web-application-type=none");
            case "missing-flag" -> {
                // launched without -XstartOnFirstThread; Haru.app() must fail fast
            }
            case "sigterm" -> springArgs.add("--haruhikage.test.startup-delay-ms=2000");
            default -> throw new IllegalArgumentException("unknown mode: " + mode);
        }

        String[] appArgs = springArgs.toArray(new String[0]);
        if (mode.equals("missing-flag")) {
            HaruSpring.run(GuiTestApp.class, appArgs);
            return;
        }

        CoreDesktopShell childShell = new CoreDesktopShell();
        shell = childShell;
        Thread watcher = new Thread(() -> runWatcher(mode), "gui-child-watcher");
        watcher.setDaemon(true);
        watcher.start();
        HaruSpring.run(GuiTestApp.class, appArgs, builder -> {}, childShell);
    }

    private static void runWatcher(String mode) {
        try {
            switch (mode) {
                case "normal" -> {
                    if (!PAGE_REQUESTED.await(30, TimeUnit.SECONDS)) {
                        System.out.println("EVIDENCE watcher-timeout=true");
                        System.exit(2);
                    }
                    Thread.sleep(500);
                    closeWindow();
                }
                case "early-close" -> {
                    long deadline = System.currentTimeMillis() + 30_000;
                    while (shell == null || !shell.windowAvailableForTesting()) {
                        if (System.currentTimeMillis() > deadline) {
                            System.out.println("EVIDENCE watcher-timeout=true");
                            System.exit(2);
                        }
                        Thread.sleep(10);
                    }
                    closeWindow();
                }
                default -> {
                    // startup-failure, no-web-server, sigterm: the runner or the signal ends the app
                }
            }
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(2);
        }
    }

    private static void closeWindow() {
        if (WINDOW_CLOSE_SENT.compareAndSet(false, true)) {
            shell.windowForTesting().close();
            event("window-close-requested");
        }
    }

    // ---- evidence hooks the app under test calls ----

    public static void springThreadStarted(Thread thread) {
        event("spring-thread", "\"thread\":\"" + thread.getName()
                + "\",\"virtual\":" + thread.isVirtual());
    }

    public static void pageRequested() {
        event("page-requested", "\"path\":\"/\"");
        PAGE_REQUESTED.countDown();
    }

    public static void contextReady() {
        event("context-ready");
    }

    public static void contextClosed() {
        event("context-closed");
    }

    static void event(String name) {
        event(name, "");
    }

    static void event(String name, String fields) {
        System.out.println("{\"ts\":\"" + TIMESTAMP.format(LocalDateTime.now())
                + "\",\"event\":\"" + name + "\"" + (fields.isEmpty() ? "" : "," + fields) + "}");
    }
}
