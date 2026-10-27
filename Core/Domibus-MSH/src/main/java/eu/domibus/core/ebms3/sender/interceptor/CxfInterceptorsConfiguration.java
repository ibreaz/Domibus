package eu.domibus.core.ebms3.sender.interceptor;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.crypto.DomibusHsmEncryptedKeyProcessor;
import org.apache.cxf.interceptor.AttachmentOutInterceptor;
import org.apache.cxf.ws.security.wss4j.WSS4JInInterceptor;
import org.apache.cxf.ws.security.wss4j.WSS4JOutInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.xml.namespace.QName;
import java.util.HashMap;
import java.util.Map;

/**
 * @since 5.2
 * @author Cosmin Baciu
 */
@Configuration
public class CxfInterceptorsConfiguration {

    public static final String WSS4J_IN_INTERCEPTOR = "wss4JInInterceptor";
    public static final String WSS4J_OUT_INTERCEPTOR = "wss4JOutInterceptor";

    private static final QName ENCRYPTED_KEY_QNAME =
            new QName("http://www.w3.org/2001/04/xmlenc#", "EncryptedKey");

    @Bean(WSS4J_OUT_INTERCEPTOR)
    public WSS4JOutInterceptor wss4JOutInterceptor() {
        return new WSS4JOutInterceptor();
    }

    @Bean(WSS4J_IN_INTERCEPTOR)
    public WSS4JInInterceptor wss4JInInterceptor(DomibusPropertyProvider domibusPropertyProvider) {
        Map<QName, Object> processorMap = new HashMap<>();
        processorMap.put(ENCRYPTED_KEY_QNAME, new DomibusHsmEncryptedKeyProcessor(domibusPropertyProvider));
        Map<String, Object> properties = new HashMap<>();
        properties.put(WSS4JInInterceptor.PROCESSOR_MAP, processorMap);
        return new WSS4JInInterceptor(properties);
    }

    @Bean("attachmentOutInterceptor")
    public AttachmentOutInterceptor attachmentOutInterceptor() {
        return new AttachmentOutInterceptor();
    }
}
