package eu.domibus.core.pmode.validation.validators;

import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.common.model.configuration.*;
import eu.domibus.core.pmode.validation.PModeValidationHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.*;

/**
 * @author Catalin Enache
 * @since 4.2
 */

@ExtendWith(MockitoExtension.class)
class PayloadProfilesValidatorTest {

    @InjectMocks
    PayloadProfilesValidator payloadProfilesValidator;

    @Mock
    PModeValidationHelper pModeValidationHelper;

    @Test
    void test_validate() {
        Configuration configuration = Mockito.mock(Configuration.class);
        BusinessProcesses businessProcesses = Mockito.mock(BusinessProcesses.class);
        Mockito.when(configuration.getBusinessProcesses()).thenReturn(businessProcesses);

        PayloadProfile payloadProfile = getPayloadProfile(20L);
        Set<PayloadProfile> payloadProfileList = Collections.singleton(payloadProfile);

        Mockito.when(businessProcesses.getPayloadProfiles()).thenReturn(payloadProfileList);
        Mockito.when(businessProcesses.getPayloads()).thenReturn(new HashSet<>());

        PayloadProfilesValidator spyValidator = Mockito.spy(payloadProfilesValidator);
        Mockito.doReturn(Collections.emptyList()).when(spyValidator).validatePayloadProfile(Mockito.eq(payloadProfile), Mockito.anySet());

        List<ValidationIssue> validate = spyValidator.validate(configuration);
        Assertions.assertEquals(0, validate.size());
        Mockito.verify(spyValidator).validatePayloadProfile(payloadProfile, new HashSet<>());
    }

    @Test
    void test_validateEmptyPayloadProfile() {
        Configuration configuration = Mockito.mock(Configuration.class);
        BusinessProcesses businessProcesses = Mockito.mock(BusinessProcesses.class);
        Mockito.when(configuration.getBusinessProcesses()).thenReturn(businessProcesses);
        Mockito.when(businessProcesses.getPayloadProfiles()).thenReturn(null);
        Mockito.when(businessProcesses.getPayloads()).thenReturn(new HashSet<>());

        List<ValidationIssue> validate = payloadProfilesValidator.validate(configuration);
        Assertions.assertEquals(0, validate.size());
        Mockito.verifyNoInteractions(pModeValidationHelper);
    }

    @Test
    void test_validatePayloadProfile() {
        List<Attachment> attachmentList = new ArrayList<>();
        PayloadProfile payloadProfile = getPayloadProfile(400L);
        Mockito.when(pModeValidationHelper.getAttributeValue(payloadProfile, "attachment", List.class)).thenReturn(attachmentList);
        List<ValidationIssue> validationIssues = payloadProfilesValidator.validatePayloadProfile(payloadProfile, new HashSet<>());
        Assertions.assertEquals(0, validationIssues.size());
        Mockito.verify(pModeValidationHelper).getAttributeValue(payloadProfile, "attachment", List.class);
    }

    @Test
    void test_validatePayloadProfile_MaxSizeNegative() {
        PayloadProfile payloadProfile = getPayloadProfile(-20L);
        List<Attachment> attachments = Collections.singletonList(getAttachment("businessContentAttachment"));
        Mockito.when(pModeValidationHelper.getAttributeValue(payloadProfile, "attachment", List.class)).thenReturn(attachments);
        Mockito.when(pModeValidationHelper.createValidationIssue(Mockito.anyString(), Mockito.nullable(String.class), Mockito.nullable(String.class), Mockito.nullable(String.class)))
                .thenReturn(Mockito.mock(ValidationIssue.class));
        List<ValidationIssue> validationIssues = payloadProfilesValidator.validatePayloadProfile(payloadProfile, Collections.singleton(getPayload("test payload")));
        Assertions.assertEquals(1, validationIssues.size());
        Mockito.verify(pModeValidationHelper).createValidationIssue(Mockito.anyString(), Mockito.nullable(String.class), Mockito.nullable(String.class), Mockito.nullable(String.class));
    }

    @Test
    void test_createIssue() {
        final String message = "message";
        final String name = "name";
        PayloadProfile payloadProfile = getPayloadProfile(20L);
        payloadProfilesValidator.createIssue(payloadProfile, name, message);
        Mockito.verify(pModeValidationHelper).createValidationIssue(message, name, payloadProfile.getName());
    }

