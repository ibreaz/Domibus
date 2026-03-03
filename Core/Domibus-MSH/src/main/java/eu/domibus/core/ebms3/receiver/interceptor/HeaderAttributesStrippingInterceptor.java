package eu.domibus.core.ebms3.receiver.interceptor;

import eu.domibus.api.message.MessageHeaderService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.binding.soap.interceptor.AbstractSoapInterceptor;
import org.apache.cxf.headers.Header;
import org.apache.cxf.phase.Phase;
import org.apache.cxf.phase.PhaseInterceptorChain;
import org.apache.cxf.ws.security.wss4j.WSS4JInInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.w3c.dom.Element;
import java.util.List;
import org.springframework.stereotype.Service;

import static eu.domibus.messaging.MessageConstants.RAW_MESSAGE_XML;
// TODO IB add author
// TODO IB describe what this does

/**
 * Interceptor that removes inherited header attributes from the AS4 messages
 * CXF adds to all children of Header attributes from header
 * These break the digest in some cases. We remove these by comparing with RAW_MESSAGE_XML
 *
 * @author Breaz Ionut
 * @since 5.1.10
 */
@Service
public class HeaderAttributesStrippingInterceptor extends AbstractSoapInterceptor {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(HeaderAttributesStrippingInterceptor.class);

    @Autowired
    protected MessageHeaderService messageHeaderService;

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
                    messageHeaderService.removeInheritedHeaderAttributes(cxfHeaderElements, rawXMLMessage);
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
}