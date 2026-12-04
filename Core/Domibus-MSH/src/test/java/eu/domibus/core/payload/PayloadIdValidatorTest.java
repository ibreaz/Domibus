package eu.domibus.core.payload;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ID_VALIDATION_ACTIVE;
import static org.mockito.Mockito.when;

/**
 * @author idragusa
 * @since 5.1.11
 */
@RunWith(MockitoJUnitRunner.class)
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
        try {
            payloadIdValidator.validatePayloadId("cid:path/traversal", "messageId", MSHRole.RECEIVING);
            Assert.fail("Should have thrown EbMS3Exception");
        } catch (EbMS3Exception exception) {
            Assert.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0009, exception.getEbMS3ErrorCode());
            Assert.assertTrue(exception.getMessage().contains("path separators"));
        }

        try {
            payloadIdValidator.validatePayloadId("cid:path\\traversal", "messageId", MSHRole.RECEIVING);
            Assert.fail("Should have thrown EbMS3Exception");
        } catch (EbMS3Exception exception) {
            Assert.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0009, exception.getEbMS3ErrorCode());
            Assert.assertTrue(exception.getMessage().contains("path separators"));
        }
    }

    @Test
    public void testValidatePayloadId_InvalidDotDot() {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PAYLOAD_ID_VALIDATION_ACTIVE)).thenReturn(true);
        try {
            payloadIdValidator.validatePayloadId("cid:../traversal", "messageId", MSHRole.RECEIVING);
            Assert.fail("Should have thrown EbMS3Exception");
        } catch (EbMS3Exception exception) {
            Assert.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0009, exception.getEbMS3ErrorCode());
            Assert.assertTrue(exception.getMessage().contains(".."));
        }
    }

    @Test
    public void testValidatePayloadId_ValidationDisabled() throws EbMS3Exception {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PAYLOAD_ID_VALIDATION_ACTIVE)).thenReturn(false);
        payloadIdValidator.validatePayloadId("cid:../traversal", "messageId", MSHRole.RECEIVING);
    }
}