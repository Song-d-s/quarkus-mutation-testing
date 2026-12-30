package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.MutantCoverage;
import io.quarkiverse.mutationtesting.test.discovery.Sku;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

public class SwitchableValidatorTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(ValidatedResource.class, Registry.class, Item.class,
                    Shipment.class, Parcel.class, Catalog.class, ShelfCatalog.class, Sink.class, ShelfSink.class, Shelf.class,
                    Sku.class,
                    Sku.Check.class))
            .overrideConfigKey("quarkus.mutation-testing.enabled", "true");

    @Inject
    Registry registry;

    @Inject
    Catalog catalog;

    @Inject
    Sink sink;

    @Inject
    Validator validator;

    @AfterEach
    public void switchOff() {
        System.clearProperty(ActiveMutant.PROPERTY);
    }

    @Test
    public void activeMutantRemovesTheConstraintOfItsParameterOnlyWhileItIsActive() {
        RestAssured.get("/validated/greet").then().statusCode(400);

        switchOn(ValidatedResource.class, "greet", NotBlank.class, 0);
        RestAssured.get("/validated/greet").then().statusCode(200);
        RestAssured.get("/validated/echo").then().statusCode(400);

        System.clearProperty(ActiveMutant.PROPERTY);
        RestAssured.get("/validated/greet").then().statusCode(400);
    }

    @Test
    public void activeMutantLeavesTheOtherConstraintsOfTheParameterInPlace() {
        RestAssured.get("/validated/echo?text=ab").then().statusCode(400);

        switchOn(ValidatedResource.class, "echo", NotBlank.class, 0);
        RestAssured.get("/validated/echo?text=ab").then().statusCode(400);

        switchOn(ValidatedResource.class, "echo", Size.class, 0);
        RestAssured.get("/validated/echo?text=ab").then().statusCode(200);
    }

    @Test
    public void activeMutantLeavesTheOtherParametersOfTheMethodInPlace() {
        switchOn(ValidatedResource.class, "pair", NotBlank.class, 0);

        RestAssured.get("/validated/pair?first=&second=b").then().statusCode(200);
        RestAssured.get("/validated/pair?first=a&second=").then().statusCode(400);
    }

    @Test
    public void activeMutantRemovesTheCascadeOfValid() {
        assertThatThrownBy(() -> registry.register(new Item(""))).isInstanceOf(ConstraintViolationException.class);

        switchOn(Registry.class, "register", Valid.class, 0);
        assertThat(registry.register(new Item(""))).isEmpty();

        System.clearProperty(ActiveMutant.PROPERTY);
        assertThatThrownBy(() -> registry.register(new Item(""))).isInstanceOf(ConstraintViolationException.class);
    }

    @Test
    public void activeMutantRemovesTheConstraintOfTheReturnValue() {
        assertThatThrownBy(() -> registry.find("missing")).isInstanceOf(ConstraintViolationException.class);

        System.setProperty(ActiveMutant.PROPERTY, Registry.class.getName() + "#find:" + NotNull.class.getName());
        assertThat(registry.find("missing")).isNull();
    }

    @Test
    public void activeMutantRemovesTheConstraintThatAnInterfaceDeclares() {
        assertThatThrownBy(() -> catalog.find(null)).isInstanceOf(ConstraintViolationException.class);

        switchOn(Catalog.class, "find", NotNull.class, 0);
        assertThat(catalog.find(null)).isEqualTo("none");
    }

    @Test
    public void activeMutantLeavesTheConstraintOfTheSameKindThatTheImplementationAdds() {
        assertThat(violationsOf(() -> catalog.title(""))).hasSize(2);

        System.setProperty(ActiveMutant.PROPERTY, Catalog.class.getName() + "#title:" + Size.class.getName());
        assertThat(violationsOf(() -> catalog.title(""))).hasSize(1);
        assertThat(violationsOf(() -> catalog.title("abc"))).hasSize(1);
    }

    @Test
    public void activeMutantRemovesAConstraintThatTheApplicationDefines() {
        assertThatThrownBy(() -> registry.shelve("nails")).isInstanceOf(ConstraintViolationException.class);
        assertThat(validator.validate(new Shelf("nails"))).hasSize(1);

        switchOn(Registry.class, "shelve", Sku.class, 0);
        assertThat(registry.shelve("nails")).isEqualTo("nails");
        assertThat(validator.validate(new Shelf("nails"))).hasSize(1);

        switchOnField(Shelf.class, "unit", Sku.class);
        assertThat(validator.validate(new Shelf("nails"))).isEmpty();
        assertThatThrownBy(() -> registry.shelve("nails")).isInstanceOf(ConstraintViolationException.class);
    }

    @Test
    public void activeMutantRemovesFieldConstraintValidatedDirectlyAndViaMethodParameter() {
        Shipment invalidReference = new Shipment("", new Item("book"));
        assertThat(validator.validate(invalidReference)).hasSize(1);
        assertThatThrownBy(() -> registry.ship(invalidReference)).isInstanceOf(ConstraintViolationException.class);

        switchOnField(Shipment.class, "reference", NotBlank.class);
        assertThat(validator.validate(invalidReference)).isEmpty();
        assertThat(registry.ship(invalidReference)).isEqualTo("");
        assertThat(validator.validate(new Shipment("ref", new Item("")))).hasSize(1);
    }

    @Test
    public void activeMutantRemovesValidCascadeOfField() {
        Shipment invalidItem = new Shipment("ref", new Item(""));
        assertThat(validator.validate(invalidItem)).hasSize(1);
        assertThatThrownBy(() -> registry.ship(invalidItem)).isInstanceOf(ConstraintViolationException.class);

        switchOnField(Shipment.class, "item", Valid.class);
        assertThat(validator.validate(invalidItem)).isEmpty();
        assertThat(registry.ship(invalidItem)).isEqualTo("ref");
        assertThat(validator.validate(new Shipment("", new Item("")))).hasSize(1);
    }

    @Test
    public void activeMutantRemovesValidCascadeOfAFieldOfTheBeansInAContainer() {
        Shipment invalidItem = new Shipment("ref", new Item(""));
        assertThatThrownBy(() -> registry.shipAll(List.of(invalidItem))).isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> registry.shipAny(Set.of(invalidItem))).isInstanceOf(ConstraintViolationException.class);

        switchOnField(Shipment.class, "item", Valid.class);
        assertThat(registry.shipAll(List.of(invalidItem))).isEqualTo(1);
        assertThat(registry.shipAny(Set.of(invalidItem))).isEqualTo(1);
        assertThatThrownBy(() -> registry.shipAll(List.of(new Shipment("", new Item("")))))
                .isInstanceOf(ConstraintViolationException.class);
    }

    @Test
    public void activeMutantRemovesTheConstraintOfTheElementsAndLeavesTheOneOfTheContainer() {
        assertThatThrownBy(() -> registry.label(List.of("a", "", ""))).isInstanceOf(ConstraintViolationException.class);

        System.setProperty(ActiveMutant.PROPERTY,
                Registry.class.getName() + "#label:" + NotEmpty.class.getName() + "<0>@0");
        assertThat(registry.label(List.of("a", "", ""))).isEqualTo(3);
        assertThatThrownBy(() -> registry.label(List.of())).isInstanceOf(ConstraintViolationException.class);

        switchOn(Registry.class, "label", NotEmpty.class, 0);
        assertThat(registry.label(List.of())).isZero();
        assertThatThrownBy(() -> registry.label(List.of(""))).isInstanceOf(ConstraintViolationException.class);
    }

    @Test
    public void activeMutantRemovesTheCascadeToTheElementsOfANestedContainer() {
        Map<String, List<Item>> boxes = Map.of("a", List.of(new Item("")));
        assertThatThrownBy(() -> registry.pack(boxes)).isInstanceOf(ConstraintViolationException.class);

        System.setProperty(ActiveMutant.PROPERTY, Registry.class.getName() + "#pack:" + Valid.class.getName() + "<0>@0");
        assertThatThrownBy(() -> registry.pack(boxes)).isInstanceOf(ConstraintViolationException.class);

        System.setProperty(ActiveMutant.PROPERTY, Registry.class.getName() + "#pack:" + Valid.class.getName() + "<1,0>@0");
        assertThat(registry.pack(boxes)).isEqualTo(1);
    }

    @Test
    public void activeMutantRemovesTheConstraintOfTheElementsOfAField() {
        Parcel parcel = new Parcel(List.of("fragile", " "));
        assertThat(validator.validate(parcel)).hasSize(1);
        assertThat(validator.validate(new Parcel(List.of()))).hasSize(1);

        System.setProperty(ActiveMutant.PROPERTY,
                Parcel.class.getName() + "#labels:" + NotBlank.class.getName() + "<0>@field");
        assertThat(validator.validate(parcel)).isEmpty();
        assertThat(validator.validate(new Parcel(List.of()))).hasSize(1);
    }

    @Test
    public void theFieldsOfTheElementsThatAreValidatedAreReachedByTheTest() throws IOException {
        java.nio.file.Path coverage = Files.createTempDirectory("mutant-coverage").resolve("coverage.txt");
        System.setProperty(MutantCoverage.FILE_PROPERTY, coverage.toString());
        System.setProperty(MutantCoverage.CURRENT_TEST_PROPERTY, "org.acme.PackTest");
        try {
            registry.pack(Map.of("a", List.of(new Item("book"))));
        } finally {
            System.clearProperty(MutantCoverage.FILE_PROPERTY);
            System.clearProperty(MutantCoverage.CURRENT_TEST_PROPERTY);
        }

        assertThat(Files.readAllLines(coverage)).contains("org.acme.PackTest\t" + Item.class.getName() + "#name@field");
    }

    private static Set<ConstraintViolation<?>> violationsOf(ThrowingCallable call) {
        return catchThrowableOfType(ConstraintViolationException.class, call).getConstraintViolations();
    }

    private static void switchOn(Class<?> type, String method, Class<?> annotation, int parameter) {
        System.setProperty(ActiveMutant.PROPERTY,
                type.getName() + "#" + method + ":" + annotation.getName() + "@" + parameter);
    }

    @Test
    public void activeMutantOfOneOverloadOfAnInterfaceLeavesTheConstraintOfTheOther() {
        System.setProperty(ActiveMutant.PROPERTY,
                Sink.class.getName() + "#accept(java.lang.Object):" + NotNull.class.getName() + "@0");

        assertThat(sink.accept((Object) null)).isEqualTo("object");
        assertThatThrownBy(() -> sink.accept((String) null)).isInstanceOf(ConstraintViolationException.class);
    }

    private static void switchOnField(Class<?> type, String field, Class<?> annotation) {
        System.setProperty(ActiveMutant.PROPERTY,
                type.getName() + "#" + field + ":" + annotation.getName() + "@field");
    }

    @Path("/validated")
    public static class ValidatedResource {

        @GET
        @Path("/greet")
        public String greet(@NotBlank @QueryParam("name") String name) {
            return "Hello " + name;
        }

        @GET
        @Path("/echo")
        public String echo(@NotBlank @Size(min = 3) @QueryParam("text") String text) {
            return text;
        }

        @GET
        @Path("/pair")
        public String pair(@NotBlank @QueryParam("first") String first, @NotBlank @QueryParam("second") String second) {
            return first + second;
        }
    }

    @ApplicationScoped
    public static class Registry {

        public String register(@Valid Item item) {
            return item.name;
        }

        @NotNull
        public String find(String name) {
            return null;
        }

        public String ship(@Valid Shipment shipment) {
            return shipment.reference;
        }

        public String shelve(@Sku String unit) {
            return unit;
        }

        public int shipAll(@Valid List<Shipment> shipments) {
            return shipments.size();
        }

        public int shipAny(Set<@Valid Shipment> shipments) {
            return shipments.size();
        }

        public int label(@NotEmpty List<@NotEmpty String> labels) {
            return labels.size();
        }

        public int pack(Map<String, List<@Valid Item>> boxes) {
            return boxes.size();
        }
    }

    public static class Parcel {

        @NotEmpty
        public List<@NotBlank String> labels;

        public Parcel(List<String> labels) {
            this.labels = labels;
        }
    }

    public static class Shelf {

        @Sku
        public String unit;

        public Shelf(String unit) {
            this.unit = unit;
        }
    }

    public static class Shipment {

        @NotBlank
        public String reference;

        @Valid
        public Item item;

        public Shipment(String reference, Item item) {
            this.reference = reference;
            this.item = item;
        }
    }

    public static class Item {

        @NotBlank
        public String name;

        public Item(String name) {
            this.name = name;
        }
    }

    public interface Catalog {

        String find(@NotNull String id);

        @Size(min = 1)
        String title(String id);
    }

    @ApplicationScoped
    public static class ShelfCatalog implements Catalog {

        @Override
        public String find(String id) {
            return id == null ? "none" : id;
        }

        @Override
        @Size(min = 5)
        public String title(String id) {
            return id;
        }
    }

    public interface Sink {

        String accept(@NotNull Object value);

        String accept(@NotNull String text);
    }

    @ApplicationScoped
    public static class ShelfSink implements Sink {

        @Override
        public String accept(Object value) {
            return "object";
        }

        @Override
        public String accept(String text) {
            return "text";
        }
    }
}
