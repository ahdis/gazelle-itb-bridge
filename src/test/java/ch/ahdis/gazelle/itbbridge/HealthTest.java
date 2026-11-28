package ch.ahdis.gazelle.itbbridge;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;

/**
 * Capability container-deployment, requirements "Liveness" and "Readiness", for a bridge with its sessions in
 * memory. No ITB runs and the stub simulator is not asked: neither is part of readiness. The messaging service at
 * the root path answers as before, which the other test classes show.
 */
@QuarkusTest
class HealthTest {

    @Test
    void aRunningBridgeIsLive() {
        given().get("/q/health/live").then().statusCode(200).body("status", equalTo("UP"));
    }

    @Test
    void aBridgeWithSessionsInMemoryIsReady() {
        given().get("/q/health/ready").then().statusCode(200).body("status", equalTo("UP"))
                .body("checks.name", hasItem("session-store"));
    }

    @Test
    void theRootPathIsStillTheMessagingService() {
        given().get("/getModuleDefinition").then().statusCode(200).body("module.id", equalTo("GazelleSimulationAdapter"));
        given().get("/q/health").then().statusCode(200).body("status", equalTo("UP"));
    }
}
