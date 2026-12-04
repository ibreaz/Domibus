package eu.domibus.core.util;

import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.SoapElementsExtractorUtilImpl;
import org.apache.wss4j.dom.util.WSSecurityUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;

/**
 * Regression test for the handling of more than one {@code wsse:Security} header, at {@link MessageUtil}.
 * <p>
 * {@code MessageUtil.getMessagingAndSecurityProfileMetadataWithDom}, which {@code SetPolicyInServerInterceptor} uses to
 * choose the security profile of an incoming message, finds the security header the way WSS4J finds it:
 * <ul>
 *   <li>a header addressed to another role is ignored: the security profile comes from the header WSS4J verifies;</li>
 *   <li>a header placed in a {@code Header} element that is not in the SOAP namespace is ignored, for the same
 *   reason;</li>
 *   <li>two headers for the same role are rejected, as they are by WSS4J.</li>
 * </ul>
 * The envelope is built from {@code dataset/as4/security-findings/F2-sender-certificate-confusion.xml} by duplicating
 * its {@code wsse:Security} header in front of the original.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class MessageUtilF2DuplicateSecurityHeaderTest {

    private static final String ENVELOPE_RESOURCE = "dataset/as4/security-findings/F2-sender-certificate-confusion.xml";

    private static final String SOAP12_NS = "http://www.w3.org/2003/05/soap-envelope";
    private static final String WSSE_NS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd";
    private static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";

    private static final String OTHER_ROLE = "urn:other-role";
    private static final String OTHER_NAMESPACE = "urn:other-namespace";

    private SoapElementsExtractorUtilImpl soapElementsExtractorUtil;

    private MessageUtil messageUtil;

    @BeforeEach
    void messageUtilReadingOnlyTheSecurityProfile() throws Exception {
        soapElementsExtractorUtil = Mockito.mock(SoapElementsExtractorUtilImpl.class);
        messageUtil = Mockito.spy(new MessageUtil(null, null, null, null, null, null, soapElementsExtractorUtil, new DomibusDomUtil()));
        // Only the security-profile half is under test; the eb:Messaging unmarshalling is stubbed out.
        doReturn(new Ebms3Messaging()).when(messageUtil).getMessagingWithDom(any(Node.class));
    }

    @Test
    void securityHeaderForAnotherRole_placedFirst_isIgnored() throws Exception {
        Document document = loadEnvelope();
        Element ourSecurityHeader = securityHeader(document);
        prependCopyOf(ourSecurityHeader, OTHER_ROLE);

        // WSS4J (and TrustSenderInterceptor) process the header for our role.
        assertSame(ourSecurityHeader, WSSecurityUtil.getSecurityHeader(soapHeader(document), null, true),
                "WSS4J's lookup selects the wsse:Security header for our role");

        assertSame(ourSecurityHeader, securityHeaderUsedForTheSecurityProfile(document),
                "The security profile must be derived from the wsse:Security header WSS4J verifies, not from one for another role");
    }

    @Test
    void securityHeaderInAHeaderElementOfAnotherNamespace_placedFirst_isIgnored() throws Exception {
        Document document = loadEnvelope();
        Element ourSecurityHeader = securityHeader(document);
        Element envelope = document.getDocumentElement();
        Element headerOfAnotherNamespace = document.createElementNS(OTHER_NAMESPACE, "other:Header");
        headerOfAnotherNamespace.appendChild(ourSecurityHeader.cloneNode(true));
        envelope.insertBefore(headerOfAnotherNamespace, envelope.getFirstChild());

        // WSS4J looks for the security header in the Header element of the SOAP namespace.
        assertSame(soapHeader(document), WSSecurityUtil.getSOAPHeader(document),
                "WSS4J's lookup selects the Header element of the SOAP namespace");

        assertSame(ourSecurityHeader, securityHeaderUsedForTheSecurityProfile(document),
                "The security profile must be derived from the wsse:Security header of the SOAP header, not from one in a Header element of another namespace");
    }

    @Test
    void twoSecurityHeadersForTheSameRole_areRejected() throws Exception {
        Document document = loadEnvelope();
        prependCopyOf(securityHeader(document), null);
        Element envelope = document.getDocumentElement();
        Node messaging = envelope.getElementsByTagNameNS(EBMS_NS, "Messaging").item(0);

        EbMS3Exception exception = assertThrows(EbMS3Exception.class,
                () -> messageUtil.getMessagingAndSecurityProfileMetadataWithDom(envelope, messaging),
                "An envelope with two wsse:Security headers for our role must be rejected");

        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0009, exception.getEbMS3ErrorCode());
    }

    private Node securityHeaderUsedForTheSecurityProfile(Document document) throws Exception {
        Element envelope = document.getDocumentElement();
        Node messaging = envelope.getElementsByTagNameNS(EBMS_NS, "Messaging").item(0);
        messageUtil.getMessagingAndSecurityProfileMetadataWithDom(envelope, messaging);

        ArgumentCaptor<Node> securityHeader = ArgumentCaptor.forClass(Node.class);
        verify(soapElementsExtractorUtil).extractSecurityProfileMetadata(securityHeader.capture());
        return securityHeader.getValue();
    }

    /**
     * Inserts a deep copy of the given {@code wsse:Security} header as the first header child, for the given SOAP 1.2
     * role ({@code null} keeps the default role, i.e. ours).
     */
    private Element prependCopyOf(Element securityHeader, String role) {
        Element copy = (Element) securityHeader.cloneNode(true);
        if (role != null) {
            copy.setAttributeNS(SOAP12_NS, "soap:role", role);
        }
        Element header = soapHeader(securityHeader.getOwnerDocument());
        header.insertBefore(copy, header.getFirstChild());
        return copy;
    }

    private Element securityHeader(Document document) {
        return (Element) document.getElementsByTagNameNS(WSSE_NS, "Security").item(0);
    }

    private Element soapHeader(Document document) {
        return (Element) document.getElementsByTagNameNS(SOAP12_NS, "Header").item(0);
    }

    private Document loadEnvelope() throws Exception {
        try (InputStream inputStream = getClass().getClassLoader().getResourceAsStream(ENVELOPE_RESOURCE)) {
            if (inputStream == null) {
                throw new IllegalStateException("Test envelope not found on classpath: " + ENVELOPE_RESOURCE);
            }
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            return factory.newDocumentBuilder().parse(inputStream);
        }
    }
}
