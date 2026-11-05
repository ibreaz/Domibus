package eu.domibus.plugin.ws.backend.dispatch;

import eu.domibus.api.crypto.SecurityProviderService;
import eu.domibus.api.crypto.CryptoException;
import eu.domibus.ext.delegate.services.crypto.SecurityProviderServiceDelegate;
import eu.domibus.ext.exceptions.CryptoExtException;
import eu.domibus.ext.services.SecurityProviderExtService;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Checks Spring wiring and exception translation for the security provider extension service.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
public class WSPluginBouncyCastleSelectionTest {
    /** Preserves Spring interface wiring and maps checked/core failures to extension exceptions with causes. */
    @Test
    public void extensionServiceTranslatesCoreCryptoFailures() throws Exception {
        SecurityProviderService core = mock(SecurityProviderService.class);
        CryptoException failure = new CryptoException("BC is unavailable");
        when(core.sha256()).thenThrow(failure);
        when(core.getProvider()).thenThrow(failure);
        when(core.newSecureRandom()).thenThrow(failure);
        java.security.cert.CertificateException certificateFailure = new java.security.cert.CertificateException("Invalid type");
        when(core.certificateFactory("invalid")).thenThrow(certificateFailure);
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(SecurityProviderService.class, () -> core);
            context.register(SecurityProviderServiceDelegate.class);
            context.refresh();
            SecurityProviderExtService service = context.getBean(SecurityProviderExtService.class);
            assertSame(failure, assertThrows(CryptoExtException.class, service::sha256).getCause());
            assertSame(failure, assertThrows(CryptoExtException.class, service::getProvider).getCause());
            assertSame(failure, assertThrows(CryptoExtException.class, service::newSecureRandom).getCause());
            assertSame(certificateFailure, assertThrows(CryptoExtException.class, () -> service.certificateFactory("invalid")).getCause());
        }
    }

}
