package eu.domibus.core.ebms3.receiver;

import eu.domibus.core.crypto.Wss4JMultiDomainCryptoProvider;
import org.apache.cxf.ws.security.wss4j.WSS4JOutInterceptor;
import org.apache.wss4j.common.crypto.Crypto;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.apache.wss4j.dom.handler.RequestData;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class DomibusWSS4JOutInterceptor extends WSS4JOutInterceptor {

    @Autowired
    Wss4JMultiDomainCryptoProvider wss4JMultiDomainCryptoProvider;

    @Override
    protected Crypto loadCryptoFromPropertiesFile(String propFilename, RequestData reqData) throws WSSecurityException {
        return wss4JMultiDomainCryptoProvider;
    }
}
