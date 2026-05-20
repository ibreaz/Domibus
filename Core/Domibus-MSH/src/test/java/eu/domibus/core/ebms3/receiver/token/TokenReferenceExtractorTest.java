package eu.domibus.core.ebms3.receiver.token;

import com.sun.xml.messaging.saaj.soap.impl.TextImpl;
import eu.domibus.core.ebms3.receiver.interceptor.TrustSenderInterceptor;
import eu.domibus.test.common.MessageTestUtility;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.util.WSSecurityUtil;
import org.dom4j.dom.DOMText;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import javax.xml.stream.XMLStreamException;

import static org.mockito.Mockito.when;

/**
 * @author Thomas Dussart
 * @since 4.0
 */
@SuppressWarnings({"ResultOfMethodCallIgnored", "UnusedAssignment"})
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class TokenReferenceExtractorTest {

    @InjectMocks
    private TokenReferenceExtractor tokenReferenceExtractor;

    @Test
    @Disabled("EDELIVERY-16641")
    public void testX509PKIPathV1TokenReference(@Mock final Element securityHeader,
            @Mock final Element signature,
            @Mock final Element keyInfo,
            @Mock final Element securityTokenReference,
            @Mock final Node uriNode,
            @Mock final Node valueTypeNode) throws WSSecurityException {

        final String uri = "#X509-5f905b9f-f1e2-4f05-8369-123f330455d1";
        final String valueType = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-x509-token-profile-1.0#X509PKIPathv1";
        when(securityHeader.getFirstChild()).thenReturn(signature);
        when(signature.getLocalName()).thenReturn(WSConstants.SIGNATURE.getLocalPart());
        when(signature.getNamespaceURI()).thenReturn(WSConstants.SIGNATURE.getNamespaceURI());
        when(signature.getFirstChild()).thenReturn(keyInfo);
        when(keyInfo.getLocalName()).thenReturn(TrustSenderInterceptor.KEYINFO.getLocalPart());
        when(keyInfo.getNamespaceURI()).thenReturn(TrustSenderInterceptor.KEYINFO.getNamespaceURI());
        when(keyInfo.getFirstChild()).thenReturn(securityTokenReference);
//        when(uriNode.getNodeValue()).thenReturn(uri, TokenReferenceExtractor.VALUE_TYPE, valueTypeNode);
        when(valueTypeNode.getNodeValue()).thenReturn(valueType);
        final BinarySecurityTokenReference tokenReference = (BinarySecurityTokenReference) tokenReferenceExtractor.extractTokenReference(securityHeader);
        Assertions.assertEquals(uri, tokenReference.getUri());
        Assertions.assertEquals(valueType, tokenReference.getValueType());

    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testKeySubjectIdendtifier(@Mock final Element securityHeader,
            @Mock final Element signature,
            @Mock final Element keyInfo,
            @Mock final Element securityTokenrRefecence) throws WSSecurityException {
        when(securityHeader.getFirstChild()).thenReturn(signature);
        when(signature.getLocalName()).thenReturn(WSConstants.SIGNATURE.getLocalPart());
        when(signature.getNamespaceURI()).thenReturn(WSConstants.SIGNATURE.getNamespaceURI());
        when(signature.getFirstChild()).thenReturn(keyInfo);
        when(keyInfo.getLocalName()).thenReturn(TrustSenderInterceptor.KEYINFO.getLocalPart());
        when(keyInfo.getNamespaceURI()).thenReturn(TrustSenderInterceptor.KEYINFO.getNamespaceURI());
        when(keyInfo.getFirstChild()).thenReturn(securityTokenrRefecence);
        final BinarySecurityTokenReference tokenReference = (BinarySecurityTokenReference) tokenReferenceExtractor.extractTokenReference(securityHeader);
        Assertions.assertNull(tokenReference);

    }

    @Test
    public void testGetSecTokenRefWithSpacesWithMock(@Mock final Element securityHeader,
            @Mock final Element signature,
            @Mock final Element keyInfo,
            @Mock final Node textNode,
            @Mock final Element securityTokenrRefecence) {
        when(securityHeader.getFirstChild()).thenReturn(signature);
        when(signature.getLocalName()).thenReturn(WSConstants.SIGNATURE.getLocalPart());
        when(signature.getNamespaceURI()).thenReturn(WSConstants.SIGNATURE.getNamespaceURI());
        when(signature.getFirstChild()).thenReturn(keyInfo);
        when(keyInfo.getLocalName()).thenReturn(TrustSenderInterceptor.KEYINFO.getLocalPart());
        when(keyInfo.getNamespaceURI()).thenReturn(TrustSenderInterceptor.KEYINFO.getNamespaceURI());
        when(keyInfo.getFirstChild()).thenReturn(textNode);
        when(textNode.getNodeType()).thenReturn(Node.TEXT_NODE);
        when(textNode.getNextSibling()).thenReturn(securityTokenrRefecence);
        when(securityTokenrRefecence.getNodeType()).thenReturn(Node.ELEMENT_NODE);
        final Element resultReferenceElement = tokenReferenceExtractor.getSecTokenRef(securityHeader);
        Assertions.assertEquals(securityTokenrRefecence, resultReferenceElement);

    }

    @Test
    public void testGetSecTokenFromXMLWithSpaces() throws WSSecurityException, XMLStreamException {
        Document doc = MessageTestUtility.readDocument("/dataset/as4/RawXMLMessageWithSpaces.xml");
        final Element soapHeader = WSSecurityUtil.getSOAPHeader(doc);

        final Element securityHeader = WSSecurityUtil.getSecurityHeader(soapHeader, null, true);

        Element getToken = tokenReferenceExtractor.getSecTokenRef(securityHeader);
        Assertions.assertNotNull(getToken);
    }

    @Test
    public void testGetFirstChildElement(@Mock final Node parentNode,
            @Mock final Node someNode,
            @Mock final TextImpl<DOMText> textNode,
            @Mock final Element resultElement) {

        when(parentNode.getFirstChild()).thenReturn(someNode);

        when(someNode.getNodeType()).thenReturn(Node.TEXT_NODE);

        when(someNode.getNextSibling()).thenReturn(textNode);

        when(textNode.getNodeType()).thenReturn(Node.TEXT_NODE);

        when(textNode.getNextSibling()).thenReturn(resultElement);

        when(resultElement.getNodeType()).thenReturn(Node.ELEMENT_NODE);

        Element targetElement = tokenReferenceExtractor.getFirstChildElement(parentNode);
        Assertions.assertEquals(resultElement, targetElement);
    }
}
