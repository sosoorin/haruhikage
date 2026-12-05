package dev.haruhikage.spring;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DesktopWebUrlsTest {

    @Test
    void theDefaultAddressAndAnEphemeralPortYieldALocalhostHttpUrl() {
        assertThat(DesktopSpringConfigurer.webAppUrl(false, null, 8080, null))
                .hasToString("http://127.0.0.1:8080/");
    }

    @Test
    void sslSwitchesTheProtocol() {
        assertThat(DesktopSpringConfigurer.webAppUrl(true, "127.0.0.1", 8443, ""))
                .hasToString("https://127.0.0.1:8443/");
    }

    @Test
    void wildcardAndBlankAddressesBecomeLoopback() {
        assertThat(DesktopSpringConfigurer.webAppUrl(false, "0.0.0.0", 80, null)).hasToString("http://127.0.0.1:80/");
        assertThat(DesktopSpringConfigurer.webAppUrl(false, "::", 80, null)).hasToString("http://127.0.0.1:80/");
        assertThat(DesktopSpringConfigurer.webAppUrl(false, "", 80, null)).hasToString("http://127.0.0.1:80/");
        assertThat(DesktopSpringConfigurer.webAppUrl(false, "   ", 80, null)).hasToString("http://127.0.0.1:80/");
    }

    @Test
    void aSpecificAddressIsKept() {
        assertThat(DesktopSpringConfigurer.webAppUrl(false, "localhost", 9000, null))
                .hasToString("http://localhost:9000/");
        assertThat(DesktopSpringConfigurer.webAppUrl(false, "192.168.1.5", 9000, null))
                .hasToString("http://192.168.1.5:9000/");
        assertThat(DesktopSpringConfigurer.webAppUrl(false, "::1", 9000, null))
                .hasToString("http://[::1]:9000/");
    }

    @Test
    void theContextPathCarriesALeadingAndTrailingSlash() {
        assertThat(DesktopSpringConfigurer.webAppUrl(false, null, 8080, null)).hasToString("http://127.0.0.1:8080/");
        assertThat(DesktopSpringConfigurer.webAppUrl(false, null, 8080, "")).hasToString("http://127.0.0.1:8080/");
        assertThat(DesktopSpringConfigurer.webAppUrl(false, null, 8080, "app"))
                .hasToString("http://127.0.0.1:8080/app/");
        assertThat(DesktopSpringConfigurer.webAppUrl(false, null, 8080, "/app"))
                .hasToString("http://127.0.0.1:8080/app/");
        assertThat(DesktopSpringConfigurer.webAppUrl(false, null, 8080, "/app/"))
                .hasToString("http://127.0.0.1:8080/app/");
        assertThat(DesktopSpringConfigurer.webAppUrl(false, null, 8080, "/"))
                .hasToString("http://127.0.0.1:8080/");
    }

    @Test
    void anUnusableAddressIsRejected() {
        assertThatThrownBy(() -> DesktopSpringConfigurer.webAppUrl(false, "a b", 8080, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
