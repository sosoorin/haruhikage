package dev.haruhikage.spring;

import dev.haruhikage.testapp.resolver.ResolverTestApp;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Starts a real embedded servlet server with the desktop spring configuration applied, no
 * shell involved. Covers the three server-property cases of the acceptance criteria.
 */
class DesktopSpringConfigurerTest {

    private final AtomicReference<URI> resolvedUrl = new AtomicReference<>();

    private ConfigurableApplicationContext start(String... args) {
        SpringApplication application = new SpringApplication(ResolverTestApp.class);
        new DesktopSpringConfigurer().configure(application, new DesktopAppListener() {
            @Override
            public void webAppUrlResolved(URI url) {
                resolvedUrl.set(url);
            }

            @Override
            public void applicationReady(ConfigurableApplicationContext context) {
                // not orchestrated here
            }

            @Override
            public void contextClosed() {
                // not orchestrated here
            }
        });
        return application.run(args);
    }

    @Test
    void withoutConfigurationTheServerListensOnLoopbackWithAnEphemeralPort() throws Exception {
        try (ConfigurableApplicationContext context = start()) {
            assertThat(context.getEnvironment().getProperty("server.address")).isEqualTo("127.0.0.1");
            assertThat(context.getEnvironment().getProperty("server.port", Integer.class)).isZero();

            URI url = resolvedUrl.get();
            assertThat(url).isNotNull();
            assertThat(url.getHost()).isEqualTo("127.0.0.1");
            assertThat(url.getPort()).isPositive();
            assertThat(url.getPath()).isEqualTo("/");
            assertThat(httpStatus(url)).isEqualTo(200);
        }
    }

    @Test
    void anExplicitPortIsKept() throws Exception {
        int port = freePort();
        try (ConfigurableApplicationContext context = start("--server.port=" + port)) {
            assertThat(context.getEnvironment().getProperty("server.port", Integer.class)).isEqualTo(port);
            assertThat(context.getEnvironment().getProperty("server.address")).isEqualTo("127.0.0.1");

            URI url = resolvedUrl.get();
            assertThat(url.getPort()).isEqualTo(port);
            assertThat(httpStatus(url)).isEqualTo(200);
        }
    }

    @Test
    void anExplicitAddressIsKept() throws Exception {
        try (ConfigurableApplicationContext context = start("--server.address=localhost")) {
            assertThat(context.getEnvironment().getProperty("server.address")).isEqualTo("localhost");

            URI url = resolvedUrl.get();
            assertThat(url.getHost()).isEqualTo("localhost");
            assertThat(url.getPort()).isPositive();
            assertThat(httpStatus(url)).isEqualTo(200);
        }
    }

    private static int httpStatus(URI url) throws Exception {
        HttpResponse<Void> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(url).GET().build(),
                HttpResponse.BodyHandlers.discarding());
        return response.statusCode();
    }

    private static int freePort() throws Exception {
        try (var socket = new java.net.ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
