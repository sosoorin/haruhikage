package dev.haruhikage.spring;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationPreparedEvent;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.server.WebServer;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.boot.web.server.servlet.context.ServletWebServerInitializedEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.core.env.ConfigurableEnvironment;

import java.net.URI;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * Verifies that the desktop event listener reacts only to the context this run started:
 * Spring propagates other contexts' events (a management context on a different port, a
 * child context closing) to this listener, and it must ignore them; the run's own context
 * keeps working even when it itself has a parent (for example a Spring Cloud bootstrap
 * context), which identity comparison handles and {@code getParent() == null} does not.
 */
@ExtendWith(MockitoExtension.class)
class ForwardingListenerGuardTest {

    @Mock
    SpringApplication springApplication;
    @Mock
    ServletWebServerApplicationContext runContext;
    @Mock
    ServletWebServerApplicationContext otherContext;
    @Mock
    ApplicationContext parentContext;
    @Mock
    ConfigurableEnvironment environment;
    @Mock
    WebServer webServer;

    @Test
    void theRunContextKeepsWorkingEvenWhenItHasAParent() {
        lenient().when(runContext.getParent()).thenReturn(parentContext);
        when(runContext.getEnvironment()).thenReturn(environment);
        when(webServer.getPort()).thenReturn(8080);
        RecordingListener listener = new RecordingListener();
        DesktopSpringConfigurer.ForwardingListener forwarding =
                new DesktopSpringConfigurer.ForwardingListener(listener);

        forwarding.onApplicationEvent(new ApplicationPreparedEvent(springApplication, new String[0], runContext));
        forwarding.onApplicationEvent(new ServletWebServerInitializedEvent(webServer, runContext));

        assertThat(listener.url).hasToString("http://127.0.0.1:8080/");
        assertThat(listener.readyCount).hasValue(0);
        assertThat(listener.closedCount).hasValue(0);
    }

    @Test
    void eventsFromOtherContextsAreIgnored() {
        RecordingListener listener = new RecordingListener();
        DesktopSpringConfigurer.ForwardingListener forwarding =
                new DesktopSpringConfigurer.ForwardingListener(listener);

        forwarding.onApplicationEvent(new ApplicationPreparedEvent(springApplication, new String[0], runContext));
        forwarding.onApplicationEvent(new ServletWebServerInitializedEvent(webServer, otherContext));
        forwarding.onApplicationEvent(new ContextClosedEvent(otherContext));

        assertThat(listener.url).isNull();
        assertThat(listener.readyCount).hasValue(0);
        assertThat(listener.closedCount).hasValue(0);
    }

    @Test
    void readyAndCloseFromTheRunContextAreForwarded() {
        RecordingListener listener = new RecordingListener();
        DesktopSpringConfigurer.ForwardingListener forwarding =
                new DesktopSpringConfigurer.ForwardingListener(listener);

        forwarding.onApplicationEvent(new ApplicationPreparedEvent(springApplication, new String[0], runContext));
        forwarding.onApplicationEvent(new ApplicationReadyEvent(springApplication, new String[0], runContext, Duration.ZERO));
        forwarding.onApplicationEvent(new ContextClosedEvent(runContext));

        assertThat(listener.readyCount).hasValue(1);
        assertThat(listener.closedCount).hasValue(1);
        assertThat(listener.url).isNull();
    }

    @Test
    void eventsBeforeThePreparedEventAreIgnored() {
        RecordingListener listener = new RecordingListener();
        DesktopSpringConfigurer.ForwardingListener forwarding =
                new DesktopSpringConfigurer.ForwardingListener(listener);

        forwarding.onApplicationEvent(new ServletWebServerInitializedEvent(webServer, runContext));
        forwarding.onApplicationEvent(new ContextClosedEvent(runContext));

        assertThat(listener.url).isNull();
        assertThat(listener.readyCount).hasValue(0);
        assertThat(listener.closedCount).hasValue(0);
    }

    private static final class RecordingListener implements DesktopAppListener {

        private URI url;
        private final AtomicInteger readyCount = new AtomicInteger();
        private final AtomicInteger closedCount = new AtomicInteger();

        @Override
        public void webAppUrlResolved(URI url) {
            this.url = url;
        }

        @Override
        public void applicationReady(ConfigurableApplicationContext context) {
            readyCount.incrementAndGet();
        }

        @Override
        public void contextClosed() {
            closedCount.incrementAndGet();
        }
    }
}
