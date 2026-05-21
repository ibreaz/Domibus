package eu.domibus.web.rest;

import eu.domibus.api.party.PartyService;
import eu.domibus.core.converter.PartyCoreMapper;
import eu.domibus.core.message.MessageExchangeService;
import eu.domibus.core.message.testservice.TestService;
import eu.domibus.core.monitoring.ConnectionMonitoringService;
import eu.domibus.core.plugin.handler.MessageSubmitterImpl;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.messaging.MessagingProcessingException;
import eu.domibus.web.rest.ro.TestServiceRequestRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.mockito.Mockito.when;


/**
 * @author Tiago Miguel
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class TestServiceResourceTest {

    @InjectMocks
    TestingResource testServiceResource;

    @Mock
    TestService testService;

    @Mock
    PartyService partyService;

    @Mock
    MessageSubmitterImpl messageSubmitter;

    @Mock
    PModeProvider pModeProvider;

    @Mock
    ConnectionMonitoringService connectionMonitoringService;

    @Mock
    PartyCoreMapper partyCoreMapper;

    @Mock
    MessageExchangeService messageExchangeService;

    @Test
    public void testGetTestParties() {
        // Given
        List<String> testPartiesList = new ArrayList<>();
        testPartiesList.add("testParty1");
        testPartiesList.add("testParty2");
        when(partyService.findPushToPartyNamesForTest()).thenReturn(testPartiesList);

        // When
        List<String> testParties = testServiceResource.getTestParties();

        // Then
        Assertions.assertEquals(testPartiesList, testParties);
    }

    @Test
    public void testSubmitTest() throws IOException, MessagingProcessingException {
        // Given
        TestServiceRequestRO testServiceRequestRO = new TestServiceRequestRO();
        testServiceRequestRO.setSender("sender");
        testServiceRequestRO.setReceiver("receiver");
        when(testService.submitTest(testServiceRequestRO.getSender(), testServiceRequestRO.getReceiver())).thenReturn("test");

        // When
        String submitTest = testServiceResource.submitTest(testServiceRequestRO);

        // Then
        Assertions.assertEquals("test", submitTest);
    }

    @Test
    public void testSubmitTestDynamicDiscoveryMessage() throws IOException, MessagingProcessingException {
        // Given
        TestServiceRequestRO testServiceRequestRO = new TestServiceRequestRO();
        testServiceRequestRO.setSender("sender");
        testServiceRequestRO.setReceiver("receiver");
        testServiceRequestRO.setReceiverType("receiverType");
        testServiceRequestRO.setServiceType("servicetype");
        when(testService.submitTestDynamicDiscovery(testServiceRequestRO.getSender(), testServiceRequestRO.getReceiver(), testServiceRequestRO.getReceiverType())).thenReturn("dynamicdiscovery");

        // When
        String submitTestDynamicDiscovery = testServiceResource.submitTestDynamicDiscovery(testServiceRequestRO);

        // Then
        Assertions.assertEquals("dynamicdiscovery", submitTestDynamicDiscovery);
    }
}
