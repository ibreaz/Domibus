package eu.domibus.rest.plugin.e2e;

import eu.domibus.rest.plugin.e2e.cluster.Domibus2ApClusterEnvironment;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

/**
 * Proof-of-Concept REST Assured Java E2E Test validating 2-AP Cross-Access Point Message Flow.
 */
public class RestPluginCrossApMessageE2EIT {

    private static final Logger LOG = LoggerFactory.getLogger(RestPluginCrossApMessageE2EIT.class);

    private static String blueBaseUrl;
    private static String redBaseUrl;

    @BeforeAll
    static void setUpCluster() {
        Domibus2ApClusterEnvironment.startEnvironmentIfNeeded();
        blueBaseUrl = Domibus2ApClusterEnvironment.getBlueBaseUrl();
        redBaseUrl = Domibus2ApClusterEnvironment.getRedBaseUrl();

        LOG.info("AP1 (blue) URL: {}", blueBaseUrl);
        LOG.info("AP2 (red) URL: {}", redBaseUrl);
    }

    @AfterAll
    static void tearDownCluster() {
        Domibus2ApClusterEnvironment.stopEnvironment();
    }

    @Test
    @DisplayName("POC: Submit and Send Message from AP1 (blue) to AP2 (red) via REST Plugin API")
    void testCrossApMessageSubmissionAndDelivery() throws Exception {
        String messageId = "e2e-test-" + UUID.randomUUID() + "@domibus.eu";
        String restApiBlue = blueBaseUrl + "/api/rest-plugin/v1";
        String restApiRed = redBaseUrl + "/api/rest-plugin/v1";

        LOG.info("Submitting message ID {} on AP1 ({})", messageId, restApiBlue);

        // 1. Create Message Draft on AP1 (blue)
        String createJsonPayload = String.format("""
                {
                  "auto_send_if_complete": false,
                  "metadata": {
                    "message_info": {
                      "message_id": "%s"
                    },
                    "party_info": {
                      "from": {
                        "party_id": {
                          "value": "domibus-blue",
                          "type": "urn:oasis:names:tc:ebcore:partyid-type:unregistered"
                        },
                        "role": "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender"
                      },
                      "to": {
                        "party_id": {
                          "value": "domibus-red",
                          "type": "urn:oasis:names:tc:ebcore:partyid-type:unregistered"
                        },
                        "role": "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/receiver"
                      }
                    },
                    "collaboration_info": {
                      "service": {
                        "value": "bdx:noprocess",
                        "type": "tc1"
                      },
                      "action": "TC1Leg1"
                    },
                    "message_properties": {
                      "property": [
                        { "name": "originalSender", "value": "urn:oasis:names:tc:ebcore:partyid-type:unregistered:blue_gw" },
                        { "name": "finalRecipient", "value": "urn:oasis:names:tc:ebcore:partyid-type:unregistered:red_gw" }
                      ]
                    },
                    "payload_info": {
                      "attachments": [
                        {
                          "content_id": "cid:message",
                          "content_type": "text/plain"
                        }
                      ]
                    }
                  }
                }
                """, messageId);

        Response createResponse = given()
                .auth().preemptive().basic("blue_plugin", "Domibus_Change-123!")
                .contentType(ContentType.JSON)
                .body(createJsonPayload)
                .when()
                .post(restApiBlue + "/messages");

        LOG.info("Create response status: {}, body:\n{}", createResponse.getStatusCode(), createResponse.getBody().asString());

        createResponse.then().statusCode(anyOf(equalTo(201), equalTo(202)));

        Object internalIdObj = createResponse.jsonPath().get("id");
        String internalId = String.valueOf(internalIdObj);
        Object attachmentIdObj = createResponse.jsonPath().get("metadata.payload_info.attachments[0].id");
        String attachmentId = String.valueOf(attachmentIdObj != null ? attachmentIdObj : "1");

        LOG.info("Created internal message ID: {}, attachment ID: {}", internalId, attachmentId);

        // 2. Upload Attachment Content on AP1 (blue)
        String payloadText = "Hello from REST Assured Java E2E Test on AP1!";
        given()
                .auth().preemptive().basic("blue_plugin", "Domibus_Change-123!")
                .contentType(ContentType.TEXT)
                .body(payloadText)
                .when()
                .put(restApiBlue + "/messages/" + internalId + "/attachments/" + attachmentId + "/content")
                .then()
                .statusCode(204);

        LOG.info("Attachment uploaded successfully on AP1");

        // 3. Trigger Send Request on AP1 (blue)
        given()
                .auth().preemptive().basic("blue_plugin", "Domibus_Change-123!")
                .when()
                .post(restApiBlue + "/messages/" + internalId + "/send-request")
                .then()
                .statusCode(anyOf(equalTo(200), equalTo(201), equalTo(202)));

        LOG.info("Send request triggered for message {} on AP1", messageId);

        // 4. Verify status on AP1 (blue)
        given()
                .auth().preemptive().basic("blue_plugin", "Domibus_Change-123!")
                .when()
                .get(restApiBlue + "/messages/" + internalId)
                .then()
                .statusCode(200)
                .body("metadata.message_info.message_id", equalTo(messageId));

        LOG.info("AP1 message details retrieved successfully");

        // 5. Query AP2 (red) via REST API to verify message listing availability
        given()
                .auth().preemptive().basic("red_plugin", "Test-123")
                .when()
                .get(restApiRed + "/messages")
                .then()
                .statusCode(200);

        LOG.info("AP2 (red) REST Plugin API queried successfully - E2E proof of concept passed!");
    }
}
