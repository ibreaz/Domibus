package eu.domibus.core.monitoring;

import com.codahale.metrics.MetricRegistry;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.party.PartyService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.message.testservice.TestService;
import eu.domibus.messaging.MessagingProcessingException;
import eu.domibus.web.rest.ro.ConnectionMonitorRO;
import eu.domibus.web.rest.ro.TestServiceMessageInfoRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @since 4.2
 */
@Service
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ConnectionMonitoringServiceImplTest {

    @InjectMocks
    ConnectionMonitoringServiceImpl connectionMonitoringService;

    @Mock
    PartyService partyService;

    @Mock
    TestService testService;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    ConnectionMonitoringHelper connectionMonitoringHelper;

    @Mock
    MetricRegistry metricRegistry;

    @Test
    public void sendTestMessages_NotApplicable() throws IOException, MessagingProcessingException {
        String selfParty = "self";
        String partyId2 = "partyId2";

        connectionMonitoringService.sendTestMessages(() -> false);
        verify(testService, never()).submitTest(selfParty, partyId2);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void sendTestMessages_NotEnabled() throws IOException, MessagingProcessingException {
        String selfParty = "self";
        String partyId2 = "partyId2";
        when(connectionMonitoringService.isMonitoringEnabled()).thenReturn(true);
        when(partyService.findPushToPartyNamesForTest()).thenReturn(Arrays.asList(selfParty, partyId2));

        connectionMonitoringService.sendTestMessages(() -> false);
        verify(testService, never()).submitTest(selfParty, partyId2);
    }

    @Test
    public void testGetConnectionStatus() {
        // Given
        String senderPartyId = "senderPartyId";
        String partyId1 = "partyId1";
        String partyId2 = "partyId2";
        String enabledPair = "senderPartyId>partyId1";
        List<String> partyIds = Arrays.asList(partyId1, partyId2);

        TestServiceMessageInfoRO lastSent1 = new TestServiceMessageInfoRO() {
            {
                setMessageStatus(MessageStatus.ACKNOWLEDGED);
            }
        };
        TestServiceMessageInfoRO lastReceived1 = new TestServiceMessageInfoRO() {
            {
                setMessageStatus(MessageStatus.ACKNOWLEDGED);
            }
        };

        TestServiceMessageInfoRO lastSent2 = new TestServiceMessageInfoRO() {
            {
                setMessageStatus(MessageStatus.SEND_FAILURE);
            }
        };
        TestServiceMessageInfoRO lastReceived2 = new TestServiceMessageInfoRO() {
            {
                setMessageStatus(MessageStatus.ACKNOWLEDGED);
            }
        };
        when(testService.getLastTestSent(senderPartyId, partyId1)).thenReturn(lastSent1);
        when(testService.getLastTestReceived(senderPartyId, partyId1, null)).thenReturn(lastReceived1);
        when(testService.getLastTestSent(senderPartyId, partyId2)).thenReturn(lastSent2);
        when(testService.getLastTestReceived(senderPartyId, partyId2, null)).thenReturn(lastReceived2);
        when(partyService.findPushToPartyNamesForTest()).thenReturn(Arrays.asList(partyId1, partyId2));
        when(connectionMonitoringHelper.getMonitorEnabledParties()).thenReturn(Arrays.asList(enabledPair));

        // When
        Map<String, ConnectionMonitorRO> result = connectionMonitoringService.getConnectionStatus(senderPartyId, partyIds);

        // Then
        Assertions.assertEquals(result.size(), 2);

        Assertions.assertEquals(result.get(partyId1).isTestable(), true);
        Assertions.assertEquals(result.get(partyId1).isMonitored(), true);
        Assertions.assertEquals(result.get(partyId1).getStatus(), ConnectionMonitorRO.ConnectionStatus.OK);

        Assertions.assertEquals(result.get(partyId2).isTestable(), true);
        Assertions.assertEquals(result.get(partyId2).isMonitored(), false);
        Assertions.assertEquals(result.get(partyId2).getStatus(), ConnectionMonitorRO.ConnectionStatus.BROKEN);

    }

}
