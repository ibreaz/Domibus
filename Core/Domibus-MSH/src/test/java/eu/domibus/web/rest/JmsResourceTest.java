package eu.domibus.web.rest;

import eu.domibus.api.exceptions.RequestValidationException;
import eu.domibus.api.jms.JMSDestination;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.jms.MessagesActionRequest;
import eu.domibus.core.audit.AuditService;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.csv.CsvServiceImpl;
import eu.domibus.jms.spi.InternalJMSException;
import eu.domibus.web.rest.error.ErrorHandlerService;
import eu.domibus.web.rest.ro.DestinationsResponseRO;
import eu.domibus.web.rest.ro.MessagesActionRequestRO;
import eu.domibus.web.rest.ro.MessagesActionResponseRO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.Arrays;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * @author Tiago Miguel
 * @since 3.3
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
public class JmsResourceTest {

    public static final List<String> MESSAGES_IDS = Arrays.asList("message1", "message2");
    public static final String DOMIBUS_QUEUE_1 = "domibus.queue1";
    public static final String SOURCE_1 = "source1";

    @Mock
    private MessagesActionRequestRO messagesActionRequestRO;

    @Mock
    private MessagesActionRequest messagesActionRequest;

    @Mock
    private JMSManager jmsManager;

    @Mock
    private AuditService auditService;

    @Mock
    private CsvServiceImpl csvServiceImpl;

    @Mock
    private ErrorHandlerService errorHandlerService;

    @Mock
    private DomibusCoreMapper coreMapper;

    @InjectMocks
    private JmsResource jmsResource;

    @Test
    public void testDestinations() {
        SortedMap<String, JMSDestination> dests = new TreeMap<>();
        Mockito.when(jmsManager.getDestinations()).thenReturn(dests);

        DestinationsResponseRO destinations = jmsResource.destinations();

        Assertions.assertNotNull(destinations);
        Assertions.assertEquals(dests, destinations.getJmsDestinations());

        Mockito.verify(jmsManager).getDestinations();
        Mockito.verifyNoMoreInteractions(jmsManager);
    }

    @Test
    public void testAction_wrongAction() {
        Mockito.when(messagesActionRequestRO.getAction()).thenReturn(null);

        Assertions.assertThrows(RequestValidationException.class, () -> {
            jmsResource.action(messagesActionRequestRO);
        });

        Mockito.verify(messagesActionRequestRO).getAction();
        Mockito.verifyNoMoreInteractions(jmsManager);
    }

    @Test
    public void testActionMove_ok() {
        Mockito.when(messagesActionRequestRO.getSelectedMessages()).thenReturn(MESSAGES_IDS);
        Mockito.when(messagesActionRequestRO.getAction()).thenReturn(MessagesActionRequestRO.Action.MOVE);
        Mockito.when(messagesActionRequestRO.getDestination()).thenReturn(DOMIBUS_QUEUE_1);
        Mockito.when(messagesActionRequestRO.getSource()).thenReturn(SOURCE_1);

        MessagesActionResponseRO responseEntity = jmsResource.action(messagesActionRequestRO);

        Assertions.assertNotNull(responseEntity);
        Assertions.assertEquals("Success", responseEntity.getOutcome());

        Mockito.verify(jmsManager, Mockito.times(1)).moveMessages(SOURCE_1, DOMIBUS_QUEUE_1, MESSAGES_IDS.toArray(new String[0]));
    }

    @Test
    public void testActionRemove() {
        Mockito.when(messagesActionRequestRO.getSelectedMessages()).thenReturn(MESSAGES_IDS);
        Mockito.when(messagesActionRequestRO.getAction()).thenReturn(MessagesActionRequestRO.Action.REMOVE);
        Mockito.when(messagesActionRequestRO.getSource()).thenReturn("source1");

        MessagesActionResponseRO responseEntity = jmsResource.action(messagesActionRequestRO);

        Assertions.assertNotNull(responseEntity);
        Assertions.assertEquals("Success", responseEntity.getOutcome());

        Mockito.verify(jmsManager, Mockito.times(1)).deleteMessages(Mockito.eq("source1"), Mockito.any(String[].class));
    }

    @Test
    public void testActionRemove_InternalJMSException() {
        Mockito.when(messagesActionRequestRO.getSelectedMessages()).thenReturn(Arrays.asList("message1", "message2"));
        Mockito.when(messagesActionRequestRO.getAction()).thenReturn(MessagesActionRequestRO.Action.REMOVE);
        Mockito.when(messagesActionRequestRO.getSource()).thenReturn("source1");
        Mockito.doThrow(new InternalJMSException()).when(jmsManager).deleteMessages(Mockito.eq("source1"), Mockito.any(String[].class));

        Assertions.assertThrows(InternalJMSException.class, () -> {
            jmsResource.action(messagesActionRequestRO);
        });

        Mockito.verify(jmsManager, Mockito.times(1)).deleteMessages(Mockito.eq("source1"), Mockito.any(String[].class));
    }

}
