package io.quarkiverse.mutationtesting.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.quarkiverse.mutationtesting.deployment.MutantLocations.Span;
import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.Mutant;

class MutantLocationsTest {

    private static final String SERVICE = "com.acme.OrderService";

    private static final List<String> SOURCE = """
            package com.acme;

            @Transactional
            public class OrderService {

                @NotBlank
                String name;

                @Logged
                public void audit() {
                    log();
                }

                @RolesAllowed({ "admin",
                        "clerk" })
                public void refund(String id, @NotBlank String reason) {
                    pay(id);
                }

                public void cancel(
                        @NotBlank String id) {
                    remove(id);
                }
            }
            """.lines().toList();

    @Test
    void anAnnotationOfAMethodIsFoundAboveItWithItsValues() {
        assertThat(MutantLocations.of(SOURCE, mutant("refund", "jakarta.annotation.security.RolesAllowed",
                ActiveMutant.ON_METHOD), 17)).isEqualTo(new Span(14, 5, 15, 23));
        assertThat(MutantLocations.of(SOURCE, mutant("refund", ActiveMutant.ANY_USER_FOR_ROLES, ActiveMutant.ON_METHOD),
                17)).isEqualTo(new Span(14, 5, 15, 23));
    }

    @Test
    void anAnnotationOfAParameterIsFoundAfterTheNameOfTheMethod() {
        assertThat(MutantLocations.of(SOURCE, mutant("refund", "jakarta.validation.constraints.NotBlank", 1), 17))
                .isEqualTo(new Span(16, 35, 16, 44));
        assertThat(MutantLocations.of(SOURCE, mutant("cancel", "jakarta.validation.constraints.NotBlank", 0), 22))
                .isEqualTo(new Span(21, 13, 21, 22));
    }

    @Test
    void theAnnotationOfAnotherMemberIsNotTakenForTheOneOfTheMethod() {
        assertThat(MutantLocations.of(SOURCE, mutant("audit", "jakarta.validation.constraints.NotBlank",
                ActiveMutant.ON_METHOD), 11)).as("the line that declares the method").isEqualTo(new Span(10, 5, 10, 26));
        assertThat(MutantLocations.of(SOURCE, mutant("audit", "method-body(void)", ActiveMutant.ON_METHOD_BODY), 11))
                .isEqualTo(new Span(10, 5, 10, 26));
    }

    @Test
    void theAnnotationsOfAClassAndOfAFieldAreFoundWithoutALineOfABody() {
        assertThat(MutantLocations.of(SOURCE, new Mutant(SERVICE, "", "", "jakarta.transaction.Transactional",
                ActiveMutant.ON_CLASS), 1)).isEqualTo(new Span(3, 1, 3, 15));
        assertThat(MutantLocations.of(SOURCE, new Mutant(SERVICE, "name", "Ljava/lang/String;",
                "jakarta.validation.constraints.NotBlank", ActiveMutant.ON_FIELD), 1)).isEqualTo(new Span(6, 5, 6, 14));
    }

    @Test
    void anAnnotationOfATypeArgumentIsFoundBetweenTheAngleBracketsOfTheType() {
        List<String> source = """
                public class Tags {

                    public int count(@NotEmpty List<@NotEmpty String> tags) {
                        return tags.size();
                    }
                }
                """.lines().toList();
        String notEmpty = "jakarta.validation.constraints.NotEmpty";

        assertThat(MutantLocations.of(source, new Mutant("com.acme.Tags", "count", "(Ljava/util/List;)I", notEmpty, 0), 4))
                .isEqualTo(new Span(3, 22, 3, 31));
        assertThat(MutantLocations.of(source,
                new Mutant("com.acme.Tags", "count", "(Ljava/util/List;)I", notEmpty + "<0>", 0), 4))
                .isEqualTo(new Span(3, 37, 3, 46));
    }

    @Test
    void aPermissionIsOnTheLineOfItsPolicyWhateverTheProfile() {
        Mutant permission = new Mutant("quarkus.http.auth.permission", "admin", "", "authenticated",
                ActiveMutant.ON_CONFIG);
        List<String> configuration = List.of("quarkus.http.auth.permission.admin.paths=/admin/*",
                "%prod.quarkus.http.auth.permission.admin.policy=authenticated");

        assertThat(MutantLocations.ofConfiguration(configuration, permission)).isEqualTo(new Span(2, 1, 2, 62));
        assertThat(MutantLocations.ofConfiguration(List.of("quarkus.http.port=8080"), permission)).isNull();
    }

    private static Mutant mutant(String method, String annotation, int parameterIndex) {
        return new Mutant(SERVICE, method, "()V", annotation, parameterIndex);
    }
}
