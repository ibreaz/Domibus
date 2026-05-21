package eu.domibus.core.payload;

import eu.domibus.core.payload.persistence.InvalidPayloadSizeException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class PayloadFailureMessageSanitizerTest {

    private final PayloadFailureMessageSanitizer sanitizer = new PayloadFailureMessageSanitizer();

    @Test
    void toBusinessMessage_returnsInvalidPayloadSizeMessageFromCause() {
        RuntimeException exception = new RuntimeException(
                "wrapper",
                new InvalidPayloadSizeException("Payload size [48312 kb] is greater than the maximum technical limit [12288 kb] for payload [cid:message]")
        );

        String businessMessage = sanitizer.toBusinessMessage(exception);

        Assertions.assertEquals(
                "Payload size [48312 kb] is greater than the maximum technical limit [12288 kb] for payload [cid:message]",
                businessMessage
        );
    }

    @Test
    void toBusinessMessage_stripsStoragePrefixAndDomibusCode() {
        RuntimeException exception = new RuntimeException(
                "Failed to store payload content: [DOM_007]: Payload size [98 kb] is greater than the maximum value defined [40 kb] for payload [cid:test]"
        );

        String businessMessage = sanitizer.toBusinessMessage(exception);

        Assertions.assertEquals(
                "Payload size [98 kb] is greater than the maximum value defined [40 kb] for payload [cid:test]",
                businessMessage
        );
    }
}