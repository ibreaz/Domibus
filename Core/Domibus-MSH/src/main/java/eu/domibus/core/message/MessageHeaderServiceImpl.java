package eu.domibus.core.message;

import eu.domibus.api.message.MessageHeaderService;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.core.ebms3.receiver.interceptor.HeaderAttributesStrippingInterceptor;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import org.springframework.stereotype.Service;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.util.List;

/**
 * Service that removes inherited header attributes from the AS4 messages
 * CXF adds to all children of Header attributes from the Header element
 * These break the digest in some cases. We remove these by comparing with RAW_MESSAGE_XML
 * See more details in {@link HeaderAttributesStrippingInterceptor}
 *
 * @author Breaz Ionut
 * @since 5.1.10
 */
@Service
public class MessageHeaderServiceImpl implements MessageHeaderService {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageHeaderServiceImpl.class);

    private final XMLUtil xmlUtil;

    public MessageHeaderServiceImpl(XMLUtil xmlUtil) {
        this.xmlUtil = xmlUtil;
    }

    @Override
    public void removeInheritedHeaderAttributes(List<Element> cxfHeaderElements, String rawXMLMessage) {
        LOG.debug("removeInheritedHeaderAttributes invoked; CXF header elements count={} rawXML present={}",
                (cxfHeaderElements == null ? null : cxfHeaderElements.size()),
                (rawXMLMessage != null && !rawXMLMessage.isEmpty()));
        if (!mayContainInheritedAttributes(cxfHeaderElements)) {
            LOG.debug("No CXF header child carries an attribute the SOAP Header could have propagated; skipping the parsing of RAW_MESSAGE_XML.");
            return;
        }
        Element rawHeadersElement = getHeaderElement(rawXMLMessage);
        if (rawHeadersElement == null) {
            LOG.error("Raw SOAP Header element could not be extracted from RAW_MESSAGE_XML; header attributes stripping cannot proceed.");
            return;
        }
        LOG.debug("RAW_MESSAGE_XML Header element located; header children count={}", rawHeadersElement.getChildNodes().getLength());
        for (Element cxfHeaderElement : cxfHeaderElements) {
            Element matchingRawHeaderElement = getMatchingRawHeaderElement(rawHeadersElement, cxfHeaderElement);
            if (matchingRawHeaderElement != null) {
                removeInheritedHeaderAttributes(cxfHeaderElement, matchingRawHeaderElement);
            } else {
                String local = cxfHeaderElement == null ? null : cxfHeaderElement.getLocalName();
                String ns = cxfHeaderElement == null ? null : cxfHeaderElement.getNamespaceURI();
                LOG.warn("No matching raw SOAP Header element found for CXF header [localName='{}', namespace='{}'] — cannot compare attributes.", local, ns);
            }
        }
    }

    /**
     * Tells whether any header child carries an attribute that CXF could have copied down from the SOAP Header.
     * <p>
     * Answered on the in-memory DOM alone, to avoid parsing RAW_MESSAGE_XML when there is nothing to strip. CXF only
     * copies onto a child the attributes present on {@code soap:Header} itself, so a child attribute can be inherited
     * only if the Header carries one with the same namespace and local name. When none does, every child attribute
     * came from the wire and the comparison against the raw XML would find nothing to remove. A normal AS4 Header has
     * no attributes at all, so this is the usual outcome. When a child does match, the DOM cannot tell whether the
     * sender sent that attribute or CXF copied it, and only the raw XML can. Namespace declarations are never
     * stripped, so they are ignored here too.
     *
     * @return false when nothing can have been inherited, true when only the raw XML can tell
     */
    protected boolean mayContainInheritedAttributes(List<Element> cxfHeaderElements) {
        for (Element cxfHeaderElement : cxfHeaderElements) {
            Node parent = cxfHeaderElement == null ? null : cxfHeaderElement.getParentNode();
            if (!(parent instanceof Element) || !"Header".equals(((Element) parent).getLocalName())) {
                LOG.debug("SOAP Header element is not reachable from the CXF header; falling back to the comparison with RAW_MESSAGE_XML.");
                return true;
            }
            NamedNodeMap soapHeaderAttrs = ((Element) parent).getAttributes();
            NamedNodeMap cxfHeaderAttrs = cxfHeaderElement.getAttributes();
            for (int i = 0; soapHeaderAttrs.getLength() > 0 && i < cxfHeaderAttrs.getLength(); i++) {
                Node cxfHeaderAttr = cxfHeaderAttrs.item(i);
                // same lookup CXF uses to decide whether an attribute has to be propagated to the child
                if (!XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(cxfHeaderAttr.getNamespaceURI())
                        && soapHeaderAttrs.getNamedItemNS(cxfHeaderAttr.getNamespaceURI(), cxfHeaderAttr.getLocalName()) != null) {
                    LOG.debug("Element [localName='{}'] carries attribute [name='{}'] which is also present on the SOAP Header; the comparison with RAW_MESSAGE_XML is needed.",
                            cxfHeaderElement.getLocalName(), cxfHeaderAttr.getNodeName());
                    return true;
                }
            }
        }
        return false;
    }

    protected Element getHeaderElement(String rawXMLMessage) {
        // Parse the rawXMLMessage as XML and find the Header element that is the direct child of the root Envelope
        if (rawXMLMessage != null && !rawXMLMessage.isEmpty()) {
            try {
                DocumentBuilderFactory dbf = xmlUtil.getDocumentBuilderFactoryNamespaceAware();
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
                                LOG.debug("SOAP Header element found in RAW_MESSAGE_XML; namespace='{}'", child.getNamespaceURI());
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

    protected Element getMatchingRawHeaderElement(Element rawHeadersElement, Element cxfHeaderElement) {
        String targetLocalName = cxfHeaderElement.getLocalName();
        String targetNs = cxfHeaderElement.getNamespaceURI();
        // iterate rawHeadersElement to find the matching element by name and namespace
        for (int i = 0; i < rawHeadersElement.getChildNodes().getLength(); i++) {
            if (rawHeadersElement.getChildNodes().item(i) instanceof Element) {
                Element childElement = (Element) rawHeadersElement.getChildNodes().item(i);
                if (xmlUtil.elementsMatchByLocalNameAndNamespace(cxfHeaderElement, childElement)) {
                    LOG.debug("getMatchingRawHeaderElement: match found for local='{}' ns='{}'", targetLocalName, targetNs);
                    return childElement;
                }
            }
        }
        return null;
    }

    // Remove all the non-namespace attributes from cxfHeaderElement that are not present in matchingRawHeaderElement
    protected void removeInheritedHeaderAttributes(Element cxfHeaderElement, Element matchingRawHeaderElement) {
        NamedNodeMap cxfHeaderAttrs = cxfHeaderElement.getAttributes();
        if (cxfHeaderAttrs != null && cxfHeaderAttrs.getLength() > 0) {

            // Collect attributes to remove to avoid modifying while iterating
            List<Attr> attributesToRemoveFromCxfHeader = getAttributesToRemove(matchingRawHeaderElement, cxfHeaderAttrs);

            LOG.debug("Element [localName='{}', namespace='{}']: total attributes before stripping={}, to remove={}",
                    cxfHeaderElement.getLocalName(),
                    cxfHeaderElement.getNamespaceURI(),
                    cxfHeaderAttrs.getLength(),
                    attributesToRemoveFromCxfHeader.size());
            // Now remove the collected attributes from cxfHeaderElement
            for (Attr attrToRemove : attributesToRemoveFromCxfHeader) {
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

    protected List<Attr> getAttributesToRemove(Element matchingRawHeaderElement, NamedNodeMap cxfHeaderAttrs) {
        List<Attr> toRemove = new java.util.ArrayList<>();
        // iterate all attributes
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
                    LOG.debug("Skipping namespace declaration attribute during stripping: name='{}'", cxfHeaderAttrName);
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
        return toRemove;
    }
}
