package io.quarkiverse.mutationtesting.test.discovery;

import io.quarkus.security.PermissionsAllowed;
import io.quarkus.vertx.http.security.AuthorizationPolicy;

public class PolicedResource {

    @PermissionsAllowed("read")
    @PermissionsAllowed("audit")
    public void readAndAudit() {
    }

    @AuthorizationPolicy(name = "business-hours")
    public void open() {
    }
}
