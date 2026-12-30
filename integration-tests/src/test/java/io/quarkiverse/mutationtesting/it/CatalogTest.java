package io.quarkiverse.mutationtesting.it;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.inject.Inject;
import jakarta.validation.ConstraintViolationException;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
public class CatalogTest {

    @Inject
    Catalog catalog;

    @Test
    public void testBlankNameIsRejected() {
        assertThatThrownBy(() -> catalog.find(" ")).isInstanceOf(ConstraintViolationException.class);
    }

    @Test
    public void testBlankNameIsRejectedWithALimit() {
        assertThatThrownBy(() -> catalog.find(" ", 2)).isInstanceOf(ConstraintViolationException.class);
    }
}
