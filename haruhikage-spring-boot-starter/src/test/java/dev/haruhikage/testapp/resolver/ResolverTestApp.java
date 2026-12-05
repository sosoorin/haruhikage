package dev.haruhikage.testapp.resolver;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Minimal web app for {@code DesktopSpringConfigurerTest}. */
@SpringBootApplication
public class ResolverTestApp {

    @RestController
    static class ResolverProbeController {

        @GetMapping("/")
        String index() {
            return "ok";
        }
    }
}
