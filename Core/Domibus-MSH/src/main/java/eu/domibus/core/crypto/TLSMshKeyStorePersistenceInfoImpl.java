package eu.domibus.core.crypto;

import eu.domibus.api.crypto.TLSMshCertificateManager;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.KeystorePersistenceInfo;
import eu.domibus.api.property.DomibusPropertyManager;
import org.springframework.stereotype.Service;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

@Service
public class TLSMshKeyStorePersistenceInfoImpl implements KeystorePersistenceInfo {

    protected final DomibusPropertyManager domibusPropertyManager;

    protected final DomainContextProvider domainContextProvider;

    public TLSMshKeyStorePersistenceInfoImpl(DomibusPropertyManager domibusPropertyManager, DomainContextProvider domainContextProvider) {
        this.domibusPropertyManager = domibusPropertyManager;
        this.domainContextProvider = domainContextProvider;
    }

    @Override
    public String getName() {
        return TLSMshCertificateManager.TLS_MSH_KEYSTORE_NAME;
    }

    @Override
    public String getFileLocation() {
        return domibusPropertyManager.getProperty(getDomainCode(), DOMIBUS_SECURITY_TLS_KEYSTORE_LOCATION);
    }

    @Override
    public boolean isOptional() {
        return true;
    }

    @Override
    public String getType() {
        return domibusPropertyManager.getProperty(getDomainCode(), DOMIBUS_SECURITY_TLS_KEYSTORE_TYPE);
    }

    @Override
    public String getPassword() {
        return domibusPropertyManager.getProperty(getDomainCode(), DOMIBUS_SECURITY_TLS_KEYSTORE_PASSWORD);
    }

    @Override
    public String getKeyEntryPassword() {
        return domibusPropertyManager.getProperty(getDomainCode(), DOMIBUS_SECURITY_TLS_PRIVATE_PASSWORD);
    }

    @Override
    public void updatePassword(String password) {
        domibusPropertyManager.setProperty(getDomainCode(), DOMIBUS_SECURITY_TLS_KEYSTORE_PASSWORD, password);
    }

    @Override
    public void updateType(String type) {
        domibusPropertyManager.setProperty(getDomainCode(), DOMIBUS_SECURITY_TLS_KEYSTORE_TYPE, type);
    }

    @Override
    public void updateFileLocation(String fileLocation) {
        domibusPropertyManager.setProperty(getDomainCode(), DOMIBUS_SECURITY_TLS_KEYSTORE_LOCATION, fileLocation);
    }

    @Override
    public boolean isDownloadable() {
        return true;
    }

    @Override
    public boolean isReadOnly() {
        return false;
    }

    @Override
    public String toString() {
        return getName() + ":" + getFileLocation() + ":" + getType() + ":" + getPassword();
    }

    protected Domain getDomainCode() {
        return domainContextProvider.getCurrentDomain();
    }
}
