package eu.domibus.core.message;

import eu.domibus.api.datasource.AutoCloseFileDataSource;
import eu.domibus.api.model.*;
import eu.domibus.api.model.splitandjoin.MessageFragmentEntity;
import eu.domibus.api.model.splitandjoin.MessageGroupEntity;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.usermessage.domain.CollaborationInfo;
import eu.domibus.api.usermessage.domain.MessageInfo;
import eu.domibus.api.usermessage.domain.PartProperties;
import eu.domibus.api.usermessage.domain.PayloadInfo;
import eu.domibus.core.message.dictionary.*;
import eu.domibus.core.message.splitandjoin.SplitAndJoinFragmentMetadata;
import eu.domibus.core.payload.persistence.DomibusPayloadManagerSpiProviderImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import jakarta.activation.DataHandler;
import java.io.File;
import java.util.Date;
import java.util.HashSet;


@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
public class UserMessageDefaultFactoryTest {

    @InjectMocks
    UserMessageDefaultFactory userMessageDefaultFactory;

    @Mock
    protected AgreementDictionaryService agreementDictionaryService;
    @Mock
    protected ActionDictionaryService actionDictionaryService;
    @Mock
    protected ServiceDictionaryService serviceDictionaryService;
    @Mock
    protected PartyRoleDictionaryService partyRoleDictionaryService;
    @Mock
    protected PartyIdDictionaryService partyIdDictionaryService;

    @Test
    @Disabled("EDELIVERY-16641")
    public void createUserMessageFragmentTest() {
        UserMessage sourceMessage = mock(UserMessage.class);
        MessageInfo messageInfo = mock(MessageInfo.class);
        MessageGroupEntity messageGroupEntity = mock(MessageGroupEntity.class);
        MessageFragmentEntity messageFragmentEntity = mock(MessageFragmentEntity.class);
        ActionEntity actionEntity = mock(ActionEntity.class);
        AgreementRefEntity agreementRef = mock(AgreementRefEntity.class);
        PartyInfo partyInfo = mock(PartyInfo.class);
        MessageProperty messageProperty = mock(MessageProperty.class);
        Long fragmentNumber = 1L;
        String fragmentFile = "fragmentFile";
        HashSet<MessageProperty> messageProperties = new HashSet<>();
        messageProperties.add(messageProperty);

        when(sourceMessage.getMessageId()).thenReturn("messageId");
        when(sourceMessage.getRefToMessageId()).thenReturn("refToMessageId");
        when(sourceMessage.getTimestamp()).thenReturn(new Date());
        when(sourceMessage.getActionValue()).thenReturn("action");
        when(sourceMessage.getConversationId()).thenReturn("conversationId");
        when(sourceMessage.getAgreementRef()).thenReturn(agreementRef);
        when(agreementRef.getValue()).thenReturn("agreementRef");
        when(agreementRef.getType()).thenReturn("agreementType");
        when(agreementDictionaryService.findOrCreateAgreement("agreementRef", "agreementType")).thenReturn(agreementRef);
        when(actionDictionaryService.findOrCreateAction("action")).thenReturn(actionEntity);
        ServiceEntity serviceEntity = mock(ServiceEntity.class);
        when(sourceMessage.getService()).thenReturn(serviceEntity);
        when(serviceEntity.getValue()).thenReturn("service");
        when(serviceEntity.getType()).thenReturn("serviceType");
        when(serviceDictionaryService.findOrCreateService("service", "serviceType")).thenReturn(serviceEntity);
        when(sourceMessage.getPartyInfo()).thenReturn(partyInfo);
        when(sourceMessage.getMessageProperties()).thenReturn(messageProperties);
        when(userMessageDefaultFactory.createPartyInfo(partyInfo)).thenReturn(partyInfo);
        when(userMessageDefaultFactory.createMessageProperties(messageProperties)).thenReturn(messageProperties);

        userMessageDefaultFactory.createUserMessageFragment(sourceMessage, messageGroupEntity, fragmentNumber, fragmentFile);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void cloneUserMessageFragmentTest() {
        UserMessage userMessageFragment = mock(UserMessage.class);
        MessageInfo messageInfo = mock(MessageInfo.class);
        CollaborationInfo collaborationInfo = mock(CollaborationInfo.class);
        PartyInfo partyInfo = mock(PartyInfo.class);
        MessageProperty messageProperty = mock(MessageProperty.class);
        HashSet<MessageProperty> msgProperties = new HashSet<>();
        msgProperties.add(messageProperty);

        when(userMessageFragment.getPartyInfo()).thenReturn(partyInfo);
        when(userMessageFragment.getMessageProperties()).thenReturn(msgProperties);

        userMessageDefaultFactory.cloneUserMessageFragment(userMessageFragment);
        // No verifications needed as original test had empty Verifications
    }

    @Test
    public void createMessageFragmentEntityTest() {
        MessageGroupEntity messageGroupEntity = mock(MessageGroupEntity.class);
        Long fragmentNumber = 1L;
        Assertions.assertNotNull(userMessageDefaultFactory.createMessageFragmentEntity(messageGroupEntity, fragmentNumber));
    }

    @Test
    public void createPartyInfoTest() {
        PartyInfo source = mock(PartyInfo.class);
        From from = mock(From.class);
        PartyId party = mock(PartyId.class);
        To to = mock(To.class);
        PartyRole partyRole = mock(PartyRole.class);

        when(source.getFrom()).thenReturn(from);
        when(from.getRoleValue()).thenReturn("FromRole");
        when(partyRoleDictionaryService.findOrCreateRole("FromRole")).thenReturn(partyRole);
        when(from.getFromPartyId()).thenReturn(party);
        when(party.getValue()).thenReturn("partyValue");
        when(party.getType()).thenReturn("PartyType");
        when(partyIdDictionaryService.findOrCreateParty("partyValue", "PartyType")).thenReturn(party);
        when(source.getTo()).thenReturn(to);
        when(to.getRoleValue()).thenReturn("ToRole");
        when(partyRoleDictionaryService.findOrCreateRole("ToRole")).thenReturn(partyRole);
        when(to.getToPartyId()).thenReturn(party);
        when(partyIdDictionaryService.findOrCreateParty("partyValue", "PartyType")).thenReturn(party);

        Assertions.assertNotNull(userMessageDefaultFactory.createPartyInfo(source));
    }

}
