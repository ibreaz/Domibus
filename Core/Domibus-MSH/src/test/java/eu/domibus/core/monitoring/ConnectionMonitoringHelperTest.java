package eu.domibus.core.monitoring;

import eu.domibus.api.party.PartyService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.pmode.provider.PModeProvider;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Arrays;
import java.util.List;

import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ConnectionMonitoringHelperTest {

    @InjectMocks
    ConnectionMonitoringHelper connectionMonitoringHelper;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    PartyService partyService;

    @Mock
    PModeProvider pModeProvider;

    @Test
    public void transformToNewFormatTest() {
        String selfParty = "self";
        String partyId1 = "partyId1";
        String partyId2 = "partyId2";
        String enabledPair = "self>partyId1,self>partyId2";
        List<String> senderPartyIds = Arrays.asList(selfParty);
        List<String> destinationPartyIds = Arrays.asList(partyId1, partyId2);
        when(partyService.getGatewayPartyIdentifier()).thenReturn(selfParty);
        when(partyService.getGatewayPartyIdentifiers()).thenReturn(senderPartyIds);
        when(partyService.findPushToPartyNamesForTest()).thenReturn(destinationPartyIds);

        String res = connectionMonitoringHelper.fixParties(Arrays.asList(partyId1, partyId2));
        Assertions.assertEquals(enabledPair, res);
    }
}
