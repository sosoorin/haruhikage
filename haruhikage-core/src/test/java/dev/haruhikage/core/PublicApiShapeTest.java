package dev.haruhikage.core;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PublicApiShapeTest {

    private static final Set<String> EXPECTED_PUBLIC_TYPES =
            Set.of("dev.haruhikage.core.Haru", "dev.haruhikage.core.HaruApp",
                    "dev.haruhikage.core.WindowOptions", "dev.haruhikage.core.Window");

    @Test
    void thePublicPackageContainsExactlyTheFourDocumentedTypes() throws Exception {
        List<Class<?>> publicTypes = publicMainClasses();
        Set<String> topLevel = new TreeSet<>();
        Set<String> nested = new TreeSet<>();
        for (Class<?> type : publicTypes) {
            if (type.isMemberClass() || type.isLocalClass() || type.isAnonymousClass()) {
                nested.add(type.getName());
            } else {
                topLevel.add(type.getName());
            }
        }
        assertThat(topLevel).as("top-level public types").isEqualTo(EXPECTED_PUBLIC_TYPES);
        assertThat(nested).as("public nested types")
                .containsExactly("dev.haruhikage.core.WindowOptions$Builder");
    }

    @Test
    void publicSignaturesExposeNoJavaLangForeignTypes() throws Exception {
        List<Class<?>> types = publicMainClasses();
        assertThat(types).extracting(Class::getName).containsAll(EXPECTED_PUBLIC_TYPES);
        for (Class<?> type : types) {
            for (Method method : type.getDeclaredMethods()) {
                if (!isPublic(method.getModifiers())) {
                    continue;
                }
                assertThat(method.getReturnType().getName())
                        .as("%s.%s return type", type.getSimpleName(), method.getName())
                        .doesNotStartWith("java.lang.foreign");
                for (Class<?> parameter : method.getParameterTypes()) {
                    assertThat(parameter.getName())
                            .as("%s.%s parameter", type.getSimpleName(), method.getName())
                            .doesNotStartWith("java.lang.foreign");
                }
            }
            for (Field field : type.getDeclaredFields()) {
                if (!isPublic(field.getModifiers())) {
                    continue;
                }
                assertThat(field.getType().getName())
                        .as("%s.%s field type", type.getSimpleName(), field.getName())
                        .doesNotStartWith("java.lang.foreign");
            }
        }
    }

    private static boolean isPublic(int modifiers) {
        return java.lang.reflect.Modifier.isPublic(modifiers);
    }

    /** Lists the public classes of dev.haruhikage.core that live in the main sources. */
    private static List<Class<?>> publicMainClasses()
            throws IOException, ClassNotFoundException, java.net.URISyntaxException {
        ClassLoader loader = PublicApiShapeTest.class.getClassLoader();
        URL mainRoot = Haru.class.getProtectionDomain().getCodeSource().getLocation();
        List<Class<?>> result = new ArrayList<>();
        Enumeration<URL> roots = loader.getResources("dev/haruhikage/core");
        while (roots.hasMoreElements()) {
            URL root = roots.nextElement();
            if (!"file".equals(root.getProtocol())) {
                continue;
            }
            try (Stream<Path> files = Files.list(Path.of(root.toURI()))) {
                for (Path file : files.collect(java.util.stream.Collectors.toList())) {
                    String name = file.getFileName().toString();
                    if (!name.endsWith(".class") || name.contains("package-info")) {
                        continue;
                    }
                    String binaryName = "dev.haruhikage.core."
                            + name.substring(0, name.length() - ".class".length());
                    Class<?> type = Class.forName(binaryName, false, loader);
                    URL codeSource = type.getProtectionDomain().getCodeSource() == null
                            ? null : type.getProtectionDomain().getCodeSource().getLocation();
                    if (!mainRoot.equals(codeSource)) {
                        continue; // a test class that happens to share the package
                    }
                    if (java.lang.reflect.Modifier.isPublic(type.getModifiers())) {
                        result.add(type);
                    }
                }
            }
        }
        return result;
    }
}
