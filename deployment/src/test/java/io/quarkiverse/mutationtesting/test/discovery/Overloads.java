package io.quarkiverse.mutationtesting.test.discovery;

import java.util.Map;

import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Methods that only their parameter types tell apart.
 */
@ApplicationScoped
public class Overloads {

    @RolesAllowed("admin")
    public String find(String id) {
        return id;
    }

    @RolesAllowed("admin")
    public String find(int page, String[] tags) {
        return "";
    }

    @Transactional
    public void save(Map.Entry<String, String> entry) {
    }

    @Transactional
    public <T extends Comparable<T>> void save(T value) {
    }

    public void rename(@NotBlank String name) {
    }

    public void rename(@NotBlank String name, long version) {
    }

    public interface Store<T> {

        void put(@NotNull T value);
    }

    public static class Orders implements Store<String> {

        @Override
        public void put(@NotNull String value) {
        }
    }
}
