package eu.domibus.core.message;

import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.util.xml.XMLUtilImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@ExtendWith(MockitoExtension.class)
public class MessageHeaderServiceImplTest {
    private static final String TEST_ATTR1_NAME = "attr1";
    private static final String TEST_NS_URI2 = "http://www.w3.org/test";
    private static final String TEST_QUALIFIED_NAME2 = "test:attr2";
    private static final String TEST_LOCAL_NAME2 = "attr2";
    private static final String XMLNS_NS_URI = "http://www.w3.org/2000/xmlns/";
    private static final String KEEP_NS_PREFIX = "keep";
    private static final String KEEP_NS_URI = "urn:keep";

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Test
    public void removeInheritedHeaderAttributes_shouldRemoveAddedAttributes() throws Exception {
        // Given
        String rawXml = readResource("/eu/domibus/wss4j/common/crypto/receiptWithHeaderAttribute.xml");
        XMLUtil realXmlUtil = new XMLUtilImpl(domibusPropertyProvider);
        MessageHeaderServiceImpl messageHeaderServiceImpl = new MessageHeaderServiceImpl(realXmlUtil);

        Element pretendCxfHeader = messageHeaderServiceImpl.getHeaderElement(rawXml);
        Assertions.assertNotNull(pretendCxfHeader, "Header element should be found");

        // add new attributes in the children of the Header to test the cleaning
        List<Element> cxfHeaderElements = new ArrayList<>();
        for (int i = 0; i < pretendCxfHeader.getChildNodes().getLength(); i++) {
            Node child = pretendCxfHeader.getChildNodes().item(i);
            if (child instanceof Element) {
                Element childElement = (Element) child;
                // Simulate CXF inherited attributes
                // - add a namespace declaration attribute that should NOT be removed
                childElement.setAttributeNS(XMLNS_NS_URI, "xmlns:" + KEEP_NS_PREFIX, KEEP_NS_URI);
                childElement.setAttribute(TEST_ATTR1_NAME, "dummy1");
                childElement.setAttributeNS(TEST_NS_URI2, TEST_QUALIFIED_NAME2, "dummy2");
                cxfHeaderElements.add(childElement);
            }
        }

        Assertions.assertFalse(cxfHeaderElements.isEmpty(), "Expected at least one child element under SOAP Header");

        // When: remove attributes not present in the RAW_MESSAGE_XML's matching header elements
        messageHeaderServiceImpl.removeInheritedHeaderAttributes(cxfHeaderElements, rawXml);

        // Then: the artificially added attributes should be removed
        for (Element el : cxfHeaderElements) {
            Assertions.assertFalse(el.hasAttribute(TEST_ATTR1_NAME), "attr1 should have been removed");
            // DOM hasAttributeNS expects the local name, not the qualified name
            Assertions.assertFalse(el.hasAttributeNS(TEST_NS_URI2, TEST_LOCAL_NAME2), "namespaced attr2 should have been removed");
            // and the namespace declaration should still be present
            Assertions.assertTrue(el.hasAttributeNS(XMLNS_NS_URI, KEEP_NS_PREFIX), "namespace declaration should NOT be removed");
            Assertions.assertEquals(KEEP_NS_URI, el.getAttributeNS(XMLNS_NS_URI, KEEP_NS_PREFIX), "namespace declaration value should be preserved");
        }
    }

    // -------------------------------------------------------------------------
    // Tests for isNamespaceDeclaration
    // -------------------------------------------------------------------------

    @Test
    public void isNamespaceDeclaration_plainAttribute_returnsFalse() throws Exception {
        MessageHeaderServiceImpl service = new MessageHeaderServiceImpl(null);
        Element el = buildElement();
        el.setAttribute("myAttr", "value");
        Attr attr = el.getAttributeNode("myAttr");
        Assertions.assertFalse(service.isNamespaceDeclaration(attr));
    }

    @Test
    public void isNamespaceDeclaration_xmlnsAttribute_returnsTrue() throws Exception {
        MessageHeaderServiceImpl service = new MessageHeaderServiceImpl(null);
        Element el = buildElement();
        el.setAttribute("xmlns", "urn:example");
        Attr attr = el.getAttributeNode("xmlns");
        Assertions.assertTrue(service.isNamespaceDeclaration(attr));
    }

    @Test
    public void isNamespaceDeclaration_xmlnsPrefixAttribute_returnsTrue() throws Exception {
        MessageHeaderServiceImpl service = new MessageHeaderServiceImpl(null);
        Element el = buildElementNS();
        el.setAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns:eb", "urn:eb");
        Attr attr = el.getAttributeNodeNS("http://www.w3.org/2000/xmlns/", "eb");
        Assertions.assertTrue(service.isNamespaceDeclaration(attr));
    }

    @Test
    public void isNamespaceDeclaration_xmlnsNsUriAttribute_returnsTrue() throws Exception {
        MessageHeaderServiceImpl service = new MessageHeaderServiceImpl(null);
        Element el = buildElementNS();
        el.setAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns:foo", "urn:foo");
        Attr attr = el.getAttributeNodeNS("http://www.w3.org/2000/xmlns/", "foo");
        Assertions.assertTrue(service.isNamespaceDeclaration(attr));
    }

