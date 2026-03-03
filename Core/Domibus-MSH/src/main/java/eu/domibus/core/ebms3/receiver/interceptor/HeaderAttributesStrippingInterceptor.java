package eu.domibus.core.ebms3.receiver.interceptor;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.binding.soap.interceptor.AbstractSoapInterceptor;
import org.apache.cxf.headers.Header;
import org.apache.cxf.phase.Phase;
import org.apache.cxf.phase.PhaseInterceptorChain;
import org.apache.cxf.ws.security.wss4j.WSS4JInInterceptor;
import org.w3c.dom.Element;
import org.w3c.dom.Document;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Attr;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;

import java.util.List;

import static eu.domibus.messaging.MessageConstants.RAW_MESSAGE_XML;
// TODO IB add author // TODO IB describe what this does // TODO IB extract the removeInheritedHeaderAttributes in a service
public class HeaderAttributesStrippingInterceptor extends AbstractSoapInterceptor {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(HeaderAttributesStrippingInterceptor.class);

    public HeaderAttributesStrippingInterceptor() {
        // Run in the same phase as WSS4J...
        // TODO IB move as soon as possible
        super(Phase.PRE_PROTOCOL);
        // ...but explicitly guarantee it runs BEFORE WSS4J touches the message
        getBefore().add(WSS4JInInterceptor.class.getName());
    }

    // TODO IB add IT test
    @Override
    public void handleMessage(SoapMessage message) {
        // TODO IB add a domibus property that enables or disables this behaviour.
        // TODO IB Add a LOG.info if skipping this behaviour
        try {
            // CXF stores the SOAP headers in a list
            List<Header> cxfHeaders = message.getHeaders();
            List<Element> cxfHeaderElements = new java.util.ArrayList<>();
            if (cxfHeaders != null) {
                for (Header cxfHeader : cxfHeaders) {
                    if (cxfHeader != null && cxfHeader.getObject() instanceof Element) {
                        cxfHeaderElements.add((Element) cxfHeader.getObject());
                    } else {
                        // TODO IB add LOG.error here
                    }
                }
                if (PhaseInterceptorChain.getCurrentMessage() != null && PhaseInterceptorChain.getCurrentMessage().getExchange() != null) {
                    String rawXMLMessage = (String) PhaseInterceptorChain.getCurrentMessage().getExchange().get(RAW_MESSAGE_XML);
                    removeInheritedHeaderAttributes(cxfHeaderElements, rawXMLMessage);
                } else {
                    // TODO IB add LOG.warn here
                }
            } else {
                // TODO IB add LOG.error here
            }
        } catch (Throwable ex) {
            //TODO IB LOG.error here
        }
    }

    private void removeInheritedHeaderAttributes(List<Element> cxfHeaderElements, String rawXMLMessage) {
        Element rawHeadersElement = getRawHeaderElement(rawXMLMessage);
        if (rawHeadersElement != null) {
            for (Element cxfHeaderElement : cxfHeaderElements) {
                Element matchingRawHeaderElement = getMatchingRawHeaderElement(rawHeadersElement, cxfHeaderElement);
                if (matchingRawHeaderElement != null) {
                    removeInheritedHeaderAttributes(cxfHeaderElement, matchingRawHeaderElement);
                } else {
                    // TODO IB add LOG.error here
                }
            }
        } else {
            // TODO IB add LOG.error here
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
                // TODO IB what is this?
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
                                return child;
                            }
                        }
                    }
                }
            } catch (Exception ex) {
                // TODO IB add LOG.error here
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

                // Now remove the collected attributes from cxfHeaderElement
                for (Attr attrToRemove : toRemove) {
                    String attrToRemoveNs = attrToRemove.getNamespaceURI();
                    String attrToRemoveLocal = attrToRemove.getLocalName();
                    String attrToRemoveName = attrToRemove.getName();
                    try {
                        // TODO IB add LOG.info whenever an attribute is about to be removed
                        if (attrToRemoveLocal != null) {
                            cxfHeaderElement.removeAttributeNS(attrToRemoveNs, attrToRemoveLocal);
                        } else {
                            cxfHeaderElement.removeAttribute(attrToRemoveName);
                        }
                    } catch (Throwable ex) {
                        //TODO IB LOG.error here
                    }
                }
            }
        }
    }
}