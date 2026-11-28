package ch.ahdis.gazelle.itbbridge;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.notNullValue;

/**
 * Capability api-authentication, requirement "No authentication by default", scenario "The local setup": without
 * the tokens every request is answered as without this capability, whatever Authorization header it carries.
 * Every other test class without a profile shows the same for the rest of both APIs.
 */
@QuarkusTest
class AuthenticationDefaultTest {

    static void everythingIsOpen() {
        given().get("/interactions").then().statusCode(200);
        given().header("Authorization", "Bearer whatever").get("/interactions").then().statusCode(200);
        given().header("Authorization", "Basic dTpw").get("/getModuleDefinition").then().statusCode(200);
        given().contentType("application/json").body("{}").post("/initiate").then().statusCode(200)
                .body("sessionId", notNullValue());
    }

    @Test
    void theLocalSetup() {
        everythingIsOpen();
    }
}
