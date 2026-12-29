package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.MutantCoverage;
import io.quarkiverse.mutationtesting.runtime.MutationReport;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkus.test.QuarkusExtensionTest;

public class SwitchableMethodBodyTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClass(MethodBodySampleBean.class))
            .overrideConfigKey("quarkus.mutation-testing.mutators.method-body", "true")
            .overrideConfigKey("quarkus.mutation-testing.enabled", "true");

    @Inject
    MethodBodySampleBean bean;

    @AfterEach
    void reset() {
        System.clearProperty(ActiveMutant.PROPERTY);
        System.clearProperty(MutantCoverage.FILE_PROPERTY);
        System.clearProperty(MutantCoverage.CURRENT_TEST_PROPERTY);
        bean.reset();
    }

    @Test
    void replacesMethodBodiesWithFixedValuesWhenActiveMutantMatches() {
        String beanName = MethodBodySampleBean.class.getName();

        bean.perform();
        assertThat(bean.sideEffects()).isEqualTo(1);
        System.setProperty(ActiveMutant.PROPERTY, beanName + "#perform:method-body(void)");
        bean.perform();
        assertThat(bean.sideEffects()).isEqualTo(1);

        assertThat(bean.isValid("ok")).isTrue();
        System.setProperty(ActiveMutant.PROPERTY, beanName + "#isValid:method-body(false)");
        assertThat(bean.isValid("ok")).isFalse();
        System.setProperty(ActiveMutant.PROPERTY, beanName + "#isValid:method-body(true)");
        assertThat(bean.isValid(" ")).isTrue();

        assertThat(bean.count(2, 3)).isEqualTo(5);
        System.setProperty(ActiveMutant.PROPERTY, beanName + "#count:method-body(0)");
        assertThat(bean.count(2, 3)).isZero();
        System.setProperty(ActiveMutant.PROPERTY, beanName + "#count:method-body(1)");
        assertThat(bean.count(2, 3)).isOne();

        assertThat(bean.greet("world")).isEqualTo("Hello, world");
        System.setProperty(ActiveMutant.PROPERTY, beanName + "#greet:method-body(empty)");
        assertThat(bean.greet("world")).isEmpty();
        System.setProperty(ActiveMutant.PROPERTY, beanName + "#greet:method-body(A)");
        assertThat(bean.greet("world")).isEqualTo("A");

        assertThat(bean.items()).containsExactly("a", "b");
        System.setProperty(ActiveMutant.PROPERTY, beanName + "#items:method-body(empty)");
        assertThat(bean.items()).isEmpty();

        assertThat(bean.find("x")).isEqualTo(Optional.of("found-x"));
        System.setProperty(ActiveMutant.PROPERTY, beanName + "#find:method-body(empty)");
        assertThat(bean.find("x")).isEmpty();

        assertThat(bean.greetAsync("world").await().indefinitely()).isEqualTo("Async, world");
        System.setProperty(ActiveMutant.PROPERTY, beanName + "#greetAsync:method-body(null)");
        assertThat(bean.greetAsync("world").await().indefinitely()).isNull();

        assertThat(bean.stage("world").toCompletableFuture().join()).isEqualTo("Stage, world");
        System.setProperty(ActiveMutant.PROPERTY, beanName + "#stage:method-body(null)");
        assertThat(bean.stage("world").toCompletableFuture().join()).isNull();
    }

    @Test
    void replacesTheBodyOfOneOverloadAndLeavesTheOneOfTheOther() {
        System.setProperty(ActiveMutant.PROPERTY,
                MethodBodySampleBean.class.getName() + "#label(int):method-body(empty)");

        assertThat(bean.label(1)).isEmpty();
        assertThat(bean.label("a")).isEqualTo("@a");
    }

    /**
     * The build chooses the values by the return type that it reads from the class file, and the interceptor
     * by the one of the method that runs. A value that only one of them knows would be a mutant that changes
     * nothing.
     */
    @Test
    void everyMutantThatTheBuildListsReplacesTheBodyOfItsMethod() throws Exception {
        List<Mutant> mutants = mutantsOfTheBusinessMethods();

        assertThat(mutants).extracting(mutant -> mutant.methodName() + " " + mutant.annotation())
                .contains("isValid method-body(false)", "isValid method-body(true)", "count method-body(0)",
                        "count method-body(1)", "greet method-body(empty)", "greet method-body(A)")
                .doesNotContain("greet method-body(null)");
        for (Mutant mutant : mutants) {
            Method method = methodOf(mutant);
            Object[] arguments = new Object[method.getParameterCount()];
            for (int i = 0; i < arguments.length; i++) {
                arguments[i] = method.getParameterTypes()[i] == int.class ? 0 : null;
            }
            System.setProperty(ActiveMutant.PROPERTY, mutant.name());
            method.invoke(bean, arguments);
            System.clearProperty(ActiveMutant.PROPERTY);

            assertThat(bean.sideEffects()).as(mutant.name()).isZero();
        }
    }

    private static List<Mutant> mutantsOfTheBusinessMethods() throws IOException {
        try (InputStream resource = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream(MutationReport.MUTANTS_RESOURCE)) {
            return MutationReport.parse(new String(resource.readAllBytes(), StandardCharsets.UTF_8).lines().toList())
                    .stream().map(Entry::mutant)
                    .filter(mutant -> !Set.of("sideEffects", "reset").contains(mutant.methodName())).toList();
        }
    }

    private static Method methodOf(Mutant mutant) {
        for (Method method : MethodBodySampleBean.class.getDeclaredMethods()) {
            if (method.getName().equals(mutant.methodName())
                    && ActiveMutant.parameterTypesOf(method).equals(ActiveMutant.parameterTypesOf(mutant.methodDescriptor()))) {
                return method;
            }
        }
        throw new AssertionError("No method for " + mutant.name());
    }

    @Test
    void recordsCoverageForReachedMethodBody(@TempDir Path tempDir) throws IOException {
        Path coverage = tempDir.resolve("coverage.tsv");
        System.setProperty(MutantCoverage.FILE_PROPERTY, coverage.toString());
        System.setProperty(MutantCoverage.CURRENT_TEST_PROPERTY, SwitchableMethodBodyTest.class.getName());

        bean.count(1, 2);

        List<String> lines = Files.readAllLines(coverage, StandardCharsets.UTF_8);
        assertThat(lines).contains(
                SwitchableMethodBodyTest.class.getName() + "\t" + MethodBodySampleBean.class.getName() + "#count");
    }
}
