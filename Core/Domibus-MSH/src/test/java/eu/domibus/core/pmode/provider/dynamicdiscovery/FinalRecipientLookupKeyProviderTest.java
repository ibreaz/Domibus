package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.crypto.SecurityProviderService;
import eu.domibus.api.model.ActionEntity;
import eu.domibus.api.model.ServiceEntity;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.core.message.UserMessageServiceHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.Mockito.when;

/**
 * Verifies the readable FINAL_RECIPIENT lookup context and the key derived from it: one context per final
 * recipient, document type and process, readable by an operator and never equal for two different contexts.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class FinalRecipientLookupKeyProviderTest {

    private static final String FINAL_RECIPIENT = "0208:1234";

    private static final String FINAL_RECIPIENT_TYPE = "iso6523-actorid-upis";

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private UserMessageServiceHelper userMessageServiceHelper;

    @Mock
    private SecurityProviderService securityProviderService;

    private FinalRecipientLookupKeyProvider finalRecipientLookupKeyProvider;

    /** Uses the default domain; each test supplies the final recipient of its own message. */
    @BeforeEach
    void setUp() {
        finalRecipientLookupKeyProvider = new FinalRecipientLookupKeyProvider(domainContextProvider, userMessageServiceHelper, securityProviderService);
        when(domainContextProvider.getCurrentDomain()).thenReturn(new Domain("default", "default"));
    }

    /** The context lists every value that distinguishes one SMP lookup from another, in plain text. */
    @Test
    void lookupContextIsReadable() {
        final UserMessage invoice = buildMessage(FINAL_RECIPIENT, FINAL_RECIPIENT_TYPE, "TC1Leg1", "bdx:noprocess", "tc1");

        final String lookupContext = finalRecipientLookupKeyProvider.getLookupContext(invoice);

        assertEquals("FINAL_RECIPIENT | default | 0208:1234 | iso6523-actorid-upis | TC1Leg1 | bdx:noprocess | tc1", lookupContext);
    }

    /** Two document types of the same final recipient are two contexts, so each can keep its own URL. */
    @Test
    void anotherDocumentTypeIsAnotherContext() {
        final UserMessage invoice = buildMessage(FINAL_RECIPIENT, FINAL_RECIPIENT_TYPE, "invoice", "bdx:noprocess", "tc1");
        final UserMessage order = buildMessage(FINAL_RECIPIENT, FINAL_RECIPIENT_TYPE, "order", "bdx:noprocess", "tc1");

        final String invoiceContext = finalRecipientLookupKeyProvider.getLookupContext(invoice);
        final String orderContext = finalRecipientLookupKeyProvider.getLookupContext(order);

        assertNotEquals(invoiceContext, orderContext);
    }

    /** A message without a service or a final recipient type still has a context; each missing value is a dash. */
    @Test
    void missingValuesAreWrittenAsDash() {
        final UserMessage message = buildMessage(FINAL_RECIPIENT, null, null, null, null);
        message.setService(null);

        final String lookupContext = finalRecipientLookupKeyProvider.getLookupContext(message);

        assertEquals("FINAL_RECIPIENT | default | 0208:1234 | - | - | - | -", lookupContext);
    }

    /** An absent and an empty type are the same context; a type that really is a dash is a different one. */
    @Test
    void dashValueIsNotMistakenForAMissingValue() {
        final UserMessage withoutServiceType = buildMessage(FINAL_RECIPIENT, FINAL_RECIPIENT_TYPE, "TC1Leg1", "bdx:noprocess", null);
        final UserMessage withEmptyServiceType = buildMessage(FINAL_RECIPIENT, FINAL_RECIPIENT_TYPE, "TC1Leg1", "bdx:noprocess", "");
        final UserMessage withDashServiceType = buildMessage(FINAL_RECIPIENT, FINAL_RECIPIENT_TYPE, "TC1Leg1", "bdx:noprocess", "-");

        final String contextWithoutServiceType = finalRecipientLookupKeyProvider.getLookupContext(withoutServiceType);
        final String contextWithEmptyServiceType = finalRecipientLookupKeyProvider.getLookupContext(withEmptyServiceType);
        final String contextWithDashServiceType = finalRecipientLookupKeyProvider.getLookupContext(withDashServiceType);

        assertEquals(contextWithoutServiceType, contextWithEmptyServiceType);
        assertNotEquals(contextWithoutServiceType, contextWithDashServiceType);
        assertEquals("FINAL_RECIPIENT | default | 0208:1234 | iso6523-actorid-upis | TC1Leg1 | bdx:noprocess | \\-", contextWithDashServiceType);
    }

    /**
     * A separator inside a value is escaped. Without it, an action ending in {@code " | x"} followed by service
     * {@code "y"} would read the same as action without that ending followed by service {@code "x | y"}.
     */
    @Test
    void separatorInsideAValueDoesNotMergeContexts() {
        final UserMessage first = buildMessage(FINAL_RECIPIENT, FINAL_RECIPIENT_TYPE, "action | x", "y", "tc1");
        final UserMessage second = buildMessage(FINAL_RECIPIENT, FINAL_RECIPIENT_TYPE, "action", "x | y", "tc1");

        final String firstContext = finalRecipientLookupKeyProvider.getLookupContext(first);
        final String secondContext = finalRecipientLookupKeyProvider.getLookupContext(second);

        assertNotEquals(firstContext, secondContext);
        assertEquals("FINAL_RECIPIENT | default | 0208:1234 | iso6523-actorid-upis | action \\| x | y | tc1", firstContext);
    }

    /** The stored key is the digest of the readable context, so it stays within the key column whatever the context length. */
    @Test
    void lookupKeyIsTheDigestOfTheContext() {
        final String lookupContext = "FINAL_RECIPIENT | default | 0208:1234 | iso6523-actorid-upis | TC1Leg1 | bdx:noprocess | tc1";
        final String digest = "a".repeat(64);
        when(securityProviderService.sha256Hex(lookupContext)).thenReturn(digest);

        final String lookupKey = finalRecipientLookupKeyProvider.getLookupKey(lookupContext);

        assertEquals(digest, lookupKey);
    }

    /** Builds a message with the given action and service and stubs its final recipient property. */
    private UserMessage buildMessage(String finalRecipient, String finalRecipientType, String action, String serviceValue, String serviceType) {
        final UserMessage userMessage = new UserMessage();
        if (action != null) {
            final ActionEntity actionEntity = new ActionEntity();
            actionEntity.setValue(action);
            userMessage.setAction(actionEntity);
        }
        final ServiceEntity serviceEntity = new ServiceEntity();
        serviceEntity.setValue(serviceValue);
        serviceEntity.setType(serviceType);
        userMessage.setService(serviceEntity);
        when(userMessageServiceHelper.getFinalRecipientValue(userMessage)).thenReturn(finalRecipient);
        when(userMessageServiceHelper.getFinalRecipientType(userMessage)).thenReturn(finalRecipientType);
        return userMessage;
    }

}
