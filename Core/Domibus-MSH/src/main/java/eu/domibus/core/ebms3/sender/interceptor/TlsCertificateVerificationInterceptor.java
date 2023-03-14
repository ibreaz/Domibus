package eu.domibus.core.ebms3.sender.interceptor;

import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.DomibusCertificateException;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.cxf.interceptor.AttachmentOutInterceptor;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.message.Message;
import org.apache.cxf.phase.AbstractPhaseInterceptor;
import org.apache.cxf.phase.Phase;
import org.apache.cxf.transport.http.HTTPConduit;
import org.springframework.stereotype.Service;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLPeerUnverifiedException;
import java.io.IOException;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Arrays;

/**
 * A CXF interceptor for HTTPS endpoints that checks whether the server TLS is expired or not.
 * @author Sebastian-Ion TINCU
 * @since 5.1
 */
@Service("tlsCertificateVerificationInterceptor")
public class TlsCertificateVerificationInterceptor extends AbstractPhaseInterceptor<Message> {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(TlsCertificateVerificationInterceptor.class);

    private final CertificateService certificateService;

    public TlsCertificateVerificationInterceptor(CertificateService certificateService) {
        super(Phase.PRE_STREAM);
        super.addBefore(AttachmentOutInterceptor.class.getName());

        this.certificateService = certificateService;
    }

    @Override
    public void handleMessage(Message message) throws Fault {
        Object connection = message.get(HTTPConduit.KEY_HTTP_CONNECTION);
        if (connection instanceof HttpsURLConnection) {
            LOG.debug("Validating server TLS certificates");
            Certificate[] serverCertificates;

            LOG.debug("Connecting eagerly to fetch TLS server certificates");
            try {
                ((HttpsURLConnection) connection).connect();
            } catch (IOException e) {
                throw new Fault(e);
            }

            LOG.debug("Retrieving TLS server certificates");
            try {
                serverCertificates = ((HttpsURLConnection) connection).getServerCertificates();
            } catch (SSLPeerUnverifiedException e) {
                throw new Fault(e);
            }



            if (serverCertificates != null) {
                Arrays.stream(serverCertificates)
                        .filter(certificate -> certificate instanceof X509Certificate)
                        .peek(certificate -> LOG.trace("Checking server certificate for expiration [{}]", certificate))
                        .filter(certificate -> !certificateService.isCertificateValid((X509Certificate) certificate))
                        .peek(certificate -> LOG.error("Found expired server certificate [{}]", certificate))
                        .findAny()
                        .ifPresent(certificate -> { throw new DomibusCertificateException("Server certificate expired"); });
            }
        }
    }
}
