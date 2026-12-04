package eu.domibus.core.crypto;

import eu.domibus.api.security.ElementPart;
import eu.domibus.api.security.MessageSecurityParts;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests how {@link MessageSecurityPartsParser} tells the parts every message has from the SOAP headers that only some
 * messages carry.
 * <p>
 * The SOAP body, the ebMS {@code Messaging} header and the attachments are parts of every message: they are signed in
 * every message, and a message without its body or its ebMS header is not a message to sign or to accept. Any other
 * configured SOAP header, such as the Split and Join {@code MessageFragment} header, is a part of the messages that
 * carry it, so it is signed, and required to be signed, when the message contains it.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
class MessageSecurityPartsParserTest {

    private static final String ATTACHMENTS = "{}cid:Attachments;";
    private static final String BODY = "{Element}{http://www.w3.org/2003/05/soap-envelope}Body;";
    private static final String BODY_CONTENT = "{Content}{http://www.w3.org/2003/05/soap-envelope}Body;";
    private static final String MESSAGING = "{Element}{http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/}Messaging;";
    private static final String MESSAGE_FRAGMENT = "{Element}{http://docs.oasis-open.org/ebxml-msg/ns/v3.0/mf/2010/04/}MessageFragment;";

    private final MessageSecurityPartsParser messageSecurityPartsParser = new MessageSecurityPartsParser();

    @Test
    void theBodyTheEbmsHeaderAndTheAttachmentsArePartsOfEveryMessage() {
        String configuredParts = ATTACHMENTS + BODY + MESSAGING + MESSAGE_FRAGMENT;

        assertEquals(ATTACHMENTS + BODY + MESSAGING, messageSecurityPartsParser.getPartsOfEveryMessage(configuredParts));
        assertEquals(MESSAGE_FRAGMENT, messageSecurityPartsParser.getHeaderPartsOfSomeMessages(configuredParts));
    }

    @Test
    void contentOfTheSoapBodyIsAPartOfEveryMessage() {
        String configuredParts = ATTACHMENTS + BODY_CONTENT;

        assertEquals(configuredParts, messageSecurityPartsParser.getPartsOfEveryMessage(configuredParts));
        assertEquals("", messageSecurityPartsParser.getHeaderPartsOfSomeMessages(configuredParts));
    }

    /**
     * A part written in a syntax this parser does not read is left where it was, for WSS4J to interpret.
     */
    @Test
    void partInAnotherSyntaxIsKeptWithThePartsOfEveryMessage() {
        String partInAnotherSyntax = "{}{urn:other}Custom;";
        String configuredParts = BODY + partInAnotherSyntax + MESSAGE_FRAGMENT;

        assertEquals(BODY + partInAnotherSyntax, messageSecurityPartsParser.getPartsOfEveryMessage(configuredParts));
        assertEquals(MESSAGE_FRAGMENT, messageSecurityPartsParser.getHeaderPartsOfSomeMessages(configuredParts));
    }

    @Test
    void noPartsGiveNoParts() {
        assertEquals("", messageSecurityPartsParser.getHeaderPartsOfSomeMessages(null));
        assertEquals("", messageSecurityPartsParser.getPartsOfEveryMessage("  "));
    }

    @Test
    void parsedPartsTellThePartsOfEveryMessageFromTheOtherHeaders() {
        MessageSecurityParts parts = messageSecurityPartsParser.parseMessageParts(ATTACHMENTS + BODY + MESSAGING + MESSAGE_FRAGMENT);

        assertTrue(parts.isAttachmentsRequired());
        assertEquals(3, parts.getElementParts().size());
        for (ElementPart elementPart : parts.getElementParts()) {
            assertEquals("Body".equals(elementPart.getLocalName()), elementPart.isSoapBody(), "Unexpected classification of " + elementPart.getFormatted());
            assertEquals(!"MessageFragment".equals(elementPart.getLocalName()), elementPart.isPartOfEveryMessage(), "Unexpected classification of " + elementPart.getFormatted());
        }
    }

    @Test
    void elementNamedBodyInAnotherNamespaceIsAHeaderOfSomeMessages() {
        ElementPart elementPart = new ElementPart("urn:other", "Body", "Element");

        assertFalse(elementPart.isSoapBody());
        assertFalse(elementPart.isPartOfEveryMessage());
    }

    @Test
    void elementNamedMessagingInAnotherNamespaceIsAHeaderOfSomeMessages() {
        ElementPart elementPart = new ElementPart("urn:other", "Messaging", "Element");

        assertFalse(elementPart.isPartOfEveryMessage());
    }
}
