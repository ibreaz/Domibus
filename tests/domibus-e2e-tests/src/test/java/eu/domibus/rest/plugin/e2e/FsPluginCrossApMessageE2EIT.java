package eu.domibus.rest.plugin.e2e;

import eu.domibus.rest.plugin.e2e.cluster.Domibus2ApClusterEnvironment;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-End Test for FS (File System) Plugin cross-AP message submission and delivery.
 */
@Disabled("Disabled FS Plugin E2E test per configuration")
public class FsPluginCrossApMessageE2EIT {

    private static final Logger LOG = LoggerFactory.getLogger(FsPluginCrossApMessageE2EIT.class);

    @BeforeAll
    public static void setUpCluster() {
        Domibus2ApClusterEnvironment.startEnvironmentIfNeeded();
    }

    @Test
    public void testFsPluginMessageSubmissionAndDelivery() throws Exception {
        LOG.info("Starting FS Plugin Cross-AP E2E Test...");

        Path blueOutDir = Paths.get("/tmp/domibus_fs_data/blue/OUT");
        Path blueInDir = Paths.get("/tmp/domibus_fs_data/blue/IN");
        Path blueSentDir = Paths.get("/tmp/domibus_fs_data/blue/SENT");
        Path redOutDir = Paths.get("/tmp/domibus_fs_data/red/OUT");
        Path redInDir = Paths.get("/tmp/domibus_fs_data/red/IN");
        Path redSentDir = Paths.get("/tmp/domibus_fs_data/red/SENT");

        Files.createDirectories(blueOutDir);
        Files.createDirectories(blueInDir);
        Files.createDirectories(blueSentDir);
        Files.createDirectories(redOutDir);
        Files.createDirectories(redInDir);
        Files.createDirectories(redSentDir);

        String messageId = "fs-e2e-" + UUID.randomUUID();
        String payloadFileName = messageId + ".txt";
        String metadataFileName = "metadata.xml";

        String payloadContent = "Hello from FS Plugin REST Assured Java E2E Test! Content ID: " + messageId;
        String metadataXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<UserMessage xmlns=\"http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/\">\n" +
                "    <PartyInfo>\n" +
                "        <From>\n" +
                "            <PartyId type=\"urn:oasis:names:tc:ebcore:partyid-type:unregistered\">domibus-blue</PartyId>\n" +
                "            <Role>http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender</Role>\n" +
                "        </From>\n" +
                "        <To>\n" +
                "            <PartyId type=\"urn:oasis:names:tc:ebcore:partyid-type:unregistered\">domibus-red</PartyId>\n" +
                "            <Role>http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/receiver</Role>\n" +
                "        </To>\n" +
                "    </PartyInfo>\n" +
                "    <CollaborationInfo>\n" +
                "        <Service type=\"tc1\">bdx:noprocess</Service>\n" +
                "        <Action>TC1Leg1</Action>\n" +
                "    </CollaborationInfo>\n" +
                "    <MessageProperties>\n" +
                "        <Property name=\"originalSender\">urn:oasis:names:tc:ebcore:partyid-type:unregistered:C1</Property>\n" +
                "        <Property name=\"finalRecipient\">urn:oasis:names:tc:ebcore:partyid-type:unregistered:C4</Property>\n" +
                "    </MessageProperties>\n" +
                "</UserMessage>";

        // Write payload and metadata files to AP1 OUT directory
        Path payloadPath = blueOutDir.resolve(payloadFileName);
        Path metadataPath = blueOutDir.resolve(metadataFileName);

        Files.write(payloadPath, payloadContent.getBytes(StandardCharsets.UTF_8));
        Files.write(metadataPath, metadataXml.getBytes(StandardCharsets.UTF_8));

        LOG.info("FS Plugin files dropped in AP1 OUT: {}, {}", payloadPath, metadataPath);

        // Wait for AP1 FS Plugin to process and move file to SENT or AP2 to receive in IN folder
        boolean delivered = false;
        long startTime = System.currentTimeMillis();
        long timeoutMs = 40000; // 40s timeout for FS plugin worker polling cycle

        while (System.currentTimeMillis() - startTime < timeoutMs) {
            File[] redInFiles = redInDir.toFile().listFiles();
            File[] blueSentFiles = blueSentDir.toFile().listFiles();

            if ((redInFiles != null && redInFiles.length > 0) || (blueSentFiles != null && blueSentFiles.length > 0)) {
                delivered = true;
                LOG.info("FS Plugin message delivery detected! Red IN files count: {}, Blue SENT files count: {}",
                        redInFiles != null ? redInFiles.length : 0,
                        blueSentFiles != null ? blueSentFiles.length : 0);
                break;
            }
            Thread.sleep(2000);
        }

        assertTrue(delivered, "FS Plugin message delivery failed! Message was not processed/delivered within timeout.");
        LOG.info("FS Plugin Cross-AP E2E proof of concept passed!");
    }
}
