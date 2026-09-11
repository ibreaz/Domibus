package eu.domibus.core.message;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.core.util.xml.XMLUtilImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
public class MessageHeaderServiceImplTest {
    private static final String TEST_ATTR1_NAME = "attr1";
    private static final String TEST_NS_URI2 = "http://www.w3.org/test";
    private static final String TEST_QUALIFIED_NAME2 = "test:attr2";
    private static final String TEST_LOCAL_NAME2 = "attr2";
    private static final String XMLNS_NS_URI = "http://www.w3.org/2000/xmlns/";
    private static final String KEEP_NS_PREFIX = "keep";
    private static final String KEEP_NS_URI = "urn:keep";
    private static final String XSI_NS_URI = "http://www.w3.org/2001/XMLSchema-instance";
    private static final String WSU_NS_URI = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd";

    private static final String RECEIPT_WITH_HEADER_ATTRIBUTE = "/eu/domibus/wss4j/common/crypto/receiptWithHeaderAttribute.xml";

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    private MessageHeaderServiceImpl messageHeaderService;

    @BeforeEach
    public void setUp() {
        XMLUtil realXmlUtil = new XMLUtilImpl(domibusPropertyProvider);
        messageHeaderService = spy(new MessageHeaderServiceImpl(realXmlUtil));
    }

    @Test
    public void removeInheritedHeaderAttributes_shouldRemoveAddedAttributes() throws Exception {
        // Given
        String rawXml = readResource(RECEIPT_WITH_HEADER_ATTRIBUTE);

        Element pretendCxfHeader = messageHeaderService.getHeaderElement(rawXml);
        assertNotNull(pretendCxfHeader, "Header element should be found");

        // Simulate the CXF propagation: the attributes are set on the Header and copied onto each of its children
        pretendCxfHeader.setAttribute(TEST_ATTR1_NAME, "dummy1");
        pretendCxfHeader.setAttributeNS(TEST_NS_URI2, TEST_QUALIFIED_NAME2, "dummy2");

        List<Element> cxfHeaderElements = new ArrayList<>();
        for (int i = 0; i < pretendCxfHeader.getChildNodes().getLength(); i++) {
            Node child = pretendCxfHeader.getChildNodes().item(i);
            if (child instanceof Element) {
                Element childElement = (Element) child;
                // - add a namespace declaration attribute that should NOT be removed
                childElement.setAttributeNS(XMLNS_NS_URI, "xmlns:" + KEEP_NS_PREFIX, KEEP_NS_URI);
                childElement.setAttribute(TEST_ATTR1_NAME, "dummy1");
                childElement.setAttributeNS(TEST_NS_URI2, TEST_QUALIFIED_NAME2, "dummy2");
                cxfHeaderElements.add(childElement);
            }
        }

        assertFalse(cxfHeaderElements.isEmpty(), "Expected at least one child element under SOAP Header");

        clearInvocations(messageHeaderService);

        // When: remove attributes not present in the RAW_MESSAGE_XML's matching header elements
        messageHeaderService.removeInheritedHeaderAttributes(cxfHeaderElements, rawXml);

        // Then: the artificially added attributes should be removed
        for (Element el : cxfHeaderElements) {
            assertFalse(el.hasAttribute(TEST_ATTR1_NAME), "attr1 should have been removed");
            // DOM hasAttributeNS expects the local name, not the qualified name
            assertFalse(el.hasAttributeNS(TEST_NS_URI2, TEST_LOCAL_NAME2), "namespaced attr2 should have been removed");
            // and the namespace declaration should still be present
            assertTrue(el.hasAttributeNS(XMLNS_NS_URI, KEEP_NS_PREFIX), "namespace declaration should NOT be removed");
            assertEquals(KEEP_NS_URI, el.getAttributeNS(XMLNS_NS_URI, KEEP_NS_PREFIX), "namespace declaration value should be preserved");
        }
        verify(messageHeaderService, times(1)).getHeaderElement(rawXml);
    }

    @Test
    public void removeInheritedHeaderAttributes_shouldNotParseTheRawXml_whenTheSoapHeaderHasNoAttribute() throws Exception {
        // Given: a Header without attributes, so CXF cannot have propagated anything
        String rawXml = readResource(RECEIPT_WITH_HEADER_ATTRIBUTE);
        Element pretendCxfHeader = messageHeaderService.getHeaderElement(rawXml);
        assertNotNull(pretendCxfHeader);
        pretendCxfHeader.removeAttributeNS(XSI_NS_URI, "schemaLocation");

        Element messaging = getChild(pretendCxfHeader, "Messaging");
        // an attribute that is absent from the raw XML: it did not come from the Header, so it must be left alone
        messaging.setAttribute(TEST_ATTR1_NAME, "dummy1");

        clearInvocations(messageHeaderService);

        // When
        messageHeaderService.removeInheritedHeaderAttributes(Collections.singletonList(messaging), rawXml);

        // Then
        assertTrue(messaging.hasAttribute(TEST_ATTR1_NAME), "attributes must not be stripped when the Header has none");
        verify(messageHeaderService, never()).getHeaderElement(anyString());
    }

