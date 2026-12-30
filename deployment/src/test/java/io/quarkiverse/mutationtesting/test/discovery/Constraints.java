package io.quarkiverse.mutationtesting.test.discovery;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class Constraints {

    @NotNull
    public String result() {
        return "";
    }

    public void several(@Size.List({ @Size(min = 1), @Size(max = 9) }) String value) {
    }

    public interface Declared {

        void accept(@NotNull String value);
    }

    public abstract static class Base {

        public void accept(@NotNull String value) {
        }
    }

    public record Component(@NotBlank String name, @Valid Declared child, @Size(max = 9) String code) {

        public Component(String name) {
            this(name, null, null);
        }

        @Size(max = 3)
        public String code() {
            return code;
        }
    }

    public static class Elements {

        private List<@NotBlank String> labels;

        private Optional<@NotBlank String> note;

        public void accept(@NotEmpty List<@NotBlank String> names, Map<@NotBlank String, List<@Valid Declared>> byKey) {
        }

        public List<@NotNull String> names() {
            return List.of();
        }
    }

    public record Batch(List<@NotBlank String> names) {
    }

    public static class Fields {

        @NotBlank
        private String name;

        @Valid
        private Declared child;

        @Size.List({ @Size(min = 1), @Size(max = 9) })
        private String codes;
    }
}
