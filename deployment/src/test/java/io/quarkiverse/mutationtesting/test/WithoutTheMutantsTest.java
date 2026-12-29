package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.SwitchableSecurityCheckStorage;
import io.quarkiverse.mutationtesting.runtime.SwitchableValidator;
import io.quarkus.arc.Arc;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

/**
 * A run of the tests without {@code quarkus.mutation-testing.enabled} has the application that it would have
 * without the extension.
 */
public class WithoutTheMutantsTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClass(GuardedResource.class));

    @AfterEach
    public void switchOff() {
        System.clearProperty(ActiveMutant.PROPERTY);
    }

    @Test
    public void theApplicationHasNoSwitchesAndTheNameOfAMutantChangesNothing() {
        assertThat(Arc.container().instance(SwitchableSecurityCheckStorage.class).isAvailable()).isFalse();
        assertThat(Arc.container().instance(SwitchableValidator.class).isAvailable()).isFalse();

        System.setProperty(ActiveMutant.PROPERTY,
                GuardedResource.class.getName() + "#admin:" + RolesAllowed.class.getName());

        RestAssured.get("/guarded/admin").then().statusCode(403);
    }

    @Path("/guarded")
    public static class GuardedResource {

        @GET
        @Path("/admin")
        @RolesAllowed("admin")
        public String admin() {
            return "admin";
        }
    }
}
