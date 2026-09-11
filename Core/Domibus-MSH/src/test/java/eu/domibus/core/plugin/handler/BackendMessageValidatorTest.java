package eu.domibus.core.plugin.handler;


import eu.domibus.api.model.AgreementRefEntity;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusGeneralConstants;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.common.model.configuration.Role;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.payload.PayloadIdValidator;
import eu.domibus.core.payload.PayloadProfileValidator;
import eu.domibus.core.payload.persistence.DomibusPayloadManagerSpiProviderImpl;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.pmode.validation.validators.MessagePropertyValidator;
import eu.domibus.core.pmode.validation.validators.PropertyProfileValidator;
import eu.domibus.core.util.DomibusStringUtilImpl;
import eu.domibus.ext.services.AttachmentReferenceValidationExtService;
import eu.domibus.messaging.DuplicateMessageException;
import eu.domibus.plugin.Submission;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.commons.lang3.StringUtils;
import org.hamcrest.CoreMatchers;
import org.hamcrest.MatcherAssert;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.HashSet;
import java.util.Set;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ID_VALIDATION_ACTIVE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_LIMIT_28ATTACHMENTS_PER_MESSAGE;
import static eu.domibus.core.plugin.handler.BackendMessageValidator.MESSAGE_WITH_ID_STR;

