package dev.haruhikage.core;

import com.sun.net.httpserver.HttpServer;
import dev.haruhikage.core.internal.mac.MacBackend;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Child process entry point for the GUI smoke tests. One process runs one scenario and
 * communicates its evidence over stdout; the exit code reports overall success.
 */
final class GuiChildMain {

    private static final ConcurrentLinkedQueue<String> SERVER_REQUESTS = new ConcurrentLinkedQueue<>();
    private static final CountDownLatch SERVER_HIT = new CountDownLatch(1);
    private static final AtomicReference<String> PERSISTENCE_READBACK = new AtomicReference<>();
    private static final CountDownLatch PERSISTENCE_DONE = new CountDownLatch(1);
    private static final ConcurrentLinkedQueue<String> EXTERNAL_OPENED = new ConcurrentLinkedQueue<>();

    private static Window window;

    private GuiChildMain() {}

    public static void main(String[] args) throws Exception {
        String mode = args[0];
        if (mode.equals("missing-flag")) {
            // The point of this mode is the uncaught IllegalStateException from Haru.app();
            // the JVM must exit non-zero and mention -XstartOnFirstThread.
            Haru.app();
            System.out.println("EVIDENCE no-exception=unexpected");
            System.exit(3);
        }
        int port = Integer.parseInt(args[1]);
        runScenario(mode, port);
    }

    private static void runScenario(String mode, int port) throws Exception {
        HttpServer server = startServer(mode, port);
        MacBackend mac = (MacBackend) CoreRuntime.global().backend();
        if (mode.equals("external-links")) {
            mac.setExternalUrlOpenerForTesting(url -> {
                EXTERNAL_OPENED.add(url);
                System.out.println("EVIDENCE external=" + url);
            });
        }
        List<String> exitHooks = new java.util.concurrent.CopyOnWriteArrayList<>();
        Haru.app().onExit(() -> {
            exitHooks.add("hook");
            System.out.println("EVIDENCE exit-hook=" + exitHooks.size());
        });
        Haru.app().whenReady(() -> {
            window = Haru.newWindow(WindowOptions.builder()
                    .title("haru-gui-" + mode)
                    .size(800, 600)
                    .url("http://127.0.0.1:" + port + "/")
                    .build());
        });

        Thread watcher = new Thread(() -> {
            try {
                boolean completed = switch (mode) {
                    case "load" -> SERVER_HIT.await(30, TimeUnit.SECONDS);
                    case "persist-write", "persist-read" -> PERSISTENCE_DONE.await(30, TimeUnit.SECONDS);
                    case "external-links" -> {
                        boolean opened = false;
                        for (int i = 0; i < 60 && !opened; i++) {
                            opened = EXTERNAL_OPENED.contains("https://example.org/");
                            if (!opened) {
                                Thread.sleep(250);
                            }
                        }
                        yield opened;
                    }
                    case "close-quit" -> SERVER_HIT.await(30, TimeUnit.SECONDS) && closeWindow();
                    case "terminate-quit" -> {
                        boolean hit = SERVER_HIT.await(30, TimeUnit.SECONDS);
                        if (!hit) {
                            yield false;
                        }
                        CoreRuntime.global().post(() -> mac.sendTerminateRequestForTesting());
                        yield true;
                    }
                    default -> false;
                };
                if (mode.equals("persist-read") && completed) {
                    String readback = PERSISTENCE_READBACK.get();
                    System.out.println("EVIDENCE readback=" + readback);
                    boolean ok = readback != null && readback.contains("ls=v1") && readback.contains("ck=haruCookie=cv1");
                    System.out.println("EVIDENCE persistence=" + (ok ? "ok" : "MISMATCH"));
                    if (!ok) {
                        System.exit(2);
                    }
                }
                if (mode.equals("load")) {
                    System.out.println("EVIDENCE requests=" + SERVER_REQUESTS);
                }
                if (!completed) {
                    System.out.println("EVIDENCE watcher-timeout=true");
                    System.exit(2);
                }
                if (mode.equals("external-links")) {
                    // The asserted evidence is the cross-origin same-window link. The
                    // gesture-less window.open() reachability depends on WebKit's per-process
                    // popup heuristics, so it is recorded but not asserted here.
                    System.out.println("EVIDENCE new-window-observed="
                            + EXTERNAL_OPENED.contains("https://example.net/blank"));
                }
                if (!mode.equals("terminate-quit")) {
                    closeWindow();
                }
            } catch (Throwable t) {
                t.printStackTrace();
                System.exit(2);
            }
        }, "gui-child-watcher");
        watcher.setDaemon(true);
        watcher.start();

        int code = 0;
        try {
            Haru.app().run();
            System.out.println("EVIDENCE run-returned=true");
            System.out.println("EVIDENCE arena-closed=" + mac.isAppArenaClosedForTesting());
            System.out.println("EVIDENCE exit-hook-count=" + exitHooks.size());
            if (!mac.isAppArenaClosedForTesting() || exitHooks.size() != 1) {
                code = 2;
            }
        } catch (Throwable t) {
            t.printStackTrace();
            code = 1;
        } finally {
            server.stop(0);
        }
        System.exit(code);
    }

