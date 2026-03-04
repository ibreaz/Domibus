package eu.domibus.core.ebms3.receiver.interceptor;

import eu.domibus.api.message.MessageHeaderService;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.BooleanUtils;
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

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    public HeaderAttributesStrippingInterceptor() {
        // Run in the same phase as WSS4J...
        super(Phase.PRE_PROTOCOL);
        // Ensure headers are already built by SAAJ before we process them
        getAfter().add(org.apache.cxf.binding.soap.saaj.SAAJInInterceptor.class.getName());
        // ...and explicitly guarantee it runs BEFORE WSS4J touches the message
        getBefore().add(WSS4JInInterceptor.class.getName());
    }

    @Override
    public void handleMessage(SoapMessage message) {
        if (!isStrippingEnabled()) {
            LOG.debug("HeaderAttributesStrippingInterceptor is disabled by configuration; skipping header attributes stripping.");
            return;
        }
        try {
            // CXF stores the SOAP headers in a list
            List<Header> cxfHeaders = message.getHeaders();
            if (cxfHeaders == null) {
                LOG.error("CXF SOAP message headers list is null; cannot process header attribute stripping.");
                return;
            }
            if (LOG.isDebugEnabled()) {
                LOG.debug("Starting header attributes stripping; CXF header count={}", cxfHeaders.size());
            }
            List<Element> cxfHeaderElements = new java.util.ArrayList<>();
            for (Header cxfHeader : cxfHeaders) {
                if (cxfHeader != null && cxfHeader.getObject() instanceof Element) {
                    cxfHeaderElements.add((Element) cxfHeader.getObject());
                } else {
                    Object obj = (cxfHeader == null) ? null : cxfHeader.getObject();
                    LOG.error("SOAP Header is not an org.w3c.dom.Element; header object type=[{}] value=[{}]",
                            (obj == null ? "null" : obj.getClass().getName()), obj);
                }
            }
            if (PhaseInterceptorChain.getCurrentMessage() == null || PhaseInterceptorChain.getCurrentMessage().getExchange() == null) {
                LOG.error("PhaseInterceptorChain current message or exchange is null; cannot access RAW_MESSAGE_XML for header attribute stripping.");
                return;
            }

            String rawXMLMessage = (String) PhaseInterceptorChain.getCurrentMessage().getExchange().get(RAW_MESSAGE_XML);
            messageHeaderService.removeInheritedHeaderAttributes(cxfHeaderElements, rawXMLMessage);
            if (LOG.isDebugEnabled()) {
                LOG.debug("Completed header attributes stripping for {} header elements.", cxfHeaderElements.size());
            }
        } catch (Throwable ex) {
            LOG.error("Unexpected error while stripping inherited SOAP header attributes", ex);
        }
    }

    private boolean isStrippingEnabled() {
        // defaults to false in case not set or property cannot be read
        try {
            final Boolean enabled = domibusPropertyProvider.getBooleanProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_HEADER_ATTRIBUTES_STRIPPING_ENABLED);
            return BooleanUtils.isTrue(enabled);
        } catch (Throwable t) {
            LOG.warn("Could not read property [{}]; defaulting to false.", DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_HEADER_ATTRIBUTES_STRIPPING_ENABLED, t);
            return false;
        }
    }
}