    // -------------------------------------------------------------------------
    // Tests for hasNonNamespaceAttributes
    // -------------------------------------------------------------------------

    @Test
    public void hasNonNamespaceAttributes_nullElement_returnsFalse() {
        MessageHeaderServiceImpl service = new MessageHeaderServiceImpl(null);
        Assertions.assertFalse(service.hasNonNamespaceAttributes(null));
    }

    @Test
    public void hasNonNamespaceAttributes_elementWithNoAttributes_returnsFalse() throws Exception {
        MessageHeaderServiceImpl service = new MessageHeaderServiceImpl(null);
        Assertions.assertFalse(service.hasNonNamespaceAttributes(buildElement()));
    }

    @Test
    public void hasNonNamespaceAttributes_elementWithOnlyNamespaceAttributes_returnsFalse() throws Exception {
        MessageHeaderServiceImpl service = new MessageHeaderServiceImpl(null);
        Element el = buildElementNS();
        el.setAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns:eb", "urn:eb");
        Assertions.assertFalse(service.hasNonNamespaceAttributes(el));
    }

    @Test
    public void hasNonNamespaceAttributes_elementWithNonNamespaceAttribute_returnsTrue() throws Exception {
        MessageHeaderServiceImpl service = new MessageHeaderServiceImpl(null);
        Element el = buildElement();
        el.setAttribute("myAttr", "value");
        Assertions.assertTrue(service.hasNonNamespaceAttributes(el));
    }

    @Test
    public void hasNonNamespaceAttributes_elementWithMixedAttributes_returnsTrue() throws Exception {
        MessageHeaderServiceImpl service = new MessageHeaderServiceImpl(null);
        Element el = buildElementNS();
        el.setAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns:eb", "urn:eb");
        el.setAttribute("id", "123");
        Assertions.assertTrue(service.hasNonNamespaceAttributes(el));
    }

    // -------------------------------------------------------------------------
    // Tests for anyElementHasNonNamespaceAttributes
    // -------------------------------------------------------------------------

    @Test
    public void anyElementHasNonNamespaceAttributes_nullList_returnsFalse() {
        MessageHeaderServiceImpl service = new MessageHeaderServiceImpl(null);
        Assertions.assertFalse(service.anyElementHasNonNamespaceAttributes(null));
    }

    @Test
    public void anyElementHasNonNamespaceAttributes_emptyList_returnsFalse() {
        MessageHeaderServiceImpl service = new MessageHeaderServiceImpl(null);
        Assertions.assertFalse(service.anyElementHasNonNamespaceAttributes(Collections.emptyList()));
    }

    @Test
    public void anyElementHasNonNamespaceAttributes_allElementsOnlyNamespaceAttrs_returnsFalse() throws Exception {
        MessageHeaderServiceImpl service = new MessageHeaderServiceImpl(null);
        Element el1 = buildElementNS();
        el1.setAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns:a", "urn:a");
        Element el2 = buildElementNS();
        el2.setAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns:b", "urn:b");
        Assertions.assertFalse(service.anyElementHasNonNamespaceAttributes(List.of(el1, el2)));
    }

    @Test
    public void anyElementHasNonNamespaceAttributes_oneElementHasNonNamespaceAttr_returnsTrue() throws Exception {
        MessageHeaderServiceImpl service = new MessageHeaderServiceImpl(null);
        Element el1 = buildElementNS();
        el1.setAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns:a", "urn:a");
        Element el2 = buildElement();
        el2.setAttribute("id", "123");
        Assertions.assertTrue(service.anyElementHasNonNamespaceAttributes(List.of(el1, el2)));
    }

    // -------------------------------------------------------------------------
    // Test for early-exit guard in removeInheritedHeaderAttributes
    // -------------------------------------------------------------------------

    @Test
    public void removeInheritedHeaderAttributes_noNonNamespaceAttrs_skipsProcessing() throws Exception {
        XMLUtil realXmlUtil = new XMLUtilImpl(domibusPropertyProvider);
        MessageHeaderServiceImpl service = new MessageHeaderServiceImpl(realXmlUtil);

        // Elements with only namespace declarations — early-exit should fire and rawXML is never parsed
        Element el = buildElementNS();
        el.setAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns:eb", "urn:eb");
        List<Element> elements = Collections.singletonList(el);

        // Pass null rawXMLMessage — if the guard works, no NPE occurs because XML parsing is skipped
        service.removeInheritedHeaderAttributes(elements, null);
        // Element must be untouched
        Assertions.assertTrue(el.hasAttributeNS("http://www.w3.org/2000/xmlns/", "eb"), "Namespace attribute should still be present");
    }

    // -------------------------------------------------------------------------
    // DOM helpers
    // -------------------------------------------------------------------------

    private static Element buildElement() throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        DocumentBuilder db = dbf.newDocumentBuilder();
        Document doc = db.newDocument();
        return doc.createElement("testElement");
    }

    private static Element buildElementNS() throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        DocumentBuilder db = dbf.newDocumentBuilder();
        Document doc = db.newDocument();
        return doc.createElementNS("urn:test", "test:testElement");
    }

    private static String readResource(String path) throws IOException {
        try (InputStream is = MessageHeaderServiceImplTest.class.getResourceAsStream(path)) {
            Assertions.assertNotNull(is, "Test resource not found: " + path);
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