/**
 * @author Arun Raj
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
class BackendMessageValidatorTest {
    private static final String MESSAGE_ID_PATTERN = "^[\\x20-\\x7E]*$";
    private static final String RED = "red_gw";
    private static final String BLUE = "blue_gw";
    private static final String SENDER_ROLE_NAME = "defaultSenderRole";
    private static final String RECEIVER_ROLE_NAME = "defaultReceiverRole";
    private static final String SENDER_ROLE_VALUE = "sender";
    private static final String RECEIVER_ROLE_VALUE = "receiver";


    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private UserMessageLogDao userMessageLogDao;

    @Mock
    private MessagePropertyValidator messagePropertyValidator;

    @Mock
    private PayloadProfileValidator payloadProfileValidator;

    @Mock
    private PropertyProfileValidator propertyProfileValidator;

    @InjectMocks
    private BackendMessageValidator backendMessageValidatorObj;

    @Mock
    private DomibusStringUtilImpl domibusStringUtil;

    @Mock
    private PModeProvider pModeProvider;

    @Mock
    private DomibusPayloadManagerSpiProviderImpl domibusPayloadManagerSpiProvider;

    @Mock
    private AttachmentReferenceValidationExtService attachmentReferenceValidationService;

    @Mock
    private PayloadIdValidator payloadIdValidator;

    @Test
    void validateMessageId() {

        org.mockito.Mockito.when(domibusPropertyProvider.getProperty(BackendMessageValidator.KEY_MESSAGEID_PATTERN)).thenReturn(MESSAGE_ID_PATTERN);

        /*Happy Flow No error should occur*/
        try {
            String messageId1 = "1234567890-123456789-01234567890/1234567890/`~!@#$%^&*()-_=+\\|,<.>/?;:'\"|\\[{]}.567890.1234567890-1234567890?1234567890#1234567890!1234567890$1234567890%1234567890|12345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012";
            backendMessageValidatorObj.validateMessageId(messageId1, MSHRole.SENDING);

            String messageId11 = "40b0-9ffc-3f4cfa88bf8b@domibus.eu";
            backendMessageValidatorObj.validateMessageId(messageId11, MSHRole.SENDING);

            String messageId12 = "APP-RESPONSE-d8d85972-64fb-4161-a1fb-996aa7a9c39c-DOCUMENT-BUNDLE";
            backendMessageValidatorObj.validateMessageId(messageId12, MSHRole.SENDING);

            String messageId13 = "<1234>";
            backendMessageValidatorObj.validateMessageId(messageId13, MSHRole.SENDING);

            String messageId14 = "^12^3$4";
            backendMessageValidatorObj.validateMessageId(messageId14, MSHRole.SENDING);

        } catch (EbMS3Exception e1) {
            Assertions.fail("Exception was not expected in happy scenarios");
        }
        /*Happy Flow No error should occur*/

        /*Message Id with leading and/or trailing whitespaces should throw error*/
        try {
            String messageId2 = "\t\t346ea37f-7583-40b0-9ffc-3f4cfa88bf8b@domibus.eu\t\t";
            backendMessageValidatorObj.validateMessageId(messageId2, MSHRole.SENDING);
            Assertions.fail("Expected exception EBMS_0009 was not raised!");
        } catch (EbMS3Exception e2) {
            Assertions.assertEquals("EBMS:0009", e2.getEbMS3ErrorCode().getCode().getErrorCode().getErrorCodeName());
        }
        /*Message Id with leading and/or trailing whitespaces should throw error*/


        /*Message Id containing non printable control characters should result in error*/
        try {
            String messageId4 = "346ea\b37f-7583-40\u0010b0-9ffc-3f4\u007Fcfa88bf8b@d\u0001omibus.eu";
            backendMessageValidatorObj.validateMessageId(messageId4, MSHRole.SENDING);
            Assertions.fail("Expected exception EBMS_0009 was not raised!");
        } catch (EbMS3Exception e2) {
            Assertions.assertEquals("EBMS:0009", e2.getEbMS3ErrorCode().getCode().getErrorCode().getErrorCodeName());
        }
        /*Message Id containing non printable control characters should result in error*/

        /*Message Id containing only non printable control characters should result in error*/
        try {
            String messageId5 = "\b\u0010\u0030\u007F\u0001";
            backendMessageValidatorObj.validateMessageId(messageId5, MSHRole.SENDING);
            Assertions.fail("Expected exception EBMS_0009 was not raised!");
        } catch (EbMS3Exception e2) {
            Assertions.assertEquals("EBMS:0009", e2.getEbMS3ErrorCode().getCode().getErrorCode().getErrorCodeName());
        }

        /*Message Id containing non printable control characters should result in error*/

        /*Message id more than 255 characters long should result in error*/
        try {
            String messageId6 = "1234567890-123456789-01234567890/1234567890/1234567890.1234567890.123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890@domibus.eu";
            org.mockito.Mockito.when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(messageId6)).thenReturn(true);
            backendMessageValidatorObj.validateMessageId(messageId6, MSHRole.SENDING);
            Assertions.fail("Expected exception EBMS_0003 was not raised!");
        } catch (EbMS3Exception e2) {
            Assertions.assertEquals("EBMS:0003", e2.getEbMS3ErrorCode().getCode().getErrorCode().getErrorCodeName());
        }
        /*Message id more than 255 characters long should result in error*/
    }


    @Test
    void validateRefToMessageId() {

        org.mockito.Mockito.when(domibusPropertyProvider.getProperty(BackendMessageValidator.KEY_MESSAGEID_PATTERN)).thenReturn(MESSAGE_ID_PATTERN);

        /*Happy Flow No error should occur*/
        try {
            String refToMessageId1 = "1234567890-123456789-01234567890/1234567890/`~!@#$%^&*()-_=+\\|,<.>/?;:'\"|\\[{]}.567890.1234567890-1234567890?1234567890#1234567890!1234567890$1234567890%1234567890|12345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012";
            backendMessageValidatorObj.validateRefToMessageId(refToMessageId1);

            String refToMessageId11 = "40b0-9ffc-3f4cfa88bf8b@domibus.eu";
            backendMessageValidatorObj.validateRefToMessageId(refToMessageId11);

            String refToMessageId12 = "APP-RESPONSE-d8d85972-64fb-4161-a1fb-996aa7a9c39c-DOCUMENT-BUNDLE";
            backendMessageValidatorObj.validateRefToMessageId(refToMessageId12);

            String refToMessageId13 = "<1234>";
            backendMessageValidatorObj.validateRefToMessageId(refToMessageId13);

            String refToMessageId14 = "^12^3$4";
            backendMessageValidatorObj.validateRefToMessageId(refToMessageId14);

        } catch (EbMS3Exception e1) {
            Assertions.fail("Exception was not expected in happy scenarios");
        }
        /*Happy Flow No error should occur*/

        /*Message Id with leading and/or trailing whitespaces should throw error*/
        try {
            String refTomessageId2 = "\t\t346ea37f-7583-40b0-9ffc-3f4cfa88bf8b@domibus.eu\t\t";
            backendMessageValidatorObj.validateRefToMessageId(refTomessageId2);
            Assertions.fail("Expected exception EBMS_0009 was not raised!");
        } catch (EbMS3Exception e2) {
            Assertions.assertEquals("EBMS:0009", e2.getEbMS3ErrorCode().getCode().getErrorCode().getErrorCodeName());
        }
        /*Message Id with leading and/or trailing whitespaces should throw error*/


        /*Message Id containing non printable control characters should result in error*/
        try {
            String refTomessageId4 = "346ea\b37f-7583-40\u0010b0-9ffc-3f4\u007Fcfa88bf8b@d\u0001omibus.eu";
            backendMessageValidatorObj.validateRefToMessageId(refTomessageId4);
            Assertions.fail("Expected exception EBMS_0009 was not raised!");
        } catch (EbMS3Exception e2) {
            Assertions.assertEquals("EBMS:0009", e2.getEbMS3ErrorCode().getCode().getErrorCode().getErrorCodeName());
        }
        /*Message Id containing non printable control characters should result in error*/

        /*Message Id containing only non printable control characters should result in error*/
        try {
            String refTomessageId5 = "\b\u0010\u0030\u007F\u0001";

                org.mockito.Mockito.when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(refTomessageId5)).thenReturn(true);
            backendMessageValidatorObj.validateRefToMessageId(refTomessageId5);
            Assertions.fail("Expected exception EBMS_0009 was not raised!");
        } catch (EbMS3Exception e2) {
            Assertions.assertEquals("EBMS:0003", e2.getEbMS3ErrorCode().getCode().getErrorCode().getErrorCodeName());
        }
        /*Message Id containing non printable control characters should result in error*/

        /*Message id more than 255 characters long should result in error*/
        try {
            String refTomessageId6 = "1234567890-123456789-01234567890/1234567890/1234567890.1234567890.123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890@domibus.eu";

                org.mockito.Mockito.when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(refTomessageId6)).thenReturn(true);

            backendMessageValidatorObj.validateRefToMessageId(refTomessageId6);
            Assertions.fail("Expected exception EBMS_0009 was not raised!");
        } catch (EbMS3Exception e2) {
            Assertions.assertEquals("EBMS:0003", e2.getEbMS3ErrorCode().getCode().getErrorCode().getErrorCodeName());
        }
        /*Message id more than 255 characters long should result in error*/

        /*Ref To Message id can be null*/
        try {
            backendMessageValidatorObj.validateRefToMessageId(null);

        } catch (EbMS3Exception e2) {
            Assertions.fail("RefToMessageId is an optional element and null should be handled!");
        }
        /*Ref To Message id can be null*/

    }

    @Test
    void testConfigurationNotSpecified() {

        org.mockito.Mockito.when(domibusPropertyProvider.getProperty(BackendMessageValidator.KEY_MESSAGEID_PATTERN)).thenReturn(null);

        /*If the domibus-configuration file does not have the message id format, then message id pattern validation must be skipped. No exception expected*/
        try {
            String refToMessageId1 = "1234567890-123456789-01234567890/1234567890/`~!@#$%^&*()-_=+\\|,<.>/?;:'\"|\\[{]}.567890.1234567890-1234567890?1234567890#1234567890!1234567890$1234567890%1234567890|12345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012";
            backendMessageValidatorObj.validateMessageId(refToMessageId1, MSHRole.SENDING);

            String refToMessageId11 = "40b0-9ffc-3f4cfa88bf8b@domibus.eu";
            backendMessageValidatorObj.validateRefToMessageId(refToMessageId11);

        } catch (Exception e1) {
            Assertions.fail("When MessageId pattern configuration is not specified, then skip the format validation and no exception is expected!!");
        }
    }


    /**
     * Verifies that the message is being sent by the same party as the one configured for the sending access point
     */
    @Test
    void validateInitiatorPartyOk() throws Exception {

        final Party gatewayParty = new Party();
        gatewayParty.setName(BLUE);

        final Party from = new Party();
        from.setName(BLUE);

        backendMessageValidatorObj.validateSenderParty(gatewayParty, from);

        Assertions.assertEquals(gatewayParty, from);

        // Mockito: no verification needed for this test

    }


    /*
    Verifies that
    the message
    is NOT
    being sent
    by the
    same party
    as the
    one configured for
    the sending
    access point */
    @Test
    void validateInitiatorPartyNOk() {

        final Party gatewayParty = new Party();
        gatewayParty.setName(RED);

        final Party from = new Party();
        from.setName(BLUE);


        EbMS3Exception ex = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateSenderParty(gatewayParty, from));

        assert (ex.getEbMS3ErrorCode().equals(ErrorCode.EbMS3ErrorCode.EBMS_0010));
        assert (ex.getErrorDetail().contains("does not correspond to the access point's name"));
        assert (ex.getMshRole().equals(MSHRole.SENDING));
    }


    /*
    Verifies that
    the message
    is not for
    the current
    gateway . */
    @Test
    void validateResponderPartyOk() {

        final Party gatewayParty = new Party();
        gatewayParty.setName(BLUE);

        final Party to = new Party();
        to.setName(RED);

        backendMessageValidatorObj.validateReceiverParty(gatewayParty, to);

        Assertions.assertNotEquals(gatewayParty, to);

    }


    /*
    Verifies that
    the parties' roles are different. */
    @Test
    void validatePartiesRolesOk() throws Exception {

        final Role fromRole = new Role();
        fromRole.setName(SENDER_ROLE_NAME);
        fromRole.setValue(SENDER_ROLE_VALUE);

        final Role toRole = new Role();
        toRole.setName(RECEIVER_ROLE_NAME);
        toRole.setValue(RECEIVER_ROLE_VALUE);

        backendMessageValidatorObj.validatePartiesRoles(fromRole, toRole);

        Assertions.assertNotEquals(fromRole, toRole);

    }


    /*
    Verifies that
    the parties' roles are the same. */
    @Test
    void validatePartiesRolesNOk() {

        final Role fromRole = new Role();
        fromRole.setName(SENDER_ROLE_NAME);
        fromRole.setValue(SENDER_ROLE_VALUE);


        final Role toRole = new Role();
        toRole.setName(SENDER_ROLE_NAME);
        toRole.setValue(SENDER_ROLE_VALUE);

        try {
            backendMessageValidatorObj.validatePartiesRoles(fromRole, toRole);
            Assertions.fail("It should throw " + EbMS3Exception.class.getCanonicalName());
        } catch (EbMS3Exception ex) {
            assert (ex.getEbMS3ErrorCode().equals(ErrorCode.EbMS3ErrorCode.EBMS_0010));
            assert (ex.getErrorDetail().contains("The initiator party's role is the same as the responder party's one"));
        }

    }

    @Test
    void validateAgreementRef_OK() {
        try {
            backendMessageValidatorObj.validateAgreementRef("AgreementRefValue", "AgreementRefType");
        } catch (EbMS3Exception e) {
            Assertions.fail("Exception was not expected here!");
        }
    }

    @Test
    void validateAgreementRef_NullCheck(@Mock AgreementRefEntity agreementRef) {
        try {
            backendMessageValidatorObj.validateAgreementRef(null, null);
        } catch (EbMS3Exception e) {
            Assertions.fail("Exception was not expected here as agreementRef is optional and can be null!");
        }
    }

    @Test
    void validateAgreementRef_TypeTooLong() {
        String type = "12345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890";
        String value = "AgreementRefValue";

        // the value is checked before the type, so it must be stubbed as within limits
        org.mockito.Mockito.lenient().when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(value)).thenReturn(false);
        org.mockito.Mockito.when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(type)).thenReturn(true);

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateAgreementRef(value, type));
        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("AgreementRef Type is too long (over 255 characters)"));

    }

    @Test
    void validateAgreementRef_ValueTooLong() {
        String type = "AgreementRefType";
        String value = "12345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890";

        org.mockito.Mockito.when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(value)).thenReturn(true);

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateAgreementRef(value, type));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("AgreementRef Value is too long (over 255 characters)"));

    }


    @Test
    void validateConversationId_ValueTooLong() {
        String conversationId = StringUtils.repeat("01234", 51) + "1";

        org.mockito.Mockito.when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(conversationId)).thenReturn(true);


        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateConversationId(conversationId));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("ConversationId is too long (over 255 characters)"));

    }

    @Test
    void validateConversationId_BlankValueTooLong() throws EbMS3Exception {
        String conversationId = StringUtils.repeat(" ", 256);

        backendMessageValidatorObj.validateConversationId(conversationId);
    }

    @Test
    void validateConversationId_Value255Long() throws EbMS3Exception {
        String conversationId = StringUtils.repeat("01234", 51);
        backendMessageValidatorObj.validateConversationId(conversationId);
    }

    @Test
    void validateConversationId_ValueNull() throws EbMS3Exception {

        backendMessageValidatorObj.validateConversationId(null);
    }

    @Test
    void validateUserMessageForPmodeMatch_UserMessageNull() {
        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class,
                () -> backendMessageValidatorObj.validateUserMessageForPmodeMatch(null, MSHRole.SENDING));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("Mandatory header metadata UserMessage is not provided."));
    }

    @Test
    void validateMessageInfo_MessageInfoNull() {
        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateMessageInfo(null));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("Mandatory header metadata UserMessage/MessageInfo is not provided."));

    }

    @Test
    void validateFromPartyId_EmptyFromParties() {
        Submission submission = new Submission();
        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateFromPartyId(submission));
        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("Mandatory field From PartyId is not provided."));

    }

    @Test
    void validateFromPartyId_BlankFromPartId() {
        Submission submission = new Submission();
        submission.getToParties().add(new Submission.Party("        ", "        "));

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateFromPartyId(submission));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("Mandatory field From PartyId is not provided."));


    }

    @Test
    void validateFromPartyId_FromPartIdTooLong() {
        Submission submission = new Submission();
        submission.getFromParties().add(new Submission.Party(StringUtils.repeat("X", 256), "        "));

        org.mockito.Mockito.when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(submission.getFromParties().iterator().next().getPartyId())).thenReturn(true);


        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateFromPartyId(submission));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("From PartyId" + DomibusStringUtilImpl.ERROR_MSG_STRING_LONGER_THAN_DEFAULT_STRING_LENGTH));
    }

    @Test
    void validateFromPartyId_FromPartIdTypeBlank() throws EbMS3Exception {
        Submission submission = new Submission();
        submission.getFromParties().add(new Submission.Party(StringUtils.repeat("X", 255), "        "));


        backendMessageValidatorObj.validateFromPartyId(submission);

    }

    @Test
    void validateFromPartyId_FromPartIdTypeTooLong() {
        Submission submission = new Submission();
        submission.getFromParties().add(new Submission.Party(StringUtils.repeat("X", 255), StringUtils.repeat("X", 256)));

        // the party id is checked before its type, so it must be stubbed as within limits
        org.mockito.Mockito.lenient().when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(StringUtils.repeat("X", 255))).thenReturn(false);
        org.mockito.Mockito.when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(submission.getFromParties().iterator().next().getPartyIdType())).thenReturn(true);

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateFromPartyId(submission));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("From PartyIdType" + DomibusStringUtilImpl.ERROR_MSG_STRING_LONGER_THAN_DEFAULT_STRING_LENGTH));

    }

    @Test
    void validateFromRole_FromNull() {
        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateFromRole(null));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("Mandatory field From Role is not provided."));
    }

    @Test
    void validateFromRole_FromRoleBlank() {
        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateFromRole("   "));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("Mandatory field From Role is not provided."));
    }

    @Test
    void validateFromRole_FromRoleTooLong() {
        String fromRole = StringUtils.repeat("X", 256);

        org.mockito.Mockito.when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(fromRole)).thenReturn(true);

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateFromRole(fromRole));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("From Role" + DomibusStringUtilImpl.ERROR_MSG_STRING_LONGER_THAN_DEFAULT_STRING_LENGTH));
    }

    @Test
    void validateToPartyIdForPModeMatch_EmptyToParties() throws EbMS3Exception {
        Submission submission = new Submission();

        backendMessageValidatorObj.validateToPartyIdForPModeMatch(submission);
    }

    @Test
    void validateToPartyIdForPModeMatch_BlankToPartId() {
        Submission submission = new Submission();
        submission.getToParties().add(new Submission.Party("        ", "        "));

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateToPartyIdForPModeMatch(submission));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("Mandatory field To PartyId is not provided."));


    }

    @Test
    void validateToPartyIdForPModeMatch_ToPartIdTooLong() {
        Submission submission = new Submission();
        submission.getToParties().add(new Submission.Party(StringUtils.repeat("X", 256), "        "));

        org.mockito.Mockito.when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(submission.getToParties().iterator().next().getPartyId())).thenReturn(true);

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateToPartyIdForPModeMatch(submission));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("To PartyId" + DomibusStringUtilImpl.ERROR_MSG_STRING_LONGER_THAN_DEFAULT_STRING_LENGTH));

    }

    @Test
    void validateToPartyIdForPModeMatch_ToPartIdTypeBlank() throws EbMS3Exception {
        Submission submission = new Submission();
        submission.getToParties().add(new Submission.Party(StringUtils.repeat("X", 255), "        "));


        backendMessageValidatorObj.validateToPartyIdForPModeMatch(submission);

    }

    @Test
    void validateToPartyIdForPModeMatch_ToPartIdTypeTooLong() {
        Submission submission = new Submission();
        submission.getToParties().add(new Submission.Party(StringUtils.repeat("X", 255), StringUtils.repeat("X", 256)));

        // the party id is checked before its type, so it must be stubbed as within limits
        org.mockito.Mockito.lenient().when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(StringUtils.repeat("X", 255))).thenReturn(false);
        org.mockito.Mockito.when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(submission.getToParties().iterator().next().getPartyIdType())).thenReturn(true);

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateToPartyIdForPModeMatch(submission));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("To PartyIdType" + DomibusStringUtilImpl.ERROR_MSG_STRING_LONGER_THAN_DEFAULT_STRING_LENGTH));

    }

    @Test
    void validateToRole_ToNull() {
        Submission submission = new Submission();
        submission.getToParties().add(new Submission.Party(StringUtils.repeat("X", 255), StringUtils.repeat("X", 256)));
        submission.setToRole(null);

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateToRoleForPModeMatch(submission));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("Mandatory field To Role is not provided."));

    }

    @Test
    void validateToRole_ToRoleBlank() {
        Submission submission = new Submission();
        submission.getToParties().add(new Submission.Party(StringUtils.repeat("X", 255), StringUtils.repeat("X", 256)));
        submission.setToRole("   ");

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateToRoleForPModeMatch(submission));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("Mandatory field To Role is not provided."));

    }

    @Test
    void validateToRole_ToRoleTooLong() {
        Submission submission = new Submission();
        submission.getToParties().add(new Submission.Party(StringUtils.repeat("X", 255), StringUtils.repeat("X", 256)));
        submission.setToRole(StringUtils.repeat("X", 256));
        org.mockito.Mockito.when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(submission.getToRole())).thenReturn(true);

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateToRoleForPModeMatch(submission));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("To Role" + DomibusStringUtilImpl.ERROR_MSG_STRING_LONGER_THAN_DEFAULT_STRING_LENGTH));

    }

    @Test
    void validateCollaborationInfo_CollaborationInfoNull() {
        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateCollaborationInfo(null));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("Mandatory field UserMessage/CollaborationInfo is not provided."));

    }

    @Test
    void validateService_ServiceBlank() {
        String value = "\t";
        String type = "\t";
        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateService(value, type));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("Mandatory field Service is not provided."));

    }

    @Test
    void validateService_ServiceTooLong() {
        String value = StringUtils.repeat("X", 256);
        String type = "\t";

        org.mockito.Mockito.when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(value)).thenReturn(true);

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateService(value, type));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("Service" + DomibusStringUtilImpl.ERROR_MSG_STRING_LONGER_THAN_DEFAULT_STRING_LENGTH));

    }

    @Test
    void validateService_ServiceTypeBlank() throws EbMS3Exception {
        String value = StringUtils.repeat("X", 255);
        String type = "\t";


        backendMessageValidatorObj.validateService(value, type);
    }

    @Test
    void validateService_ServiceTypeTooLong() {
        String value = StringUtils.repeat("X", 255);
        String type = StringUtils.repeat("X", 256);

        // the value is checked before the type, so it must be stubbed as within limits
        org.mockito.Mockito.lenient().when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(value)).thenReturn(false);
        org.mockito.Mockito.when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(type)).thenReturn(true);

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateService(value, type));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("ServiceType" + DomibusStringUtilImpl.ERROR_MSG_STRING_LONGER_THAN_DEFAULT_STRING_LENGTH));

    }

    @Test
    void validateAction_ActionBlank() {
        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateAction("\t"));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("Mandatory field Action is not provided."));
    }

    @Test
    void validateAction_ActionBlank2() {
        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateAction(null));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("Mandatory field Action is not provided."));
    }

    @Test
    void validateAction_ActionTooLong() {
        String action = StringUtils.repeat("X", 256);

        org.mockito.Mockito.when(domibusStringUtil.isTrimmedStringLengthLongerThanDefaultMaxLength(action)).thenReturn(true);

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateAction(action));
        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("Action" + DomibusStringUtilImpl.ERROR_MSG_STRING_LONGER_THAN_DEFAULT_STRING_LENGTH));

    }

    @Test
    void validateMessageIsUnique_notFound() {
        org.mockito.Mockito.when(userMessageLogDao.getMessageStatus("messageId", MSHRole.RECEIVING)).thenReturn(MessageStatus.READY_TO_PULL);

        DuplicateMessageException messageId = Assertions.assertThrows(DuplicateMessageException.class,
                () -> backendMessageValidatorObj.validateMessageIsUnique("messageId", MSHRole.RECEIVING));

        MatcherAssert.assertThat(messageId.getMessage(), CoreMatchers.containsString(MESSAGE_WITH_ID_STR + "messageId" + " and role " + MSHRole.RECEIVING + BackendMessageValidator.ALREADY_EXISTS_MESSAGE_IDENTIFIERS_MUST_BE_UNIQUE));

    }

    @Test
    void validateMessageIsUnique_ok() throws DuplicateMessageException {
        org.mockito.Mockito.when(userMessageLogDao.getMessageStatus("messageId", MSHRole.RECEIVING)).thenReturn(MessageStatus.NOT_FOUND);
        backendMessageValidatorObj.validateMessageIsUnique("messageId", MSHRole.RECEIVING);
    }

    @Test
    void validateSubmissionPayloadProperty_PayloadPropertyTooLong(@Mock Submission.TypedProperty payloadProperty) {
        String payloadPropertyValue = StringUtils.rightPad("TestString", 1025, "Test1");
        org.mockito.Mockito.when(payloadProperty.getValue()).thenReturn(payloadPropertyValue);
        org.mockito.Mockito.when(domibusStringUtil.isStringLengthLongerThan1024Chars(payloadPropertyValue)).thenReturn(true);

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class,
                () -> backendMessageValidatorObj.validateSubmissionPayloadProperty(payloadProperty, MSHRole.SENDING));
        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("PartProperty is too long (over 1024 characters)."));

    }

    @Test
    void validateSubmissionPayload_MoreThan28Attachments(@Mock Submission mockSubmission) {

        Set<Submission.Payload> payloadSet = new HashSet<>();
        for (int i = 0; i < (DomibusGeneralConstants.DOMIBUS_MAX_ATTACHMENT_COUNT + 1); i++) {
            Submission.Payload mockPayload = new Submission.Payload(Integer.toString(i), null, null, true, null, null);
            payloadSet.add(mockPayload);
        }

        org.mockito.Mockito.when(mockSubmission.getPayloads()).thenReturn(payloadSet);
        org.mockito.Mockito.when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PAYLOAD_LIMIT_28ATTACHMENTS_PER_MESSAGE)).thenReturn(true);

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class,
                () -> backendMessageValidatorObj.validateSubmissionPayload(mockSubmission, MSHRole.SENDING));

        MatcherAssert.assertThat(ebMS3Exception.getMessage(), CoreMatchers.containsString("Maximum number of attachments Domibus can accept in a message is 28."));

    }

    @Test
    void testValidateSubmissionPayloadIds_Safe() throws Exception {
        Submission submission = org.mockito.Mockito.mock(Submission.class);
        org.mockito.Mockito.when(submission.getMessageId()).thenReturn("messageId");
        Set<Submission.Payload> payloads = new HashSet<>();
        payloads.add(new Submission.Payload("cid:safe", null, null, false, null, null));
        org.mockito.Mockito.when(submission.getPayloads()).thenReturn(payloads);

        backendMessageValidatorObj.validateSubmissionPayloadIds(submission, MSHRole.SENDING);

        org.mockito.Mockito.verify(payloadIdValidator).validatePayloadId("cid:safe", "messageId", MSHRole.SENDING);
    }

    @Test
    void testValidateSubmissionPayloadIds_Unsafe() throws Exception {
        Submission submission = org.mockito.Mockito.mock(Submission.class);
        org.mockito.Mockito.when(submission.getMessageId()).thenReturn("messageId");
        Set<Submission.Payload> payloads = new HashSet<>();
        payloads.add(new Submission.Payload("cid:unsafe/path", null, null, false, null, null));
        org.mockito.Mockito.when(submission.getPayloads()).thenReturn(payloads);
        org.mockito.Mockito.doThrow(EbMS3Exception.class).when(payloadIdValidator).validatePayloadId("cid:unsafe/path", "messageId", MSHRole.SENDING);

        Assertions.assertThrows(EbMS3Exception.class, () -> backendMessageValidatorObj.validateSubmissionPayloadIds(submission, MSHRole.SENDING));
    }

    @Test
    void testValidateSubmissionPayloadIds_ValidationDisabled() throws Exception {
        Submission submission = org.mockito.Mockito.mock(Submission.class);
        org.mockito.Mockito.when(submission.getMessageId()).thenReturn("messageId");
        Set<Submission.Payload> payloads = new HashSet<>();
        payloads.add(new Submission.Payload("cid:safe", null, null, false, null, null));
        org.mockito.Mockito.when(submission.getPayloads()).thenReturn(payloads);

        backendMessageValidatorObj.validateSubmissionPayloadIds(submission, MSHRole.SENDING);

        org.mockito.Mockito.verify(payloadIdValidator).validatePayloadId("cid:safe", "messageId", MSHRole.SENDING);
    }
}