    @Test
    public void removeInheritedHeaderAttributes_shouldNotParseTheRawXml_whenNoChildAttributeIsPresentOnTheSoapHeader() throws Exception {
        // Given: the unmodified message, whose Header only carries xsi:schemaLocation
        String rawXml = readResource(RECEIPT_WITH_HEADER_ATTRIBUTE);
        Element pretendCxfHeader = messageHeaderService.getHeaderElement(rawXml);
        assertNotNull(pretendCxfHeader);

        Element messaging = getChild(pretendCxfHeader, "Messaging");
        // eb:Messaging carries id, wsu:Id and mustUnderstand, none of which is on the Header
        assertTrue(messaging.hasAttribute("id"));
        assertTrue(messaging.hasAttributeNS(WSU_NS_URI, "Id"));

        clearInvocations(messageHeaderService);

        // When
        messageHeaderService.removeInheritedHeaderAttributes(Collections.singletonList(messaging), rawXml);

        // Then
        assertEquals("_ebmessaging_N65541", messaging.getAttribute("id"));
        assertEquals("id-bc003323-1f4d-4ec9-85c1-ac311294a8cf", messaging.getAttributeNS(WSU_NS_URI, "Id"));
        verify(messageHeaderService, never()).getHeaderElement(anyString());
    }

    @Test
    public void mayContainInheritedAttributes_shouldFallBackToTheRawComparison_whenTheSoapHeaderIsNotReachable() throws Exception {
        String rawXml = readResource(RECEIPT_WITH_HEADER_ATTRIBUTE);
        Element pretendCxfHeader = messageHeaderService.getHeaderElement(rawXml);
        Element messaging = getChild(pretendCxfHeader, "Messaging");
        pretendCxfHeader.removeChild(messaging);

        assertTrue(messageHeaderService.mayContainInheritedAttributes(Collections.singletonList(messaging)));
    }

    @Test
    public void mayContainInheritedAttributes_shouldIgnoreNamespaceDeclarations() throws Exception {
        String rawXml = readResource(RECEIPT_WITH_HEADER_ATTRIBUTE);
        Element pretendCxfHeader = messageHeaderService.getHeaderElement(rawXml);
        pretendCxfHeader.removeAttributeNS(XSI_NS_URI, "schemaLocation");
        pretendCxfHeader.setAttributeNS(XMLNS_NS_URI, "xmlns:" + KEEP_NS_PREFIX, KEEP_NS_URI);

        Element messaging = getChild(pretendCxfHeader, "Messaging");
        messaging.setAttributeNS(XMLNS_NS_URI, "xmlns:" + KEEP_NS_PREFIX, KEEP_NS_URI);

        assertFalse(messageHeaderService.mayContainInheritedAttributes(Collections.singletonList(messaging)),
                "a namespace declaration shared with the Header must not trigger the raw XML comparison");
    }

    @Test
    public void mayContainInheritedAttributes_shouldRequireTheRawComparison_whenAChildCarriesAnAttributeOfTheSoapHeader() throws Exception {
        // Given: xsi:schemaLocation is on the Header and CXF propagated it onto eb:Messaging
        String rawXml = readResource(RECEIPT_WITH_HEADER_ATTRIBUTE);
        Element pretendCxfHeader = messageHeaderService.getHeaderElement(rawXml);
        assertNotNull(pretendCxfHeader);
        assertTrue(pretendCxfHeader.hasAttributeNS(XSI_NS_URI, "schemaLocation"));

        Element messaging = getChild(pretendCxfHeader, "Messaging");
        messaging.setAttributeNS(XSI_NS_URI, "xsi:schemaLocation", pretendCxfHeader.getAttributeNS(XSI_NS_URI, "schemaLocation"));

        assertTrue(messageHeaderService.mayContainInheritedAttributes(Collections.singletonList(messaging)),
                "an attribute shared with the Header must trigger the raw XML comparison");
    }

    private static Element getChild(Element parent, String localName) {
        for (int i = 0; i < parent.getChildNodes().getLength(); i++) {
            Node child = parent.getChildNodes().item(i);
            if (child instanceof Element && localName.equals(child.getLocalName())) {
                return (Element) child;
            }
        }
        throw new IllegalStateException("No child element " + localName);
    }

    private static String readResource(String path) throws IOException {
        try (InputStream is = MessageHeaderServiceImplTest.class.getResourceAsStream(path)) {
            assertNotNull(is, "Test resource not found: " + path);
            try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append('\n');
                }
                return sb.toString();
            }
        }
    }
}
