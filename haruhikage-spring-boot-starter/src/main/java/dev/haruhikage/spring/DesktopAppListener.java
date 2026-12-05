package dev.haruhikage.spring;

import org.springframework.context.ConfigurableApplicationContext;

import java.net.URI;

/**
 * The events the desktop spring configuration reports to the orchestration logic. All
 * methods run on Spring threads.
 */
interface DesktopAppListener {

    /** The servlet web server is initialized; {@code url} is the address the window should load. */
    void webAppUrlResolved(URI url);

    /** The application is ready; the orchestration fails the run when no web server was seen. */
    void applicationReady(ConfigurableApplicationContext context);

    /** The context was closed by someone other than the shell's exit hook. */
    void contextClosed();
}
