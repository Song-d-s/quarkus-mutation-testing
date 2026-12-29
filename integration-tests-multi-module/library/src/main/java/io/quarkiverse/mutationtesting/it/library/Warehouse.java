package io.quarkiverse.mutationtesting.it.library;

import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.ApplicationScoped;

/**
 * A bean of a module that has no tests of its own. The application that depends on it tests it.
 */
@ApplicationScoped
public class Warehouse {

    @RolesAllowed("admin")
    public int stock(String product) {
        return product.length();
    }
}
