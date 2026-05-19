package eu.domibus.core.payload;

import eu.domibus.api.model.PartInfo;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class PayloadFailureMessageSanitizerTest {

    private final PayloadFailureMessageSanitizer sanitizer = new PayloadFailureMessageSanitizer();

    @Test
    void toBusinessMessage_returnsDetailedStorageLimitViolationWhenPacketLimitIsDetected() {
        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:message");
        partInfo.setLength(49470540L);

        RuntimeException exception = new RuntimeException(
                "could not execute batch [Packet for query is too large (49,470,540 > 12,582,912). You can change this value on the server by setting the 'max_allowed_packet' variable.]"
        );

        String businessMessage = sanitizer.toBusinessMessage(exception, partInfo);

        Assertions.assertEquals(
                "Payload size [49470540 b] is greater than the maximum technical limit [12582912 b] for payload [cid:message]",
                businessMessage
        );
    }

    @Test
    void toBusinessMessage_preservesExplicitPayloadSizeMessageEvenWhenCauseContainsPacketLimit() {
        RuntimeException exception = new RuntimeException(
                "Payload size [49470540 b] is greater than the maximum technical limit [12582912 b] for payload [cid:message]",
                new RuntimeException("Packet for query is too large (49,470,540 > 12,582,912).")
        );

        String businessMessage = sanitizer.toBusinessMessage(exception);

        Assertions.assertEquals(
                "Payload size [49470540 b] is greater than the maximum technical limit [12582912 b] for payload [cid:message]",
                businessMessage
        );
    }
}