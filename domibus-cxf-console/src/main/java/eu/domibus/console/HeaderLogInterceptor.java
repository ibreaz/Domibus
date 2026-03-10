package eu.domibus.console;

import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.binding.soap.interceptor.AbstractSoapInterceptor;
import org.apache.cxf.headers.Header;
import org.apache.cxf.phase.Phase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import java.util.List;

public class HeaderLogInterceptor extends AbstractSoapInterceptor {
    private static final Logger LOG = LoggerFactory.getLogger(HeaderLogInterceptor.class);

    public HeaderLogInterceptor() {
        super(Phase.PRE_PROTOCOL);
        // Ensure headers are already built by SAAJ before we process them
        addAfter(org.apache.cxf.binding.soap.saaj.SAAJInInterceptor.class.getName());
    }

    @Override
    public void handleMessage(SoapMessage message) {
        try {
            List<Header> cxfHeaders = message.getHeaders();
            for (Header cxfHeader : cxfHeaders) {
                if (cxfHeader != null && cxfHeader.getObject() instanceof Element) {
                    Element headerElement = (Element) cxfHeader.getObject();
                    LOG.info("Logging attributes for header element: {}", headerElement.getNodeName());
                    NamedNodeMap attributes = headerElement.getAttributes();
                    for (int i = 0; i < attributes.getLength(); i++) {
                        Node attribute = attributes.item(i);
                        LOG.info("Attribute: name={}, value={}", attribute.getNodeName(), attribute.getNodeValue());
                    }
                }
            }
        } catch (Throwable ex) {
            LOG.error("Unexpected error while logging SOAP header attributes", ex);
        }
    }
}
