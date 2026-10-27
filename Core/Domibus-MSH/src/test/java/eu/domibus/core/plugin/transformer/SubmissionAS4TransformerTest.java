package eu.domibus.core.plugin.transformer;

import eu.domibus.api.model.PartyRole;
import eu.domibus.api.model.PartyInfo;
import eu.domibus.api.model.To;
import eu.domibus.api.model.From;
import eu.domibus.api.model.ServiceEntity;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PartProperty;
import eu.domibus.api.model.PartyId;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.generator.id.MessageIdGenerator;
import eu.domibus.core.message.dictionary.*;
import eu.domibus.core.plugin.handler.BackendMessageValidator;
import eu.domibus.plugin.Submission;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.File;
import java.util.*;

import static org.mockito.Mockito.spy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Ion Perpegel, Catalin Enache
 * @since 4.0.1
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class SubmissionAS4TransformerTest {

    @Mock
    private MessageIdGenerator messageIdGenerator;

    @Mock
    private MpcDictionaryService mpcDictionaryService;

    @Mock
    private MessagePropertyDictionaryService messagePropertyDictionaryService;

    @Mock
    private ServiceDictionaryService serviceDictionaryService;

    @Mock
    private ActionDictionaryService actionDictionaryService;

    @Mock
    private AgreementDictionaryService agreementDictionaryService;

    @Mock
    private PartyIdDictionaryService partyIdDictionaryService;

    @Mock
    private PartyRoleDictionaryService partyRoleDictionaryService;

    @Mock
    private PartPropertyDictionaryService partPropertyDictionaryService;

    @Mock
    MshRoleDao mshRoleDao;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private BackendMessageValidator backendMessageValidator;

    @InjectMocks
    private SubmissionAS4Transformer submissionAS4Transformer;

    @Test
    public void testTransformFromSubmission_generated(final @Mock Submission submission) {
        String generatedConvId = "guid";
        when(messageIdGenerator.generateMessageId()).thenReturn(generatedConvId);
        when(submission.getConversationId()).thenReturn(null);

        String conversationId = submissionAS4Transformer.transformFromSubmission(submission).getConversationId();
        Assertions.assertEquals(generatedConvId, conversationId);
    }

    @Test
    public void testTransformFromSubmission_empty(final @Mock Submission submission) {
        String generatedConvId = "guid";
        when(messageIdGenerator.generateMessageId()).thenReturn(generatedConvId);
        when(submission.getConversationId()).thenReturn(StringUtils.EMPTY);

        String conversationId = submissionAS4Transformer.transformFromSubmission(submission).getConversationId();
        Assertions.assertEquals(StringUtils.EMPTY, conversationId);

    }

    @Test
    public void testTransformFromSubmission_submitted(final @Mock Submission submission) {
        String submittedConvId = "submittedConvId";
        String generatedConvId = "guid";
        when(messageIdGenerator.generateMessageId()).thenReturn(generatedConvId);
        when(submission.getConversationId()).thenReturn(submittedConvId);

        String conversationId = submissionAS4Transformer.transformFromSubmission(submission).getConversationId();
        Assertions.assertEquals(submittedConvId, conversationId);
    }

    @Test
    public void testTransformFromMessaging_NotNullUserMessage_TransformationOK(final @Mock UserMessage userMessage) {

        final String action = "TC1Leg1";
        final String service = "bdx:noprocess";
        final String serviceType = "tc1";
        final String fromRole = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender";
        final String toRole = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/receiver";

        // the transformer reads the action and service off the user message
        ServiceEntity serviceEntity = new ServiceEntity();
        serviceEntity.setValue(service);
        serviceEntity.setType(serviceType);
        when(userMessage.getActionValue()).thenReturn(action);
        when(userMessage.getService()).thenReturn(serviceEntity);


        final PartInfo partInfo = new PartInfo();
        final String fileNameWithoutPath = createFileName();
        partInfo.setFileName(createFileNameWithFullPath(fileNameWithoutPath));

        final Set<PartyId> fromPartyIdSet = createPartyId("domibus-blue");

        final Set<PartyId> toPartyIdSet = createPartyId("domibus-red");

        PartyInfo partyInfo = new PartyInfo();
        From from = new From();
        from.setFromPartyId(fromPartyIdSet.iterator().next());
        PartyRole fromPartyRole = new PartyRole();
        fromPartyRole.setValue(fromRole);
        from.setFromRole(fromPartyRole);
        To to = new To();
        to.setToPartyId(toPartyIdSet.iterator().next());
        PartyRole toPartyRole = new PartyRole();
        toPartyRole.setValue(toRole);
        to.setToRole(toPartyRole);
        partyInfo.setFrom(from);
        partyInfo.setTo(to);
        when(userMessage.getPartyInfo()).thenReturn(partyInfo);

        SubmissionAS4Transformer spyTransformer = spy(submissionAS4Transformer);

        final Submission submission = spyTransformer.transformFromMessaging(userMessage, Collections.singletonList(partInfo));
        Assertions.assertNotNull(submission);

        ArgumentCaptor<Submission> submissionCaptor = ArgumentCaptor.forClass(Submission.class);
        ArgumentCaptor<PartInfo> partInfoCaptor = ArgumentCaptor.forClass(PartInfo.class);
        verify(spyTransformer).addPayload(submissionCaptor.capture(), partInfoCaptor.capture());
        Assertions.assertNotNull(submissionCaptor.getValue());
        Assertions.assertNotNull(partInfoCaptor.getValue());
    }


    @Test
    public void testAddPayload() {
        final String fileNameWithoutPath = createFileName();
        final String fileNameFull = createFileNameWithFullPath(fileNameWithoutPath);

        final Submission submission = new Submission();
        final PartInfo partInfo = new PartInfo();

        HashSet<PartProperty> partProperties1 = new HashSet<>();
        PartProperty property = new PartProperty();
        property.setValue("MimeType");
        property.setName("text/xml");
        property.setType("string");
        partProperties1.add(property);
        partInfo.setPartProperties(partProperties1);
        partInfo.setFileName(fileNameFull);

        //tested method
        submissionAS4Transformer.addPayload(submission, partInfo);

        Assertions.assertNotNull(submission);
        Assertions.assertEquals(1, submission.getPayloads().size());
        Submission.Payload payload = submission.getPayloads().iterator().next();
        Assertions.assertEquals(2, payload.getPayloadProperties().size());
        Iterator<Submission.TypedProperty> typedProperties = payload.getPayloadProperties().iterator();
        Submission.TypedProperty typedProperty = typedProperties.next();
        Submission.TypedProperty typedProperty2 = typedProperties.next();

        Assertions.assertEquals("text/xml", typedProperty.getKey());
        Assertions.assertEquals("MimeType", typedProperty.getValue());

        Assertions.assertEquals("FileName", typedProperty2.getKey());
        Assertions.assertEquals(fileNameWithoutPath, typedProperty2.getValue());

    }


    @Test
    public void testTransformFromMessaging_NullUserMessage_TransformationNOK() {

        final UserMessage userMessage = null;

        final Submission submission = submissionAS4Transformer.transformFromMessaging(userMessage, null);
        Assertions.assertNotNull(submission);
    }

    private String createFileName() {
        return UUID.randomUUID() + ".payload";
    }

    private String createFileNameWithFullPath(String fileNameWithoutPath) {
        return File.separator + "domibus" + File.separator + "payloads" + File.separator + fileNameWithoutPath;
    }

    private Set<PartyId> createPartyId(String partyIdValue) {
        final PartyId partyId = new PartyId();
        partyId.setValue(partyIdValue);
        partyId.setType("urn:oasis:names:tc:ebcore:partyid-type:unregistered");
        return Collections.singleton(partyId);
    }
}
