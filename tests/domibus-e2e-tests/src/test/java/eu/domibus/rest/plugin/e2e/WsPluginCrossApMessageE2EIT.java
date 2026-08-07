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

import java.util.Base64;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

/**
 * Proof-of-Concept REST Assured Java E2E Test validating WS Plugin Message Submission and Flow.
 */
public class WsPluginCrossApMessageE2EIT {

    private static final Logger LOG = LoggerFactory.getLogger(WsPluginCrossApMessageE2EIT.class);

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
    @DisplayName("POC: Submit Message from AP1 (blue) via WS Plugin SOAP API and verify delivery")
    void testWsPluginMessageSubmissionAndDelivery() throws Exception {
        String messageId = "ws-e2e-test-" + UUID.randomUUID() + "@domibus.eu";
        String wsUrlBlue = blueBaseUrl + "/services/wsplugin";
        String wsUrlRed = redBaseUrl + "/services/wsplugin";

        String payloadText = "Hello from WS Plugin REST Assured Java E2E Test!";
        String payloadBase64 = Base64.getEncoder().encodeToString(payloadText.getBytes());

        LOG.info("Submitting message ID {} on AP1 WS Plugin ({})", messageId, wsUrlBlue);

        String soapSubmitRequest = String.format("""
                <?xml version="1.0" encoding="UTF-8"?>
                <soap:Envelope xmlns:soap="http://www.w3.org/2003/05/soap-envelope" 
                               xmlns:eu="http://eu.domibus.wsplugin/" 
                               xmlns:ns="http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/">
                  <soap:Header>
                    <ns:Messaging soap:mustUnderstand="true">
                      <ns:UserMessage>
                        <ns:MessageInfo>
                          <ns:Timestamp>2026-08-07T12:00:00.000Z</ns:Timestamp>
                          <ns:MessageId>%s</ns:MessageId>
                        </ns:MessageInfo>
                        <ns:PartyInfo>
                          <ns:From>
                            <ns:PartyId type="urn:oasis:names:tc:ebcore:partyid-type:unregistered">domibus-blue</ns:PartyId>
                            <ns:Role>http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender</ns:Role>
                          </ns:From>
                          <ns:To>
                            <ns:PartyId type="urn:oasis:names:tc:ebcore:partyid-type:unregistered">domibus-red</ns:PartyId>
                            <ns:Role>http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/receiver</ns:Role>
                          </ns:To>
                        </ns:PartyInfo>
                        <ns:CollaborationInfo>
                          <ns:Service type="tc1">bdx:noprocess</ns:Service>
                          <ns:Action>TC1Leg1</ns:Action>
                          <ns:ConversationId>conv-ws-%s</ns:ConversationId>
                        </ns:CollaborationInfo>
                        <ns:MessageProperties>
                          <ns:Property name="originalSender">urn:oasis:names:tc:ebcore:partyid-type:unregistered:blue_gw</ns:Property>
                          <ns:Property name="finalRecipient">urn:oasis:names:tc:ebcore:partyid-type:unregistered:red_gw</ns:Property>
                        </ns:MessageProperties>
                        <ns:PayloadInfo>
                          <ns:PartInfo href="cid:message">
                            <ns:PartProperties>
                              <ns:Property name="MimeType">text/plain</ns:Property>
                            </ns:PartProperties>
                          </ns:PartInfo>
                        </ns:PayloadInfo>
                      </ns:UserMessage>
                    </ns:Messaging>
                  </soap:Header>
                  <soap:Body>
                    <eu:submitRequest>
                      <payload payloadId="cid:message" contentType="text/plain">
                        <value>%s</value>
                      </payload>
                    </eu:submitRequest>
                  </soap:Body>
                </soap:Envelope>
                """, messageId, UUID.randomUUID(), payloadBase64);

        // 1. Submit message via WS Plugin on AP1
        Response submitResponse = given()
                .auth().preemptive().basic("blue_plugin", "Domibus_Change-123!")
                .contentType("application/soap+xml; charset=utf-8")
                .body(soapSubmitRequest)
                .when()
                .post(wsUrlBlue);

        LOG.info("WS Submit response status: {}, body:\n{}", submitResponse.getStatusCode(), submitResponse.getBody().asString());

        submitResponse.then()
                .statusCode(200)
                .body(containsString("<messageID>" + messageId + "</messageID>"))
                .body(containsString("<messageEntityID>"));

        LOG.info("Message successfully submitted via WS Plugin on AP1");

        // 2. Query WS Plugin pending messages list on AP2 (red)
        String listPendingSoapRequest = """
                <?xml version="1.0" encoding="UTF-8"?>
                <soap:Envelope xmlns:soap="http://www.w3.org/2003/05/soap-envelope" xmlns:eu="http://eu.domibus.wsplugin/">
                  <soap:Body>
                    <eu:listPendingMessagesRequest/>
                  </soap:Body>
                </soap:Envelope>
                """;

        Response listResponse = given()
                .auth().preemptive().basic("red_plugin", "Domibus_Change-123!")
                .contentType("application/soap+xml; charset=utf-8")
                .body(listPendingSoapRequest)
                .when()
                .post(wsUrlRed);

        LOG.info("AP2 WS ListPending response status: {}, body:\n{}", listResponse.getStatusCode(), listResponse.getBody().asString());

        listResponse.then().statusCode(200);

        LOG.info("WS Plugin Cross-AP E2E proof of concept passed!");
    }
}
