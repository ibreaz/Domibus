package eu.domibus.api.pki;

import eu.domibus.api.crypto.CryptoException;
import eu.domibus.core.certificate.CertificateHelper;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.builder.EqualsBuilder;
import org.apache.commons.lang3.builder.HashCodeBuilder;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.security.KeyStore;

public class KeyStoreContentInfo {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(KeyStoreContentInfo.class);

    private final CertificateHelper certificateHelper;

    private String name;

    private String type;

    private String password;

    protected byte[] content;

    private String fileName;

    private boolean allowChangingDiskStoreProps;

    public KeyStoreContentInfo() {
        certificateHelper = new CertificateHelper();
    }

    public KeyStoreContentInfo(CertificateHelper certificateHelper) {
        this.certificateHelper = certificateHelper;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public byte[] getContent() {
        return content;
    }

    public void setContent(byte[] content) {
        this.content = content;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public boolean isAllowChangingDiskStoreProps() {
        return allowChangingDiskStoreProps;
    }

    public void setAllowChangingDiskStoreProps(boolean allowChangingDiskStoreProps) {
        this.allowChangingDiskStoreProps = allowChangingDiskStoreProps;
    }

    /**
     * @see KeystorePersistenceInfo#isReadOnly()
     * @return true if KeyStore is readonly
     */
    public boolean isReadOnly(){
        return false;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;

        if (o == null || getClass() != o.getClass()) return false;

        KeyStoreContentInfo store = (KeyStoreContentInfo) o;

        return new EqualsBuilder()
                .appendSuper(super.equals(o))
                .append(name, store.name)
                .append(type, store.type)
                .append(password, store.password)
                .append(content, store.content)
                .append(fileName, store.fileName)
                .isEquals();
    }

    @Override
    public int hashCode() {
        return new HashCodeBuilder(17, 37)
                .appendSuper(super.hashCode())
                .append(name)
                .append(type)
                .append(password)
                .append(content)
                .append(fileName)
                .toHashCode();
    }

    public KeyStore loadKeyStore() {
        // Try the default provider first (which respects domibus.security.provider.bouncyCastle.position),
        // falling back to BouncyCastle if the default provider cannot load the store.
        // PKCS#12: Supports both modern OpenSSL 3 stores (PBKDF2 with UTF-8 password encoding, which
        //   fails on WebLogic/SUN with BadPaddingException but loads with BC) and Oracle/SUN stores
        //   (UTF-16BE password encoding, which fails on BC and falls back to the default SUN provider).
        // JKS: Loaded by BC if supported, otherwise falls back seamlessly to the default SUN provider.
        KeyStore keyStore = null;
        try (InputStream contentStream = new ByteArrayInputStream(getContent())) {
            keyStore = certificateHelper.getNewKeystore(type, contentStream, getPassword());
        } catch (Exception ex) {
            LOG.warn("Could not load store [{}] with default provider, attempting fallback to BouncyCastle provider: {}",
                    getName(), ex.getMessage());
        }

        if (keyStore != null) {
            return keyStore;
        }

        try (InputStream contentStream = new ByteArrayInputStream(getContent())) {
            keyStore = certificateHelper.getNewKeystore(type, "BC", contentStream, getPassword());
        } catch (Exception ex) {
            throw new CryptoException("Could not load store named " + getName(), ex);
        }

        if (keyStore == null) {
            throw new CryptoException("Could not load store named " + getName());
        }

        return keyStore;
    }
}