package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.concurrent.TimeUnit;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.test.discovery.SecuredEndpoint;
import io.quarkus.security.Authenticated;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.vertx.core.Vertx;
import io.vertx.core.http.UpgradeRejectedException;
import io.vertx.core.http.WebSocket;

public class SwitchableUpgradeCheckTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(SecuredEndpoint.class, SecuredEndpoint.WithAnId.class))
            .overrideConfigKey("quarkus.mutation-testing.enabled", "true");

    @Inject
    Vertx vertx;

    @TestHTTPResource("/secured")
    URI secured;

    @TestHTTPResource("/secured-with-an-id")
    URI securedWithAnId;

    @AfterEach
    public void switchOff() {
        System.clearProperty(ActiveMutant.PROPERTY);
    }

    @Test
    public void activeMutantOpensTheConnectionOfItsEndpointOnlyWhileItIsActive() throws Exception {
        assertThatThrownBy(() -> open(secured)).hasRootCauseInstanceOf(UpgradeRejectedException.class);

        System.setProperty(ActiveMutant.PROPERTY, SecuredEndpoint.class.getName() + ":" + Authenticated.class.getName());
        WebSocket connection = open(secured);
        assertThat(connection.isClosed()).isFalse();
        connection.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        assertThatThrownBy(() -> open(securedWithAnId)).hasRootCauseInstanceOf(UpgradeRejectedException.class);

        System.clearProperty(ActiveMutant.PROPERTY);
        assertThatThrownBy(() -> open(secured)).hasRootCauseInstanceOf(UpgradeRejectedException.class);
    }

    private WebSocket open(URI endpoint) throws Exception {
        return vertx.createWebSocketClient().connect(endpoint.getPort(), endpoint.getHost(), endpoint.getPath())
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }
}
