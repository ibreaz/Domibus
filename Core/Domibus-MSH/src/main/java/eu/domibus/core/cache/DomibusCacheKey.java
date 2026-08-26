package eu.domibus.core.cache;

import eu.domibus.core.encryption.EncryptionUsage;

import java.math.BigInteger;

/**
 * Explicit, immutable cache keys used by methods whose cache identity is derived from several business parameters.
 *
 * @since 5.2.2
 * @author Cosmin Baciu
 */
public interface DomibusCacheKey {

    String getValue();

    record Ocsp(BigInteger certificateSerialNumber,
                String ocspUrl,
                String issuerSubjectName) implements DomibusCacheKey {

        @Override
        public String getValue() {
            return certificateSerialNumber + ocspUrl + issuerSubjectName;
        }
    }

    record CertificateValidation(String domainCode,
                                 String certificateAlias) implements DomibusCacheKey {

        @Override
        public String getValue() {
            return domainCode + certificateAlias;
        }
    }

    record EncryptionKey(String domain,
                         EncryptionUsage encryptionUsage) implements DomibusCacheKey {

        @Override
        public String getValue() {
            return domain + encryptionUsage;
        }
    }

    record DispatchClient(String domain,
                          String endpoint,
                          boolean hasAttachments,
                          String pModeKey,
                          String securityProfileCode) implements DomibusCacheKey {

        @Override
        public String getValue() {
            return domain + endpoint + hasAttachments + pModeKey + securityProfileCode;
        }
    }

    record Property(String value) implements DomibusCacheKey {

        @Override
        public String getValue() {
            return value;
        }
    }

    record DynamicDiscovery(String lookupKey) implements DomibusCacheKey {

        @Override
        public String getValue() {
            return lookupKey;
        }
    }

    record VaultProperty(String propertyKey) implements DomibusCacheKey {

        @Override
        public String getValue() {
            return propertyKey;
        }
    }
}
