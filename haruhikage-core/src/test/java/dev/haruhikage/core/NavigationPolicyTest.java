package dev.haruhikage.core;

import dev.haruhikage.core.internal.NavigationPolicy;
import dev.haruhikage.core.internal.platform.NavDecision;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class NavigationPolicyTest {

    private static final String INITIAL = "http://127.0.0.1:8080/";

    @Test
    void sameOriginLoads() {
        assertThat(decide("http://127.0.0.1:8080/page")).isEqualTo(NavDecision.LOAD);
        assertThat(decide("http://127.0.0.1:8080/deep/path?query=1")).isEqualTo(NavDecision.LOAD);
    }

    @Test
    void theInitialUrlItselfLoads() {
        assertThat(decide(INITIAL)).isEqualTo(NavDecision.LOAD);
    }

    @Test
    void formSubmitToSameOriginLoads() {
        // A form submission is an ordinary navigation; same origin means load.
        assertThat(decide("http://127.0.0.1:8080/login")).isEqualTo(NavDecision.LOAD);
    }

    @Test
    void differentOriginGoesToTheBrowser() {
        assertThat(decide("https://example.org/")).isEqualTo(NavDecision.OPEN_EXTERNAL);
        assertThat(decide("http://example.org/")).isEqualTo(NavDecision.OPEN_EXTERNAL);
    }

    @Test
    void aDifferentPortIsADifferentOrigin() {
        assertThat(decide("http://127.0.0.1:8081/")).isEqualTo(NavDecision.OPEN_EXTERNAL);
    }

    @Test
    void aDifferentSchemeIsADifferentOrigin() {
        assertThat(decide("https://127.0.0.1:8080/")).isEqualTo(NavDecision.OPEN_EXTERNAL);
    }

    @Test
    void anOmittedPortCountsAsTheDefaultPort() {
        assertThat(NavigationPolicy.decide("http://example.com/", "http://example.com:80/x"))
                .isEqualTo(NavDecision.LOAD);
        assertThat(NavigationPolicy.decide("https://example.com/", "https://example.com/x"))
                .isEqualTo(NavDecision.LOAD);
        assertThat(NavigationPolicy.decide("https://example.com/", "http://example.com/"))
                .isEqualTo(NavDecision.OPEN_EXTERNAL);
    }

    @Test
    void nonHttpSchemesAreDenied() {
        assertThat(decide("file:///etc/hosts")).isEqualTo(NavDecision.DENY);
        assertThat(decide("mailto:someone@example.org")).isEqualTo(NavDecision.DENY);
        assertThat(decide("about:blank")).isEqualTo(NavDecision.DENY);
        assertThat(decide("javascript:void(0)")).isEqualTo(NavDecision.DENY);
    }

    @Test
    void unparsableRequestsAreDenied() {
        assertThat(NavigationPolicy.decide(INITIAL, "")).isEqualTo(NavDecision.DENY);
        assertThat(NavigationPolicy.decide(INITIAL, null)).isEqualTo(NavDecision.DENY);
    }

    @Test
    void aWindowWithoutAnOriginTreatsEveryHttpSNavigationAsCrossOrigin() {
        assertThat(NavigationPolicy.decide(null, "http://127.0.0.1:8080/"))
                .isEqualTo(NavDecision.OPEN_EXTERNAL);
        assertThat(NavigationPolicy.decide(null, "https://example.org/"))
                .isEqualTo(NavDecision.OPEN_EXTERNAL);
        assertThat(NavigationPolicy.decide(null, "file:///etc/hosts")).isEqualTo(NavDecision.DENY);
    }

    private NavDecision decide(String requested) {
        return NavigationPolicy.decide(INITIAL, requested);
    }
}
