package eu.domibus.core.message;

import eu.domibus.api.message.MessageHeaderService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.xml.sax.InputSource;
import org.springframework.stereotype.Service;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.util.List;

/**
 * Service that removes inherited header attributes from the AS4 messages
 * CXF adds to all children of Header attributes from header
 * These break the digest in some cases. We remove these by comparing with RAW_MESSAGE_XML
 *
 * @author Breaz Ionut
 * @since 5.1.10
 */
@Service
public class MessageHeaderServiceImpl implements MessageHeaderService {
    // TODO IB TEST version should be 5.1.8-SIGN
    // TODO IB TEST dar sa le zici ca e un test si nu e oficial
    // TODO IB TEST Removing props should be with log.info
    // TODO IB TEST Think about how they will test
    // TODO IB add IT test
    // TODO IB TEST Set domibus.msh.header.attributes.stripping.enabled=true for the test
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageHeaderServiceImpl.class);
    @Override
    public void removeInheritedHeaderAttributes(List<Element> cxfHeaderElements, String rawXMLMessage) {
        if (LOG.isDebugEnabled()) {
            LOG.debug("removeInheritedHeaderAttributes invoked; CXF header elements count={} rawXML present={}",
                    (cxfHeaderElements == null ? null : cxfHeaderElements.size()),
                    (rawXMLMessage != null && !rawXMLMessage.isEmpty()));
        }
        Element rawHeadersElement = getRawHeaderElement(rawXMLMessage);
        if (rawHeadersElement == null) {
            LOG.error("Raw SOAP Header element could not be extracted from RAW_MESSAGE_XML; header attributes stripping cannot proceed.");
            return;
        }
        if (LOG.isDebugEnabled()) {
            LOG.debug("RAW_MESSAGE_XML Header element located; header children count={}", rawHeadersElement.getChildNodes().getLength());
        }
        for (Element cxfHeaderElement : cxfHeaderElements) {
            Element matchingRawHeaderElement = getMatchingRawHeaderElement(rawHeadersElement, cxfHeaderElement);
            if (matchingRawHeaderElement != null) {
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Matching raw header element found for CXF header [local='{}', namespace='{}']",
                            (cxfHeaderElement == null ? null : cxfHeaderElement.getLocalName()),
                            (cxfHeaderElement == null ? null : cxfHeaderElement.getNamespaceURI()));
                }
                removeInheritedHeaderAttributes(cxfHeaderElement, matchingRawHeaderElement);
            } else {
                String local = cxfHeaderElement == null ? null : cxfHeaderElement.getLocalName();
                String ns = cxfHeaderElement == null ? null : cxfHeaderElement.getNamespaceURI();
                LOG.warn("No matching raw SOAP Header element found for CXF header [localName='{}', namespace='{}'] — cannot compare attributes.", local, ns);
            }
        }
    }

    private Element getRawHeaderElement(String rawXMLMessage) {
        // Parse the rawXMLMessage as XML and find the Header element that is the direct child of the root Envelope
        if (rawXMLMessage != null && !rawXMLMessage.isEmpty()) {
            try {
                DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
                // Namespace aware since SOAP uses namespaces
                dbf.setNamespaceAware(true);
                // Harden against XXE
                try { dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); } catch (Throwable ignore) {}
                try { dbf.setFeature("http://xml.org/sax/features/external-general-entities", false); } catch (Throwable ignore) {}
                try { dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false); } catch (Throwable ignore) {}
                try { dbf.setXIncludeAware(false); } catch (Throwable ignore) {}
                try { dbf.setExpandEntityReferences(false); } catch (Throwable ignore) {}

                DocumentBuilder db = dbf.newDocumentBuilder();
                Document doc = db.parse(new InputSource(new StringReader(rawXMLMessage)));

                Element envelopeEl = doc.getDocumentElement();
                if (envelopeEl != null && "Envelope".equals(envelopeEl.getLocalName())) {
                    String soapNs = envelopeEl.getNamespaceURI();
                    for (int i = 0; i < envelopeEl.getChildNodes().getLength(); i++) {
                        if (envelopeEl.getChildNodes().item(i) instanceof Element) {
                            Element child = (Element) envelopeEl.getChildNodes().item(i);
                            if ("Header".equals(child.getLocalName()) &&
                                    (soapNs == null || soapNs.equals(child.getNamespaceURI()))) {
                                if (LOG.isDebugEnabled()) {
                                    LOG.debug("SOAP Header element found in RAW_MESSAGE_XML; namespace='{}'", child.getNamespaceURI());
                                }
                                return child;
                            }
                        }
                    }
                }
            } catch (Exception ex) {
                LOG.error("Failed to parse RAW_MESSAGE_XML to locate SOAP Header element.", ex);
            }
        }
        return null;
    }

    private Element getMatchingRawHeaderElement(Element rawHeadersElement, Element cxfHeaderElement) {
        String targetLocalName = cxfHeaderElement.getLocalName();
        String targetNs = cxfHeaderElement.getNamespaceURI();
        for (int i = 0; i < rawHeadersElement.getChildNodes().getLength(); i++) {
            if (rawHeadersElement.getChildNodes().item(i) instanceof Element) {
                Element child = (Element) rawHeadersElement.getChildNodes().item(i);
                if (targetLocalName != null && targetLocalName.equals(child.getLocalName())) {
                    String childNs = child.getNamespaceURI();
                    if ((targetNs == null && childNs == null) || (targetNs != null && targetNs.equals(childNs))) {
                        if (LOG.isDebugEnabled()) {
                            LOG.debug("getMatchingRawHeaderElement: match found for local='{}' ns='{}'", targetLocalName, targetNs);
                        }
                        return child;
                    }
                }
            }
        }
        return null;
    }

    // Remove all the non-namespace attributes from cxfHeaderElement that are not present in matchingRawHeaderElement
    private static void removeInheritedHeaderAttributes(Element cxfHeaderElement, Element matchingRawHeaderElement) {
        if (matchingRawHeaderElement != null) {
            NamedNodeMap cxfHeaderAttrs = cxfHeaderElement.getAttributes();
            if (cxfHeaderAttrs != null && cxfHeaderAttrs.getLength() > 0) {

                // Collect attributes to remove to avoid modifying while iterating
                List<Attr> toRemove = new java.util.ArrayList<>();
                for (int i = 0; i < cxfHeaderAttrs.getLength(); i++) {
                    org.w3c.dom.Node cxfHeaderAttrNode = cxfHeaderAttrs.item(i);
                    if (cxfHeaderAttrNode instanceof Attr) {
                        Attr cxfHeaderAttr = (Attr) cxfHeaderAttrNode;
                        String cxfHeaderAttrNs = cxfHeaderAttr.getNamespaceURI();
                        String cxfHeaderAttrLocal = cxfHeaderAttr.getLocalName();
                        String cxfHeaderAttrName = cxfHeaderAttr.getName();
                        // Skip namespace declaration attributes (xmlns and xmlns:prefix)
                        boolean isNamespaceDecl = "http://www.w3.org/2000/xmlns/".equals(cxfHeaderAttrNs)
                                || "xmlns".equals(cxfHeaderAttrName)
                                || (cxfHeaderAttrName != null && cxfHeaderAttrName.startsWith("xmlns:"));
                        if (isNamespaceDecl) {
                            if (LOG.isDebugEnabled()) {
                                LOG.debug("Skipping namespace declaration attribute during stripping: name='{}'", cxfHeaderAttrName);
                            }
                            continue;
                        }

                        Attr matchingRawHeaderAttribute;
                        if (cxfHeaderAttrLocal != null) {
                            matchingRawHeaderAttribute = matchingRawHeaderElement.getAttributeNodeNS(cxfHeaderAttrNs, cxfHeaderAttrLocal);
                        } else {
                            // Fallback for attributes without localName
                            matchingRawHeaderAttribute = matchingRawHeaderElement.getAttributeNode(cxfHeaderAttrName);
                        }
                        if (matchingRawHeaderAttribute == null) {
                            toRemove.add(cxfHeaderAttr);
                        }
                    }
                }

                LOG.info("Element [localName='{}', namespace='{}']: total attributes before stripping={}, to remove={}",
                        cxfHeaderElement.getLocalName(),
                        cxfHeaderElement.getNamespaceURI(),
                        cxfHeaderAttrs.getLength(),
                        toRemove.size());
                // Now remove the collected attributes from cxfHeaderElement
                for (Attr attrToRemove : toRemove) {
                    String attrToRemoveNs = attrToRemove.getNamespaceURI();
                    String attrToRemoveLocal = attrToRemove.getLocalName();
                    String attrToRemoveName = attrToRemove.getName();
                    try {
                        LOG.info("Removing inherited SOAP header attribute [name='{}', local='{}', namespace='{}'] from element [localName='{}', namespace='{}']",
                                attrToRemoveName,
                                attrToRemoveLocal,
                                attrToRemoveNs,
                                cxfHeaderElement.getLocalName(),
                                cxfHeaderElement.getNamespaceURI());
                        if (attrToRemoveLocal != null) {
                            cxfHeaderElement.removeAttributeNS(attrToRemoveNs, attrToRemoveLocal);
                        } else {
                            cxfHeaderElement.removeAttribute(attrToRemoveName);
                        }
                    } catch (Throwable ex) {
                        LOG.error("Failed to remove inherited SOAP header attribute [name='{}', local='{}', namespace='{}'] from element [localName='{}', namespace='{}']",
                                attrToRemoveName,
                                attrToRemoveLocal,
                                attrToRemoveNs,
                                cxfHeaderElement.getLocalName(),
                                cxfHeaderElement.getNamespaceURI(), ex);
                    }
                }
            }
        }
    }
}
