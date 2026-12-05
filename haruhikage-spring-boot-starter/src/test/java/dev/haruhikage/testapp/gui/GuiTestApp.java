package dev.haruhikage.testapp.gui;

import dev.haruhikage.spring.GuiChildMain;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The application under test for the GUI smoke tests: a minimal Spring Boot web app whose
 * main entry is {@code HaruSpring.run}. Test properties on the command line control the
 * startup delay and the forced startup failure; the context path comes from the child's
 * arguments.
 */
@SpringBootApplication
public class GuiTestApp {

    @RestController
    static class GuiProbeController {

        @GetMapping("/")
        String index() {
            GuiChildMain.pageRequested();
            return "haruhikage gui smoke";
        }
    }

    @Component
    static class GuiStartupProbe {

        GuiStartupProbe(Environment environment) throws InterruptedException {
            GuiChildMain.springThreadStarted(Thread.currentThread());
            long delay = environment.getProperty("haruhikage.test.startup-delay-ms", Long.class, 0L);
            if (delay > 0) {
                Thread.sleep(delay);
            }
            if (environment.getProperty("haruhikage.test.fail-startup", Boolean.class, false)) {
                throw new IllegalStateException("haruhikage-gui-startup-failure");
            }
        }
    }

    @Bean
    ApplicationListener<ApplicationReadyEvent> readyListener() {
        return event -> GuiChildMain.contextReady();
    }

    @Bean
    ApplicationListener<ContextClosedEvent> closedListener() {
        return event -> GuiChildMain.contextClosed();
    }
}
