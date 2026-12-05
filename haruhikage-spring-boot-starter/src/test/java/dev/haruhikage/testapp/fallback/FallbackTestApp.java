package dev.haruhikage.testapp.fallback;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.web.server.ConfigurableWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Minimal web app for the headless fallback child JVM. The test port comes from
 * {@code haruhikage.test.fallback-port} (a property outside {@code server.*}) so the
 * fallback path still leaves {@code server.address} and {@code server.port} untouched,
 * while the child never competes for the default port 8080.
 */
@SpringBootApplication
public class FallbackTestApp {

    @Bean
    WebServerFactoryCustomizer<ConfigurableWebServerFactory> fallbackTestPortCustomizer(
            @Value("${haruhikage.test.fallback-port:0}") int port) {
        return factory -> factory.setPort(port);
    }

    @RestController
    static class FallbackProbeController {

        @GetMapping("/")
        String index() {
            return "ok";
        }
    }
}
