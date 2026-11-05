package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.crypto.SecurityProviderService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.europa.ec.dynamicdiscovery.core.extension.IExtension;
import eu.europa.ec.dynamicdiscovery.core.extension.IObjectReader;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.AbstractExtension;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.AbstractServiceMetadataReader;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.oasis10.OasisSMP10Extension;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.oasis10.OasisSMP10ServiceMetadataReader;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.oasis20.OasisSMP20Extension;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.oasis20.OasisSMP20ServiceMetadataReader;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.peppol.PeppolSMPExtension;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.peppol.PeppolSMPServiceMetadataReader;
import eu.europa.ec.dynamicdiscovery.model.SMPServiceMetadata;
import org.springframework.stereotype.Component;

import javax.xml.namespace.QName;
import java.io.ByteArrayInputStream;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.List;

/**
 * Applies optional BC certificate parsing to built-in SMP extensions while retaining their
 * configured lookup services, paths and protocol readers. Custom extensions keep their own behavior.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Component
public class DomibusSmpExtensions {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusSmpExtensions.class);

    private final SecurityProviderService securityProviderService;

    /**
     * Uses the application provider policy when configuring each discovery client.
     *
     * @param securityProviderService provider selection shared by Domibus operations
     */
    public DomibusSmpExtensions(SecurityProviderService securityProviderService) {
        this.securityProviderService = securityProviderService;
    }

    /**
     * Retains a configured extension unless BC is forced for a built-in SMP implementation.
     * Exact-class checks preserve custom subclasses, which may implement different parsing rules.
     *
     * @param extension extension already resolved from the configured Spring bean
     * @return original extension or a wrapper changing only metadata certificate parsing
     */
    IExtension withSecurityProvider(IExtension extension) {
        if (!securityProviderService.isBouncyCastleSelectionForced()) {
            return extension;
        }

        AbstractServiceMetadataReader<?> certificateReader;
        if (extension.getClass() == PeppolSMPExtension.class) {
            certificateReader = peppolReader(extension);
        } else if (extension.getClass() == OasisSMP10Extension.class) {
            certificateReader = oasis10Reader(extension);
        } else if (extension.getClass() == OasisSMP20Extension.class) {
            certificateReader = oasis20Reader(extension);
        } else {
            LOG.debug("Keeping custom SMP extension [{}] unchanged", extension.getClass().getName());
            return extension;
        }
        return new CertificateParsingExtension(extension, certificateReader);
    }

    /** Builds the BC Peppol reader with the configured invalid-service handling policy. */
    private PeppolSMPServiceMetadataReader peppolReader(IExtension extension) {
        QName metadataName = new QName(PeppolSMPExtension.NAMESPACE, "SignedServiceMetadata");
        IObjectReader<?, ?> originalParser = extension.getParser(metadataName, SMPServiceMetadata.class);
        PeppolSMPServiceMetadataReader original = (PeppolSMPServiceMetadataReader) originalParser;
        return new PeppolSMPServiceMetadataReader(original.isIgnoreInvalidServices()) {
            /** Selects BC for endpoint and redirection certificates read by the library parser. */
            @Override
            protected X509Certificate getX509CertificateFromByteArray(byte[] content, String endpoint) {
                return readCertificate(content, endpoint);
            }
        };
    }

    /** Builds the BC OASIS 1.0 reader with the configured invalid-service handling policy. */
    private OasisSMP10ServiceMetadataReader oasis10Reader(IExtension extension) {
        QName metadataName = new QName(OasisSMP10Extension.NAMESPACE, "SignedServiceMetadata");
        IObjectReader<?, ?> originalParser = extension.getParser(metadataName, SMPServiceMetadata.class);
        OasisSMP10ServiceMetadataReader original = (OasisSMP10ServiceMetadataReader) originalParser;
        return new OasisSMP10ServiceMetadataReader(original.isIgnoreInvalidServices()) {
            /** Selects BC for endpoint and redirection certificates read by the library parser. */
            @Override
            protected X509Certificate getX509CertificateFromByteArray(byte[] content, String endpoint) {
                return readCertificate(content, endpoint);
            }
        };
    }

    /** Builds the BC OASIS 2.0 reader with the configured invalid-service handling policy. */
    private OasisSMP20ServiceMetadataReader oasis20Reader(IExtension extension) {
        QName metadataName = new QName("http://docs.oasis-open.org/bdxr/ns/SMP/2/ServiceMetadata", "ServiceMetadata");
        IObjectReader<?, ?> originalParser = extension.getParser(metadataName, SMPServiceMetadata.class);
        OasisSMP20ServiceMetadataReader original = (OasisSMP20ServiceMetadataReader) originalParser;
        return new OasisSMP20ServiceMetadataReader(original.isIgnoreInvalidServices()) {
            /** Selects BC for endpoint and redirection certificates read by the library parser. */
            @Override
            protected X509Certificate getX509CertificateFromByteArray(byte[] content, String endpoint) {
                return readCertificate(content, endpoint);
            }
        };
    }

    /**
     * Reads an SMP certificate using BC; absent or malformed certificates retain the library's null result.
     * A missing required BC provider propagates the Domibus configuration failure.
     */
    private X509Certificate readCertificate(byte[] content, String endpoint) {
        if (content == null) {
            LOG.debug("Null certificate content for endpoint [{}]", endpoint);
            return null;
        }
        try {
            CertificateFactory certificateFactory = CertificateFactory.getInstance("X.509", securityProviderService.getProvider());
            ByteArrayInputStream certificateContent = new ByteArrayInputStream(content);
            return (X509Certificate) certificateFactory.generateCertificate(certificateContent);
        } catch (CertificateException e) {
            // Preserve dynamic-discovery-client behavior: log the failure and return null.
            LOG.error("Cannot read certificate for endpoint [{}]", endpoint, e);
            return null;
        }
    }

    /**
     * Retains discovery configuration and delegates non-metadata parsing to the configured extension.
     *
     * @author Cosmin Baciu
     * @since 5.2.2
     */
    private static final class CertificateParsingExtension extends AbstractExtension {

        private final IExtension extension;

        /** Wraps one extension with its BC metadata reader without mutating the original. */
        private CertificateParsingExtension(IExtension extension, AbstractServiceMetadataReader<?> certificateReader) {
            this.extension = extension;
            parsers = Collections.singletonList(certificateReader);
        }

        /** Reuses the original parser when the requested document is not SMP service metadata. */
        @Override
        public <T, C> IObjectReader<T, C> getParser(QName qName, Class<T> clazz) {
            IObjectReader<T, C> parser = super.getParser(qName, clazz);
            if (parser != null) {
                return parser;
            }
            return extension.getParser(qName, clazz);
        }

        /** Retains configured DNS services and their lookup order. */
        @Override
        public List<String> lookupServices() {
            return extension.lookupServices();
        }

        /** Retains the configured publisher URL path. */
        @Override
        public String contextPath() {
            return extension.contextPath();
        }

        /** Retains the configured metadata URL path. */
        @Override
        public String subContextPath() {
            return extension.subContextPath();
        }

        /** Retains the extension identifier used by the discovery client. */
        @Override
        public String getExtensionIdentifier() {
            return extension.getExtensionIdentifier();
        }
    }
}
