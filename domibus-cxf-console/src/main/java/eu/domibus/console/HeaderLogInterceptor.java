package eu.domibus.console;

import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.binding.soap.interceptor.AbstractSoapInterceptor;
import org.apache.cxf.headers.Header;
import org.apache.cxf.phase.Phase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;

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
            // CXF stores the SOAP headers in a list
            List<Header> cxfHeaders = message.getHeaders();
            if (cxfHeaders == null) {
                LOG.error("CXF SOAP message headers list is null; cannot process header attributes.");
                return;
            }
            LOG.debug("Starting header log; CXF header count={}", cxfHeaders.size());
            List<Element> cxfHeaderElements = new java.util.ArrayList<>();
            for (Header cxfHeader : cxfHeaders) {
//                if (cxfHeader instanceof org.apache.cxf.binding.soap.SoapHeader soapHeader) {
//                    soapHeader.setMustUnderstand(false);
//                }
                if (cxfHeader != null && cxfHeader.getObject() instanceof Element) {
                    cxfHeaderElements.add((Element) cxfHeader.getObject());
                } else {
                    Object obj = (cxfHeader == null) ? null : cxfHeader.getObject();
                    LOG.error("SOAP Header is not an org.w3c.dom.Element; header object type=[{}] value=[{}]",
                            (obj == null ? "null" : obj.getClass().getName()), obj);
                }
            }
            LOG.debug("Found {} SOAP Header elements.", cxfHeaderElements.size());
        } catch (Throwable ex) {
            LOG.error("Unexpected error while logging SOAP header attributes", ex);
        }
    }
}
