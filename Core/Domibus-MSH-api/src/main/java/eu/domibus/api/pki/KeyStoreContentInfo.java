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
import java.util.Collections;
import java.security.Provider;

public class KeyStoreContentInfo {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(KeyStoreContentInfo.class);

    private final CertificateHelper certificateHelper;

    private String name;

    private String type;

    private String password;

    protected byte[] content;

    private String fileName;

    private boolean allowChangingDiskStoreProps;

    private PrivateKeyPasswordProvider privateKeyPasswordProvider = Collections::emptyList;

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

    public PrivateKeyPasswordProvider getPrivateKeyPasswordProvider() {
        return privateKeyPasswordProvider;
    }

    /**
     * Sets the provider of the passwords to try for the private keys that cannot be decrypted with the store password.
     */
    public void setPrivateKeyPasswordProvider(PrivateKeyPasswordProvider privateKeyPasswordProvider) {
        this.privateKeyPasswordProvider = privateKeyPasswordProvider;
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

    @Override
    public String toString() {
        return "KeyStoreContentInfo {" +
                "name='" + name + '\'' +
                ", type='" + type + '\'' +
                ", fileName='" + fileName + '\'' +
                ", allowChangingDiskStoreProps=" + allowChangingDiskStoreProps +
                '}';
    }

    /** Loads store content using the existing default-provider and BC fallback behavior. */
    public KeyStore loadKeyStore() {
        return certificateHelper.getNewKeystore(type, getContent(), getPassword(), privateKeyPasswordProvider);
    }

    /**
     * Loads store content with the caller's provider when it supports the type,
     * without retrying another implementation after a load failure.
     *
     * @param provider the non-null provider selected for this application operation
     * @return the loaded store; unsupported types retain normal JCA selection
     */
    public KeyStore loadKeyStore(Provider provider) {
        return certificateHelper.getNewKeystore(getType(), getContent(), getPassword(), provider);
    }
}