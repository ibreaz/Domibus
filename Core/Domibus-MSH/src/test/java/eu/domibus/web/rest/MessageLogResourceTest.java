package eu.domibus.web.rest;

import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.util.DateUtil;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.message.MessagesLogInternalService;
import eu.domibus.core.csv.CsvServiceImpl;
import eu.domibus.core.message.testservice.TestService;
import eu.domibus.core.message.testservice.TestServiceException;
import eu.domibus.web.rest.ro.LatestIncomingMessageRequestRO;
import eu.domibus.web.rest.ro.LatestOutgoingMessageRequestRO;
import eu.domibus.web.rest.ro.TestServiceMessageInfoRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.ResponseEntity;

import static org.mockito.Mockito.when;

/**
 * @author Tiago Miguel
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageLogResourceTest {

    @InjectMocks
    MessageLogResource messageLogResource;

    @Mock
    TestService testService;

    @Mock
    DateUtil dateUtil;

    @Mock
    MessagesLogInternalService messagesLogService;

    @Mock
    DomibusConfigurationService domibusConfigurationService;

    @Mock
    CsvServiceImpl csvServiceImpl;

    @Mock
    RequestFilterUtils requestFilterUtils;

    @Test
    public void testGetLastTestSent(@Mock TestServiceMessageInfoRO testServiceMessageInfoResult) throws TestServiceException {
        // Given
        String partyId = "test";
        String senderPartyId = "senderPartyId";
        when(testService.getLastTestSentWithErrors(senderPartyId, partyId)).thenReturn(testServiceMessageInfoResult);

        // When
        ResponseEntity<TestServiceMessageInfoRO> lastTestSent = messageLogResource.getLastTestSent(
                new LatestOutgoingMessageRequestRO() {
                    {
                        setPartyId(partyId);
                        setSenderPartyId(senderPartyId);
                    }
                });
        // Then
        TestServiceMessageInfoRO testServiceMessageInfoRO = lastTestSent.getBody();
        Assertions.assertEquals(testServiceMessageInfoResult.getPartyId(), testServiceMessageInfoRO.getPartyId());
    }

    @Test
    void testGetLastTestSent_NotFound() throws TestServiceException {
        // Given
        String partyId = "partyId";
        String senderPartyId = "senderPartyId";
        when(testService.getLastTestSentWithErrors(senderPartyId, partyId)).thenThrow(new TestServiceException("No User Message found. Error Details in error log"));

        // When
        Assertions.assertThrows(TestServiceException. class, () -> messageLogResource.getLastTestSent(
                new LatestOutgoingMessageRequestRO() {
                    {
                        setPartyId(partyId);
                        setSenderPartyId(senderPartyId);
                    }
                }));
    }

    @Test
    public void testGetLastTestReceived(@Mock TestServiceMessageInfoRO testServiceMessageInfoResult, @Mock Party party) throws TestServiceException {
        // Given
        String partyId = "partyId";
        String userMessageId = "userMessageId";
        String senderPartyId = "senderPartyId";
        when(testService.getLastTestReceivedWithErrors(senderPartyId, partyId, userMessageId)).thenReturn(testServiceMessageInfoResult);

        // When
        ResponseEntity<TestServiceMessageInfoRO> lastTestReceived = messageLogResource.getLastTestReceived(
                new LatestIncomingMessageRequestRO() {
                    {
                        setPartyId(partyId);
                        setSenderPartyId(senderPartyId);
                        setUserMessageId(userMessageId);
                    }
                });
        // Then
        TestServiceMessageInfoRO testServiceMessageInfoRO = lastTestReceived.getBody();
        Assertions.assertEquals(testServiceMessageInfoRO.getPartyId(), testServiceMessageInfoResult.getPartyId());
        Assertions.assertEquals(testServiceMessageInfoRO.getAccessPoint(), party.getEndpoint());
    }

    @Test
    void testGetLastTestReceived_NotFound() throws TestServiceException {
        // Given
        String partyId = "partyId";
        String senderPartyId = "senderPartyId";
        String userMessageId = "userMessageId";
        when(testService.getLastTestReceivedWithErrors(senderPartyId, partyId, userMessageId)).thenThrow(new TestServiceException("Error Details in error log"));

        Assertions.assertThrows(TestServiceException. class, () -> messageLogResource.getLastTestReceived(
                new LatestIncomingMessageRequestRO() {
                    {
                        setPartyId(partyId);
                        setSenderPartyId(senderPartyId);
                        setUserMessageId(userMessageId);
                    }
                }));
    }
}
