package dev.haruhikage.testapp.orchestration;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The minimal web application the orchestration tests run on a fake shell. It records its
 * progress into {@link #TIMELINE}; test properties control the startup delay and the
 * forced startup failure. The package is a sibling of {@code dev.haruhikage.spring} so no
 * test application's component scan picks up another's beans.
 */
@SpringBootApplication
public class OrchestrationTestApp {

    public static final List<String> TIMELINE = new CopyOnWriteArrayList<>();

    @RestController
    static class OrchestrationProbeController {

        @GetMapping("/")
        String index() {
            TIMELINE.add("app:page-requested");
            return "ok";
        }
    }

    @Component
    static class OrchestrationStartupProbe {

        OrchestrationStartupProbe(Environment environment) throws InterruptedException {
            long delay = environment.getProperty("test.startup-delay-ms", Long.class, 0L);
            TIMELINE.add("app:spring-thread " + Thread.currentThread().getName()
                    + " virtual=" + Thread.currentThread().isVirtual());
            if (delay > 0) {
                Thread.sleep(delay);
            }
            if (environment.getProperty("test.fail-startup", Boolean.class, false)) {
                throw new IllegalStateException("boom-test-startup-failure");
            }
        }
    }

    @Bean
    ApplicationListener<ApplicationReadyEvent> readyListener() {
        return event -> TIMELINE.add("app:context-ready");
    }

    @Bean
    ApplicationListener<ContextClosedEvent> closedListener() {
        return event -> TIMELINE.add("app:context-closed");
    }
}
