package eu.domibus.core.message;

import eu.domibus.api.datasource.AutoCloseFileDataSource;
import eu.domibus.api.model.*;
import eu.domibus.api.model.splitandjoin.MessageFragmentEntity;
import eu.domibus.api.model.splitandjoin.MessageGroupEntity;
import eu.domibus.api.multitenancy.DomainContextProvider;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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
    public void createMessageFragmentEntityTest() {
        MessageGroupEntity messageGroupEntity = mock(MessageGroupEntity.class);
        Long fragmentNumber = 1L;
        Assertions.assertNotNull(userMessageDefaultFactory.createMessageFragmentEntity(messageGroupEntity, fragmentNumber));
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMPC", "urn:example:pull:custom"})
    public void cloneUserMessageFragmentPreservesMpc(String mpcValue) {
        UserMessage fragment = new UserMessage();
        MpcEntity mpc = new MpcEntity();
        mpc.setValue(mpcValue);
        fragment.setMpc(mpc);
        fragment.setService(new ServiceEntity());
        fragment.setPartyInfo(new PartyInfo());
        fragment.setMessageProperties(new HashSet<>());

        UserMessage clone = userMessageDefaultFactory.cloneUserMessageFragment(fragment);

        Assertions.assertEquals(mpcValue, clone.getMpcValue());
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
