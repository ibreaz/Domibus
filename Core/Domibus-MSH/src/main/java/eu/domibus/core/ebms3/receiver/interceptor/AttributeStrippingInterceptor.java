package eu.domibus.core.ebms3.receiver.interceptor;

import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.binding.soap.interceptor.AbstractSoapInterceptor;
import org.apache.cxf.headers.Header;
import org.apache.cxf.phase.Phase;
import org.apache.cxf.ws.security.wss4j.WSS4JInInterceptor;
import org.w3c.dom.Element;

import java.util.List;

public class AttributeStrippingInterceptor extends AbstractSoapInterceptor {

    public AttributeStrippingInterceptor() {
        // Run in the same phase as WSS4J...
        // TODO IB move as soon as possible
        super(Phase.PRE_PROTOCOL);
        // ...but explicitly guarantee it runs BEFORE WSS4J touches the message
        getBefore().add(WSS4JInInterceptor.class.getName());
    }

    @Override
    public void handleMessage(SoapMessage message) {
        // CXF stores the SOAP headers in a list
        List<Header> headers = message.getHeaders();

        for (Header header : headers) {
            // The header object is parsed into a DOM Element by this phase
            if (header.getObject() instanceof Element) {
                Element headerElement = (Element) header.getObject();

                // Target only the eb:Messaging header
                // TODO IB get this from domibus.properties or compare with initial XML (if possible)
                if ("Messaging".equals(headerElement.getLocalName()) &&
                        "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/".equals(headerElement.getNamespaceURI())) {

                    // 1. Strip xsi:schemaLocation
                    headerElement.removeAttributeNS("http://www.w3.org/2001/XMLSchema-instance", "schemaLocation");
                    // Fallback to strip by QName just in case the namespace prefix wasn't mapped perfectly
                    // headerElement.removeAttribute("xsi:schemaLocation");

                    // 2. Strip the custom abc4:a4 attribute
                    headerElement.removeAttributeNS("http://www.abc4.com", "a4");
                    // headerElement.removeAttribute("abc4:a4");

                }
            } else {
                // TODO IB add log here
            }
        }
    }
}