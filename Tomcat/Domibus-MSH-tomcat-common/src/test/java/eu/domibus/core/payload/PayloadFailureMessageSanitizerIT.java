package eu.domibus.core.payload;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.core.payload.persistence.InvalidPayloadSizeException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class PayloadFailureMessageSanitizerIT extends AbstractTomcatTestIT {

    @Autowired
    private PayloadFailureMessageSanitizer payloadFailureMessageSanitizer;

    @Test
    void toBusinessMessage_stripsDomibusCodesAndStorePayloadPrefixFromInvalidPayloadSizeMessage() {
        InvalidPayloadSizeException invalidPayloadSizeException = new InvalidPayloadSizeException(
                "[DOM_001]: Failed to store payload content: [DOM_007]: Payload size is too large",
                false);

        String businessMessage = payloadFailureMessageSanitizer.toBusinessMessage(new RuntimeException(invalidPayloadSizeException));

        Assertions.assertEquals("Payload size is too large", businessMessage);
    }

    @Test
    void toBusinessMessage_returnsGenericMessageWhenSanitizedMessageIsBlank() {
        String businessMessage = payloadFailureMessageSanitizer.toBusinessMessage(new RuntimeException("   "));

        Assertions.assertEquals("Attachment content processing failed", businessMessage);
    }
}