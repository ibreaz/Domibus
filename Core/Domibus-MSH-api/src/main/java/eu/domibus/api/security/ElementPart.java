package eu.domibus.api.security;

import eu.domibus.api.ebms3.model.ObjectFactory;

import javax.xml.namespace.QName;

/**
 * @author Cosmin Baciu
 * @since 5.2
 */
public class ElementPart {

    private static final String SOAP_BODY_LOCAL_NAME = "Body";

    private static final String SOAP_12_NAMESPACE = "http://www.w3.org/2003/05/soap-envelope";

    private static final String SOAP_11_NAMESPACE = "http://schemas.xmlsoap.org/soap/envelope/";

    private final String namespace;
    private final String localName;
    private final String prefix; // either "Element" or "Content"

    public ElementPart(String namespace, String localName, String prefix) {
        this.namespace = namespace;
        this.localName = localName;
        this.prefix = prefix;
    }

    public String getNamespace() {
        return namespace;
    }

    public String getLocalName() {
        return localName;
    }

    public String getPrefix() {
        return prefix;
    }

    public String getFormatted() {
        return String.format("{%s}{%s}%s", prefix, namespace, localName);
    }

    /**
     * Tells whether the part is the SOAP body.
     *
     * @return {@code true} when the part designates the SOAP body
     */
    public boolean isSoapBody() {
        if (!SOAP_BODY_LOCAL_NAME.equals(localName)) {
            return false;
        }
        return SOAP_12_NAMESPACE.equals(namespace) || SOAP_11_NAMESPACE.equals(namespace);
    }

    /**
     * Tells whether the part is one that every AS4 message has: the SOAP body or the ebMS {@code Messaging} header.
     * <p>
     * Any other element part is a SOAP header that a message may or may not carry: the Split and Join
     * {@code MessageFragment} header, for instance, is only present in a fragment message. Such a header is signed, and
     * required to be signed, when the message carries it, whereas a message without its body or without its ebMS
     * header lacks a part that must be signed.
     *
     * @return {@code true} when the part designates the SOAP body or the ebMS header
     */
    public boolean isPartOfEveryMessage() {
        return isSoapBody() || isEbmsMessagingHeader();
    }

    private boolean isEbmsMessagingHeader() {
        final QName ebmsMessagingHeaderName = ObjectFactory._Messaging_QNAME;
        return ebmsMessagingHeaderName.getLocalPart().equals(localName) && ebmsMessagingHeaderName.getNamespaceURI().equals(namespace);
    }
}