    @Test
    void test_validatePayloadProfileCaseInsensitive() {
        List<Attachment> attachmentList = new ArrayList<>();
        attachmentList.add(getAttachment("businessContentAttachment"));
        Set<Payload> validPayloads = new HashSet<>();
        validPayloads.add(getPayload("BusinessContentAttachment"));
        PayloadProfile payloadProfile = getPayloadProfile(20L);
        Mockito.when(pModeValidationHelper.getAttributeValue(payloadProfile, "attachment", List.class)).thenReturn(attachmentList);
        List<ValidationIssue> validationIssues = payloadProfilesValidator.validatePayloadProfile(payloadProfile, validPayloads);
        Assertions.assertEquals(0, validationIssues.size());
        Mockito.verify(pModeValidationHelper).getAttributeValue(payloadProfile, "attachment", List.class);
    }

    @Test
    void test_validatePayloadProfileCaseRegex_ok() {
        List<Attachment> attachmentList = new ArrayList<>();
        attachmentList.add(getAttachment("businessContentAttachment"));
        attachmentList.add(getAttachment("message"));
        Set<Payload> validPayloads = new HashSet<>();
        validPayloads.add(getPayload("BusinessContentAttachment", "cid", "mimetype"));
        validPayloads.add(getPayload("message", "regex(.*)", "regex(.*)"));
        PayloadProfile payloadProfile = getPayloadProfile(20L);
        Mockito.when(pModeValidationHelper.getAttributeValue(payloadProfile, "attachment", List.class)).thenReturn(attachmentList);
        List<ValidationIssue> validationIssues = payloadProfilesValidator.validatePayloadProfile(payloadProfile, validPayloads);
        Assertions.assertEquals(0, validationIssues.size());
        Mockito.verify(pModeValidationHelper).getAttributeValue(payloadProfile, "attachment", List.class);
    }

    @Test
    void test_validatePayloadProfileCaseRegex_nok() {
        List<Attachment> attachmentList = new ArrayList<>();
        attachmentList.add(getAttachment("businessContentAttachment"));
        attachmentList.add(getAttachment("message"));
        attachmentList.add(getAttachment("message2"));
        Set<Payload> validPayloads = new HashSet<>();
        validPayloads.add(getPayload("BusinessContentAttachment", "cid", "mimetype"));
        validPayloads.add(getPayload("message", "regex(.*)", "regex(.*)"));
        validPayloads.add(getPayload("message2", "regex(.*)", "regex(.*)"));
        PayloadProfile payloadProfile = getPayloadProfile(20L);
        Mockito.when(pModeValidationHelper.getAttributeValue(payloadProfile, "attachment", List.class)).thenReturn(attachmentList);
        // both regex issues go through the three-argument overload
        Mockito.when(pModeValidationHelper.createValidationIssue(Mockito.anyString(), Mockito.nullable(String.class), Mockito.nullable(String.class)))
                .thenReturn(Mockito.mock(ValidationIssue.class));
        List<ValidationIssue> validationIssues = payloadProfilesValidator.validatePayloadProfile(payloadProfile, validPayloads);
        Assertions.assertEquals(2, validationIssues.size());
        Mockito.verify(pModeValidationHelper).getAttributeValue(payloadProfile, "attachment", List.class);
        Mockito.verify(pModeValidationHelper, Mockito.times(2)).createValidationIssue(Mockito.anyString(), Mockito.nullable(String.class), Mockito.nullable(String.class));
    }

    private PayloadProfile getPayloadProfile(Long value) {
        PayloadProfile payloadProfile = new PayloadProfile();
        payloadProfile.setMaxSize(value);
        return payloadProfile;
    }

    private Attachment getAttachment(String attachment1) {
        Attachment attachment = new Attachment();
        attachment.setName(attachment1);
        return attachment;
    }

    private Payload getPayload(String businessContentAttachment) {
        return getPayload(businessContentAttachment, "cid", "mimetype");
    }

    private Payload getPayload(String businessContentAttachment, String cid, String mimeType) {
        Payload payload = new Payload();
        payload.setName(businessContentAttachment);
        payload.setCid(cid);
        payload.setMimeType(mimeType);
        return payload;
    }
}
