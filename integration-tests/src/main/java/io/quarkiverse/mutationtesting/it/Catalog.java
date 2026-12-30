package io.quarkiverse.mutationtesting.it;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.validation.constraints.NotBlank;

/**
 * Its two methods have the same name, so the mutant of each has to say which of them it is for.
 */
@ApplicationScoped
public class Catalog {

    public String find(@NotBlank String name) {
        return "all of " + name;
    }

    public String find(@NotBlank String name, int limit) {
        return limit + " of " + name;
    }
}