    private static final java.util.concurrent.atomic.AtomicBoolean WINDOW_CLOSED =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    private static boolean closeWindow() {
        if (WINDOW_CLOSED.compareAndSet(false, true)) {
            CoreRuntime.global().post(() -> window.close());
        }
        return true;
    }

    private static HttpServer startServer(String mode, int port) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getQuery();
            SERVER_REQUESTS.add(path + (query == null ? "" : "?" + query));
            SERVER_HIT.countDown();
            byte[] body;
            // The window's initial URL is "/", so the scenario page is served there;
            // the /write-confirm and /read-back endpoints carry the page's evidence.
            switch (path) {
                case "/" -> body = switch (mode) {
                    case "persist-write" -> ("<html><head><title>persistence</title></head><body><script>"
                            + "localStorage.setItem('haru-test','v1');"
                            + "document.cookie='haruCookie=cv1; max-age=3600';"
                            + "fetch('/write-confirm?ls=' + encodeURIComponent(localStorage.getItem('haru-test'))"
                            + " + '&ck=' + encodeURIComponent(document.cookie));"
                            + "</script></body></html>").getBytes(StandardCharsets.UTF_8);
                    case "persist-read" -> ("<html><head><title>persistence</title></head><body><script>"
                            + "fetch('/read-back?ls=' + encodeURIComponent(localStorage.getItem('haru-test'))"
                            + " + '&ck=' + encodeURIComponent(document.cookie));"
                            + "</script></body></html>").getBytes(StandardCharsets.UTF_8);
                    case "external-links" -> ("<html><head><title>external</title></head><body>"
                            + "<a href='https://example.org/'>same-window cross-origin</a>"
                            + "<script>location.href='https://example.org/';</script>"
                            // WebKit suppresses gesture-less window.open() calls intermittently
                            // and throttles pages that hammer it, so retry slowly.
                            + "<script>var tries = 0;"
                            + "var t = setInterval(function () {"
                            + "  tries++; window.open('https://example.net/blank', '_blank', 'width=200,height=150');"
                            + "  if (tries >= 10) clearInterval(t);"
                            + "}, 2000);</script>"
                            + "</body></html>").getBytes(StandardCharsets.UTF_8);
                    default -> "<html><head><title>haru-gui-ok</title></head><body>haruhikage gui smoke</body></html>"
                            .getBytes(StandardCharsets.UTF_8);
                };
                default -> body = "<html><head><title>haru-gui-ok</title></head><body>haruhikage gui smoke</body></html>"
                        .getBytes(StandardCharsets.UTF_8);
            }
            if (query != null && (path.equals("/write-confirm") || path.equals("/read-back"))) {
                PERSISTENCE_READBACK.set(query);
                PERSISTENCE_DONE.countDown();
            }
            exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        return server;
    }
}
