package eu.domibus.core.message;

import eu.domibus.api.model.*;
import eu.domibus.messaging.MessageConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.*;

import static eu.domibus.core.message.UserMessageDefaultServiceHelperTest.PartyIdBuilder.aPartyId;
import static eu.domibus.core.message.UserMessageDefaultServiceHelperTest.PropertyBuilder.aProperty;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * @author Sebastian-Ion TINCU
 */

@ExtendWith(MockitoExtension.class)
public class UserMessageDefaultServiceHelperTest {

    public static final String ORIGINAL_SENDER = "sender";

    // public static final String FINAL_RECIPIENT = "receiver"; // Unused

    @InjectMocks
    private UserMessageDefaultServiceHelper userMessageDefaultServiceHelper;



    // private String partyTo; // Unused

    @Mock
    private UserMessage userMessage;




    @Test
    public void getProperties_noMsgProps() {
        // given
        org.mockito.Mockito.when(userMessage.getMessageProperties()).thenReturn(null);

        // when
        Map<String, String> properties = userMessageDefaultServiceHelper.getProperties(userMessage);

        // then
        assertEquals(0, properties.size());
    }

    @Test
    public void getProperties_noMsgProps2() {
        // given
        org.mockito.Mockito.when(userMessage.getMessageProperties()).thenReturn(new HashSet<>());

        // when
        Map<String, String> properties = userMessageDefaultServiceHelper.getProperties(userMessage);

        // then
        assertEquals(0, properties.size());
    }

    @Test
    public void getProperties_null() {
        // given
        UserMessage nullUserMessage = null;

        // when
        Map<String, String> properties = userMessageDefaultServiceHelper.getProperties(nullUserMessage);

        // then
        assertEquals(0, properties.size());
    }

    @Test
    public void getProperties() {
        // given
        Set<MessageProperty> props = new HashSet<>();
        props.add(aProperty().withName("dummy").withValue("dummy").build());
        props.add(aProperty().withName(MessageConstants.FINAL_RECIPIENT).withValue("recipient").build());
        props.add(aProperty().withName(MessageConstants.ORIGINAL_SENDER).withValue(ORIGINAL_SENDER).build());
        props.add(aProperty().withName("another_dummy").withValue("another_dummy").build());
        org.mockito.Mockito.when(userMessage.getMessageProperties()).thenReturn(props);

        // when
        Map<String, String> properties = userMessageDefaultServiceHelper.getProperties(userMessage);

        // then
        assertEquals("dummy", properties.get("dummy"));
        assertEquals("recipient", properties.get(MessageConstants.FINAL_RECIPIENT));
        assertEquals(ORIGINAL_SENDER, properties.get(MessageConstants.ORIGINAL_SENDER));
        assertEquals("another_dummy", properties.get("another_dummy"));
    }

    @Test
    public void returnsNullWhenRetrievingTheOriginalSenderAndTheUserMessageIsNull() {
        // when
        String result = userMessageDefaultServiceHelper.getOriginalSender(null);
        // then
        assertNull(result, "The original sender should have been null when the user message is null");
    }

    @Test
    public void returnsNullWhenRetrievingTheOriginalSenderForUserMessagesHavingNullMessageProperties() {
        org.mockito.Mockito.when(userMessage.getMessageProperties()).thenReturn(null);
        String result = userMessageDefaultServiceHelper.getOriginalSender(userMessage);
        assertNull(result, "The original sender should have been null when the user message has null message properties holder");
    }

    @Test
    public void returnsTheOriginalSenderPropertyValueIgnoringOtherPropertiesWhenRetrievingTheOriginalSenderForUserMessagesContainingTheCorrectProperty() {
        Set<MessageProperty> props = new HashSet<>();
        props.add(aProperty().withName("dummy").withValue("dummy").build());
        props.add(aProperty().withName(MessageConstants.FINAL_RECIPIENT).withValue("recipient").build());
        props.add(aProperty().withName(MessageConstants.ORIGINAL_SENDER).withValue(ORIGINAL_SENDER).build());
        props.add(aProperty().withName("another_dummy").withValue("another_dummy").build());
        org.mockito.Mockito.when(userMessage.getMessageProperties()).thenReturn(props);
        String result = userMessageDefaultServiceHelper.getOriginalSender(userMessage);
        assertEquals(ORIGINAL_SENDER, result, "The original sender should have been correctly set when the user message contains the original sender property");
    }

