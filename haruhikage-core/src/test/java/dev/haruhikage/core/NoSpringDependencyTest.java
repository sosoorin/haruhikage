package dev.haruhikage.core;

import org.junit.jupiter.api.Test;

import java.net.URL;
import java.util.Enumeration;

import static org.assertj.core.api.Assertions.assertThat;

class NoSpringDependencyTest {

    @Test
    void theTestClasspathHasNoSpringApplicationContext() throws Exception {
        Enumeration<URL> hits = getClass().getClassLoader()
                .getResources("org/springframework/context/ApplicationContext.class");
        assertThat(hits.hasMoreElements())
                .as("org.springframework.context.ApplicationContext must not be on the haruhikage-core test classpath")
                .isFalse();
    }
}
