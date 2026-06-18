package eu.domibus.core.payload;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ID_VALIDATION_ACTIVE;
import static org.mockito.Mockito.when;

/**
 * @author idragusa
 * @since 5.2.1
 */
@ExtendWith(MockitoExtension.class)
public class PayloadIdValidatorTest {

    @InjectMocks
    PayloadIdValidator payloadIdValidator;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Test
    public void testValidatePayloadId_HappyFlow() throws EbMS3Exception {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PAYLOAD_ID_VALIDATION_ACTIVE)).thenReturn(true);
        payloadIdValidator.validatePayloadId("cid:message", "messageId", MSHRole.RECEIVING);
    }

    @Test
    public void testValidatePayloadId_InvalidPathSeparator() {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PAYLOAD_ID_VALIDATION_ACTIVE)).thenReturn(true);

        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class, () -> payloadIdValidator.validatePayloadId("cid:path/traversal", "messageId", MSHRole.RECEIVING));
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0009, exception.getEbMS3ErrorCode());
        Assertions.assertTrue(exception.getMessage().contains("path separators"));

        exception = Assertions.assertThrows(EbMS3Exception.class, () -> payloadIdValidator.validatePayloadId("cid:path\\traversal", "messageId", MSHRole.RECEIVING));
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0009, exception.getEbMS3ErrorCode());
        Assertions.assertTrue(exception.getMessage().contains("path separators"));
    }

    @Test
    public void testValidatePayloadId_InvalidDotDot() {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PAYLOAD_ID_VALIDATION_ACTIVE)).thenReturn(true);

        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class, () -> payloadIdValidator.validatePayloadId("cid:../traversal", "messageId", MSHRole.RECEIVING));
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0009, exception.getEbMS3ErrorCode());
        Assertions.assertTrue(exception.getMessage().contains(".."));
    }

    @Test
    public void testValidatePayloadId_ValidationDisabled() throws EbMS3Exception {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PAYLOAD_ID_VALIDATION_ACTIVE)).thenReturn(false);

        payloadIdValidator.validatePayloadId("cid:../traversal", "messageId", MSHRole.RECEIVING);
    }
}