    @Test
    public void returnsNullWhenRetrievingTheFinalRecipientAndTheUserMessageIsNull() {
        String result = userMessageDefaultServiceHelper.getFinalRecipientValue(null);
        assertNull(result, "The final recipient should have been null when the user message is null");
    }

    @Test
    public void returnsNullWhenRetrievingTheFinalRecipientForUserMessagesHavingNullMessageProperties() {
        org.mockito.Mockito.when(userMessage.getMessageProperties()).thenReturn(null);
        String result = userMessageDefaultServiceHelper.getFinalRecipientValue(userMessage);
        assertNull(result, "The final recipient should have been null when the user message has null message properties holder");
    }

    @Test
    public void returnsTheFinalRecipientPropertyValueIgnoringOtherPropertiesWhenRetrievingTheFinalRecipientForUserMessagesContainingTheCorrectProperty() {
        Set<MessageProperty> props = new HashSet<>();
        props.add(aProperty().withName("dummy").withValue("dummy").build());
        props.add(aProperty().withName(MessageConstants.ORIGINAL_SENDER).withValue(ORIGINAL_SENDER).build());
        props.add(aProperty().withName(MessageConstants.FINAL_RECIPIENT).withValue("recipient").build());
        props.add(aProperty().withName("another_dummy").withValue("another_dummy").build());
        org.mockito.Mockito.when(userMessage.getMessageProperties()).thenReturn(props);
        String result = userMessageDefaultServiceHelper.getFinalRecipientValue(userMessage);
        assertEquals("recipient", result, "The final recipient should have been correctly set when the user message contains the final recipient property");
    }

    @Test
    public void returnsNullWhenRetrievingTheReceivingPartyForUserMessagesHavingNoPartyIdentifiersForTheReceivingParty() {
        org.mockito.Mockito.when(userMessage.getPartyInfo()).thenReturn(null);
        String result = userMessageDefaultServiceHelper.getPartyToValue(userMessage);
        assertNull(result, "The receiving party should have been null when the user message has no party identifiers for the receiving party");
    }

    @Test
    public void returnsFirsFoundPartyIdentifierWhenRetrievingTheReceivingPartyForUserMessagesHavingMultiplePartyIdentifiersForTheReceivingParty() {
        PartyInfo partyInfo = org.mockito.Mockito.mock(PartyInfo.class);
        To to = org.mockito.Mockito.mock(To.class);
        PartyId partyId = aPartyId().withValue("first").withType("type").build();
        org.mockito.Mockito.when(userMessage.getPartyInfo()).thenReturn(partyInfo);
        org.mockito.Mockito.when(partyInfo.getTo()).thenReturn(to);
        org.mockito.Mockito.when(to.getToPartyId()).thenReturn(partyId);
        String result = userMessageDefaultServiceHelper.getPartyToValue(userMessage);
        assertEquals("first", result, "The receiving party should have been found when the user message has party identifiers for the receiving party");
    }



    @Test
    public void getService() {
        ServiceEntity service = org.mockito.Mockito.mock(ServiceEntity.class);
        org.mockito.Mockito.when(userMessage.getService()).thenReturn(service);
        org.mockito.Mockito.when(service.getValue()).thenReturn("my service");
        String value = userMessageDefaultServiceHelper.getService(userMessage);
        assertEquals("my service", value);
    }

    @Test
    public void getAction() {
        org.mockito.Mockito.when(userMessage.getActionValue()).thenReturn("my action");
        String value = userMessageDefaultServiceHelper.getAction(userMessage);
        assertEquals("my action", value);
    }

    public static final class PropertyBuilder {

        private String value;
        private String name;


        private PropertyBuilder() {
        }

        public static PropertyBuilder aProperty() {
            return new PropertyBuilder();
        }

        public PropertyBuilder withValue(String value) {
            this.value = value;
            return this;
        }

        public PropertyBuilder withName(String name) {
            this.name = name;
            return this;
        }

        public MessageProperty build() {
            MessageProperty property = new MessageProperty();
            property.setValue(value);
            property.setName(name);
            // property.setType(type); // Removed unused field
            return property;
        }
    }

    public static final class PartyIdBuilder {
        private String value;
        private String type;

        private PartyIdBuilder() {
        }

        public static PartyIdBuilder aPartyId() {
            return new PartyIdBuilder();
        }

        public PartyIdBuilder withValue(String value) {
            this.value = value;
            return this;
        }
        public PartyIdBuilder withType(String type) {
            this.type = type;
            return this;
        }

        public PartyId build() {
            PartyId partyId = new PartyId();
            partyId.setValue(value);
            partyId.setType(type);
            return partyId;
        }
    }

}
