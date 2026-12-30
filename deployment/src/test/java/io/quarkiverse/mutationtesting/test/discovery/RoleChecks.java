package io.quarkiverse.mutationtesting.test.discovery;

import jakarta.annotation.security.RolesAllowed;

@RolesAllowed("**")
public class RoleChecks {

    @RolesAllowed({ "admin", "auditor" })
    public void forSomeRoles() {
    }

    @RolesAllowed({ "admin", "**" })
    public void forAnyUser() {
    }
}
