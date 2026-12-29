package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.constraints.NotBlank;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.MutationReport;
import io.quarkiverse.mutationtesting.runtime.MutationReport.Entry;
import io.quarkiverse.mutationtesting.test.discovery.Overloads;
import io.quarkus.arc.Arc;
import io.quarkus.security.UnauthorizedException;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Switches the mutants that the build of the application lists, so that a name that the build writes and the
 * running application does not read in the same way is noticed.
 */
public class OverloadedMethodMutantsTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClass(Overloads.class))
            .overrideConfigKey("quarkus.mutation-testing.enabled", "true")
            .overrideConfigKey("quarkus.mutation-testing.report.directory", "overloaded-method-mutants");

    @Inject
    Overloads overloads;

    @AfterEach
    void switchOff() {
        System.clearProperty(ActiveMutant.PROPERTY);
    }

    @Test
    void theRolesCheckOfOneOverloadIsTakenAwayAndTheOneOfTheOtherStays() throws IOException {
        switchOn("find", "int,[Ljava.lang.String;", RolesAllowed.class);

        Arc.container().requestContext().activate();
        try {
            assertThat(overloads.find(1, new String[0])).isEmpty();
            assertThatThrownBy(() -> overloads.find("a")).isInstanceOf(UnauthorizedException.class);
        } finally {
            Arc.container().requestContext().terminate();
        }
    }

    @Test
    void theConstraintOfOneOverloadIsTakenAwayAndTheOneOfTheOtherStays() throws IOException {
        switchOn("rename", "java.lang.String", NotBlank.class);

        assertThatCode(() -> overloads.rename("")).doesNotThrowAnyException();
        assertThatThrownBy(() -> overloads.rename("", 1L)).isInstanceOf(ConstraintViolationException.class);
    }

    private static void switchOn(String method, String parameterTypes, Class<?> annotation) throws IOException {
        assertThat(mutants()).extracting(Entry::mutant)
                .filteredOn(mutant -> mutant.methodName().equals(method) && mutant.parameterTypes().equals(parameterTypes)
                        && mutant.annotation().equals(annotation.getName()))
                .singleElement()
                .satisfies(mutant -> System.setProperty(ActiveMutant.PROPERTY, mutant.name()));
    }

    private static List<Entry> mutants() throws IOException {
        try (InputStream resource = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream(MutationReport.MUTANTS_RESOURCE)) {
            return MutationReport.parse(new String(resource.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        }
    }
}
