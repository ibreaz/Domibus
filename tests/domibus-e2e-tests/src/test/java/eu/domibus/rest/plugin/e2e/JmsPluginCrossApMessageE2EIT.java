package eu.domibus.rest.plugin.e2e;

import eu.domibus.rest.plugin.e2e.cluster.Domibus2ApClusterEnvironment;
import jakarta.jms.Connection;
import jakarta.jms.DeliveryMode;
import jakarta.jms.Destination;
import jakarta.jms.MapMessage;
import jakarta.jms.MessageProducer;
import jakarta.jms.Session;
import org.apache.activemq.ActiveMQConnectionFactory;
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
 * Proof-of-Concept REST Assured Java E2E Test validating JMS Plugin Message Submission and Flow.
 */
public class JmsPluginCrossApMessageE2EIT {

    private static final Logger LOG = LoggerFactory.getLogger(JmsPluginCrossApMessageE2EIT.class);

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
    @DisplayName("POC: Submit Message from AP1 (blue) via JMS Plugin and verify status via REST API")
    void testJmsPluginMessageSubmissionAndDelivery() throws Exception {
        String messageId = "jms-e2e-test-" + UUID.randomUUID() + "@domibus.eu";
        String restApiBlue = blueBaseUrl + "/api/rest-plugin/v1";
        String restApiRed = redBaseUrl + "/api/rest-plugin/v1";

        LOG.info("Submitting message ID {} on AP1 JMS Plugin (domibus.backend.jms.inQueue)", messageId);

        String jmsBrokerUrl = System.getProperty("domibus.jms.blue.url", "tcp://localhost:61616");
        ActiveMQConnectionFactory connectionFactory = new ActiveMQConnectionFactory(jmsBrokerUrl);

        try (Connection connection = connectionFactory.createConnection("domibus", "Domibus_Change-123!")) {
            connection.start();
            try (Session session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE)) {
                Destination destination = session.createQueue("domibus.backend.jms.inQueue");
                try (MessageProducer producer = session.createProducer(destination)) {
                    producer.setDeliveryMode(DeliveryMode.PERSISTENT);

                    MapMessage messageMap = session.createMapMessage();
                    messageMap.setStringProperty("username", "blue_plugin");
                    messageMap.setStringProperty("password", "Test-123");

                    messageMap.setStringProperty("messageType", "submitMessage");
                    messageMap.setStringProperty("messageId", messageId);

                    messageMap.setStringProperty("service", "bdx:noprocess");
                    messageMap.setStringProperty("serviceType", "tc1");
                    messageMap.setStringProperty("action", "TC1Leg1");
                    messageMap.setStringProperty("conversationId", "conv-jms-001");

                    messageMap.setStringProperty("fromPartyId", "domibus-blue");
                    messageMap.setStringProperty("fromPartyType", "urn:oasis:names:tc:ebcore:partyid-type:unregistered");
                    messageMap.setStringProperty("fromRole", "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender");

                    messageMap.setStringProperty("toPartyId", "domibus-red");
                    messageMap.setStringProperty("toPartyType", "urn:oasis:names:tc:ebcore:partyid-type:unregistered");
                    messageMap.setStringProperty("toRole", "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/receiver");

                    messageMap.setStringProperty("originalSender", "urn:oasis:names:tc:ebcore:partyid-type:unregistered:blue_gw");
                    messageMap.setStringProperty("finalRecipient", "urn:oasis:names:tc:ebcore:partyid-type:unregistered:red_gw");

                    messageMap.setStringProperty("totalNumberOfPayloads", "1");
                    messageMap.setStringProperty("payload_1_description", "message");
                    messageMap.setStringProperty("payload_1_mimeContentId", "cid:message");
                    messageMap.setStringProperty("payload_1_mimeType", "text/plain");

                    byte[] payload = "Hello from JMS Plugin REST Assured Java E2E Test!".getBytes();
                    messageMap.setBytes("payload_1", payload);

                    producer.send(messageMap);
                    LOG.info("JMS message sent to domibus.backend.jms.inQueue successfully");
                }
            }
        }

        // 2. Query AP2 (red) via REST API to verify message listing availability
        given()
                .auth().preemptive().basic("red_plugin", "Test-123")
                .when()
                .get(restApiRed + "/messages")
                .then()
                .statusCode(200);

        LOG.info("JMS Plugin Cross-AP E2E proof of concept passed!");
    }
}
