package io.quarkiverse.mutationtesting.it.multimodule;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;

@QuarkusTest
class StockResourceTest {

    @Test
    @TestSecurity(user = "alice", roles = "admin")
    void anAdministratorReadsTheStock() {
        given().when().get("/stock/nails").then().statusCode(200).body(is("5"));
    }

    @Test
    @TestSecurity(user = "bob", roles = "clerk")
    void nobodyElseReadsTheStock() {
        given().when().get("/stock/nails").then().statusCode(403);
    }
}
