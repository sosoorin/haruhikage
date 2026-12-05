package dev.haruhikage.spring;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationPreparedEvent;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.server.servlet.context.ServletWebServerInitializedEvent;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.core.env.Environment;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The desktop spring configuration: it attaches the desktop defaults and the web-server
 * readiness listener to a {@link SpringApplication}. It depends on nothing from the shell,
 * so it can be exercised headless with a real embedded server.
 *
 * <p>Not an auto-configuration class: {@code HaruSpring.run} is the only entry point, and
 * the configuration is applied explicitly to the application instance.</p>
 */
final class DesktopSpringConfigurer {

    /** Applied at the lowest precedence; any application-configured value wins. */
    static final String DEFAULT_ADDRESS = "127.0.0.1";
    static final int DEFAULT_PORT = 0;

    void configure(SpringApplication application, DesktopAppListener listener) {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("server.address", DEFAULT_ADDRESS);
        defaults.put("server.port", DEFAULT_PORT);
        application.setDefaultProperties(defaults);
        application.addListeners(new ForwardingListener(listener));
    }

    /**
     * The address the window loads, as a pure function of the resolved server settings:
     * protocol from SSL, host from the bound address (wildcard and unset become
     * {@code 127.0.0.1}), the actual port from the web server event, and the servlet
     * context path with a leading and trailing slash.
     */
    static URI webAppUrl(boolean sslEnabled, String boundAddress, int port, String contextPath) {
        String host = normalizeHost(boundAddress);
        String path = normalizeContextPath(contextPath);
        try {
            return new URI(sslEnabled ? "https" : "http", null, host, port, path, null, null);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException(
                    "cannot build the web application address from " + boundAddress + ":" + port + contextPath, e);
        }
    }

    private static String normalizeHost(String boundAddress) {
        if (boundAddress == null || boundAddress.isBlank()
                || boundAddress.equals("0.0.0.0") || boundAddress.equals("::")) {
            return DEFAULT_ADDRESS;
        }
        return boundAddress;
    }

    private static String normalizeContextPath(String contextPath) {
        if (contextPath == null || contextPath.isBlank()) {
            return "/";
        }
        String path = contextPath.startsWith("/") ? contextPath : "/" + contextPath;
        while (path.length() > 1 && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return path.length() == 1 ? "/" : path + "/";
    }

    /**
     * One listener for all desktop-relevant events. It reacts only to the context this
     * run started, remembered from the run's own {@code ApplicationPreparedEvent}: other
     * contexts' server and lifecycle events propagate to ancestor listeners, so a
     * management context on its own port must not steer the window and a child-context
     * close must not end the application; identity comparison keeps the run's own
     * context working even when it itself has a parent (for example a Spring Cloud
     * bootstrap context). The Spring types are referenced only through {@code
     * instanceof}, so a listener bean never needs the event classes before an event
     * actually arrives.
     */
    static final class ForwardingListener implements ApplicationListener<ApplicationEvent> {

        private final DesktopAppListener listener;
        private volatile ConfigurableApplicationContext runContext;

        ForwardingListener(DesktopAppListener listener) {
            this.listener = listener;
        }

        @Override
        public void onApplicationEvent(ApplicationEvent event) {
            if (event instanceof ApplicationPreparedEvent prepared) {
                if (runContext == null) {
                    // The listener only ever receives this run's own prepared event: Boot
                    // dispatches it through the run's initial multicaster, never through
                    // ApplicationContext.publishEvent, so child contexts cannot deliver
                    // one here. The null check only guards against duplicate assignment.
                    runContext = prepared.getApplicationContext();
                }
                return;
            }
            if (runContext == null) {
                return;
            }
            if (event instanceof ServletWebServerInitializedEvent initialized) {
                if (initialized.getApplicationContext() == runContext) {
                    listener.webAppUrlResolved(resolveWebAppUrl(initialized));
                }
            } else if (event instanceof ApplicationReadyEvent ready) {
                if (ready.getApplicationContext() == runContext) {
                    listener.applicationReady(ready.getApplicationContext());
                }
            } else if (event instanceof ContextClosedEvent closed) {
                if (closed.getApplicationContext() == runContext) {
                    listener.contextClosed();
                }
            }
        }
    }

    private static URI resolveWebAppUrl(ServletWebServerInitializedEvent initialized) {
        Environment environment = initialized.getApplicationContext().getEnvironment();
        boolean ssl = Boolean.parseBoolean(environment.getProperty("server.ssl.enabled"));
        String address = environment.getProperty("server.address");
        String contextPath = environment.getProperty("server.servlet.context-path", "");
        return webAppUrl(ssl, address, initialized.getWebServer().getPort(), contextPath);
    }
}
