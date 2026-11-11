package eu.domibus.core.certificate;

import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.DomibusCertificateException;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.pki.KeystorePersistenceInfo;
import eu.domibus.api.pki.KeystorePersistenceService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.property.encryption.PasswordDecryptionService;
import eu.domibus.configuration.spi.DomibusConfigurationManagerSpi;
import eu.domibus.configuration.spi.DomibusResource;
import eu.domibus.core.configuration.DomibusConfigurationManagerSpiProvider;
import eu.domibus.core.property.DomibusRawPropertyProvider;
import eu.domibus.core.spring.DomibusResourceUtil;
import eu.domibus.core.util.backup.BackupService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.core.crypto.MultiDomainCryptoServiceImpl.*;

/**
 * @author Ion Perpegel
 * @since 5.1
 */
public class KeyStorePersistenceServiceImpl implements KeystorePersistenceService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(KeyStorePersistenceServiceImpl.class);

    protected final CertificateHelper certificateHelper;

    private final PasswordDecryptionService passwordDecryptionService;

    private final DomainContextProvider domainContextProvider;

    protected final DomibusPropertyProvider domibusPropertyProvider;

    protected final DomibusRawPropertyProvider domibusRawPropertyProvider;

    private final BackupService backupService;

    public KeyStorePersistenceServiceImpl(CertificateHelper certificateHelper,
                                          PasswordDecryptionService passwordDecryptionService,
                                          DomainContextProvider domainContextProvider,
                                          DomibusPropertyProvider domibusPropertyProvider,
                                          DomibusRawPropertyProvider domibusRawPropertyProvider,
                                          BackupService backupService) {
        this.certificateHelper = certificateHelper;
        this.passwordDecryptionService = passwordDecryptionService;
        this.domainContextProvider = domainContextProvider;
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.domibusRawPropertyProvider = domibusRawPropertyProvider;
        this.backupService = backupService;
    }

    @Override
    public KeystorePersistenceInfo getTrustStorePersistenceInfo() {
        return new TrustStorePersistenceInfoImpl();
    }

    @Override
    public KeystorePersistenceInfo getKeyStorePersistenceInfo() {
        return new KeyStorePersistenceInfoImpl();
    }

    @Override
    public KeyStoreContentInfo loadStore(KeystorePersistenceInfo persistenceInfo) {
        String storePath = persistenceInfo.getFileLocation();
        String storeType = persistenceInfo.getType();

        String storeName = persistenceInfo.getName();
        if (StringUtils.isBlank(storePath)) {
            if (persistenceInfo.isOptional()) {
                LOG.debug("The store location of [{}] is missing (and optional) so exiting.", storeName);
                return null;
            }
            throw new DomibusCertificateException(String.format("Store [%s] is missing and is not optional.", storeName));
        }
        certificateHelper.validateStoreType(storeType, storePath);

        byte[] contentOnDisk = getStoreContentFromFile(storePath, persistenceInfo.getName());
        String password = decrypt(storeName, persistenceInfo.getPassword());

        String fileName = FilenameUtils.getName(storePath);

        KeyStoreContentInfo storeInfo = certificateHelper.createStoreContentInfo(storeName, fileName, contentOnDisk, password, storeType, false);
        storeInfo.setPrivateKeyPasswordProvider(persistenceInfo::getPrivateKeyPasswords);
        return storeInfo;
    }

    @Override
    public void saveStore(KeyStoreContentInfo contentInfo, KeystorePersistenceInfo persistenceInfo) {
        String diskFileLocation = persistenceInfo.getFileLocation();
        String diskFileName = FilenameUtils.getName(diskFileLocation);
        String diskType = persistenceInfo.getType();
        String diskPassword = persistenceInfo.getPassword();
        String storeFileLocation = diskFileLocation;
        if (!StringUtils.equals(contentInfo.getFileName(), diskFileName)) {
            Path newStoreFileLocation = Paths.get(FilenameUtils.getFullPath(diskFileLocation), contentInfo.getFileName());
            storeFileLocation = newStoreFileLocation.toString().replace("\\", "/");
        }

        // the content overwritten by the upload (null if the upload creates the file), put back if updating the properties fails
        byte[] previousContent = storeFileExists(storeFileLocation) ? getStoreContentFromFile(storeFileLocation, persistenceInfo.getName()) : null;
        doSaveStore(contentInfo.getContent(), storeFileLocation, persistenceInfo);

        boolean typeChanged = !Strings.CI.equals(contentInfo.getType(), diskType);
        boolean passwordChanged = !StringUtils.equals(contentInfo.getPassword(), diskPassword);
        try {
            if (typeChanged) {
                LOG.info("Updating the type of store [{}] from [{}] to [{}].", persistenceInfo.getName(), diskType, contentInfo.getType());
                persistenceInfo.updateType(contentInfo.getType());
            }
            if (passwordChanged) {
                LOG.info("Updating the password of store [{}].", persistenceInfo.getName());
                persistenceInfo.updatePassword(contentInfo.getPassword());
            }
            // the location last: changing it reloads the store, which must find the new type and password
            if (!StringUtils.equals(storeFileLocation, diskFileLocation)) {
                LOG.info("Switching store [{}] from the file [{}] to [{}].", persistenceInfo.getName(), diskFileLocation, storeFileLocation);
                persistenceInfo.updateFileLocation(storeFileLocation);
            }
        } catch (RuntimeException e) {
            LOG.warn("Could not update the properties of store [{}]; restoring its previous file, type and password.", persistenceInfo.getName(), e);
            restorePreviousStore(persistenceInfo, storeFileLocation, previousContent, typeChanged, diskType, passwordChanged, diskPassword);
            throw e;
        }
    }

    private void restorePreviousStore(KeystorePersistenceInfo persistenceInfo, String storeFileLocation, byte[] previousContent,
                                      boolean typeChanged, String previousType, boolean passwordChanged, String previousPassword) {
        try {
            if (previousContent == null) {
                deleteStoreFile(storeFileLocation, persistenceInfo);
            } else {
                doSaveStore(previousContent, storeFileLocation, persistenceInfo);
            }
        } catch (Exception ex) {
            LOG.error("Could not restore the store file [{}].", storeFileLocation, ex);
        }
        // a property cannot be set to null; empty is treated as not set
        if (typeChanged) {
            try {
                persistenceInfo.updateType(StringUtils.defaultString(previousType));
            } catch (RuntimeException ex) {
                LOG.error("Could not restore the type of store [{}].", persistenceInfo.getName(), ex);
            }
        }
        if (passwordChanged) {
            try {
                persistenceInfo.updatePassword(StringUtils.defaultString(previousPassword));
            } catch (RuntimeException ex) {
                LOG.error("Could not restore the password of store [{}].", persistenceInfo.getName(), ex);
            }
        }
    }

    protected boolean storeFileExists(String storeFileLocation) {
        return DomibusConfigurationManagerSpiProvider.getConfigurationProvider().exists(storeFileLocation);
    }

    protected void deleteStoreFile(String storeFileLocation, KeystorePersistenceInfo persistenceInfo) {
        DomibusConfigurationManagerSpiProvider.getConfigurationProvider()
                .deleteResource(new DomibusResource(persistenceInfo.getName(), persistenceInfo.getName(), storeFileLocation, null, null, null));
    }

    @Override
    public void saveStore(KeyStore store, KeystorePersistenceInfo persistenceInfo) {
        byte[] content = getContent(store, persistenceInfo);
        byte[] restored = restorePrivateKeyPasswords(content, persistenceInfo);
        doSaveStore(restored, persistenceInfo);
    }

    /**
     * A store loaded from a PKCS12 file whose private keys have their own password is written by BouncyCastle with the store password
     * for all the keys, so the keys of the file being overwritten get their own password back.
     */
    private byte[] restorePrivateKeyPasswords(byte[] content, KeystorePersistenceInfo persistenceInfo) {
        String password = decrypt(persistenceInfo.getName(), persistenceInfo.getPassword());
        return certificateHelper.restorePrivateKeyPasswords(persistenceInfo.getType(), content, () -> getPreviousStoreContent(persistenceInfo),
                password, persistenceInfo::getPrivateKeyPasswords);
    }

    private byte[] getPreviousStoreContent(KeystorePersistenceInfo persistenceInfo) {
        String fileLocation = persistenceInfo.getFileLocation();
        if (!storeFileExists(fileLocation)) {
            return null;
        }
        return getStoreContentFromFile(fileLocation, persistenceInfo.getName());
    }

    @Override
    public void saveStore(byte[] content, KeystorePersistenceInfo persistenceInfo) {
        doSaveStore(content, persistenceInfo);
    }

    private void doSaveStore(byte[] content, KeystorePersistenceInfo persistenceInfo) {
        doSaveStore(content, persistenceInfo.getFileLocation(), persistenceInfo);
    }

    protected void doSaveStore(byte[] storeContent, String storeFileLocation, KeystorePersistenceInfo persistenceInfo) {
        if (storeFileLocation == null) {
            storeFileLocation = persistenceInfo.getFileLocation();
        }
        try {
            backupService.backupFile(storeFileLocation, "backups");
        } catch (DomibusCoreException e) {
            throw new CryptoException("Could not backup store:", e);
        }

        final DomibusConfigurationManagerSpi domibusConfigurationProvider = DomibusConfigurationManagerSpiProvider.getConfigurationProvider();

        DomibusResource domibusResource = new DomibusResource(persistenceInfo.getName(), persistenceInfo.getName(), storeFileLocation, null, new ByteArrayInputStream(storeContent), null);
        domibusConfigurationProvider.storeResource(domibusResource);

    }

    private byte[] getContent(KeyStore store, KeystorePersistenceInfo persistenceInfo) {
        try (ByteArrayOutputStream byteStream = new ByteArrayOutputStream()) {
            String password = persistenceInfo.getPassword();
            String decryptedPassword = decrypt(persistenceInfo.getName(), password);
            store.store(byteStream, decryptedPassword.toCharArray());
            return byteStream.toByteArray();
        } catch (IOException | KeyStoreException | NoSuchAlgorithmException | CertificateException e) {
            throw new CryptoException("Could not persist store:", e);
        }
    }

    protected byte[] getStoreContentFromFile(String location, String name) {
        final DomibusConfigurationManagerSpi domibusConfigurationProvider = DomibusConfigurationManagerSpiProvider.getConfigurationProvider();
        try {
            final DomibusResource resource = domibusConfigurationProvider.getResource(location, name);
            DomibusResourceUtil domibusResourceUtil = new DomibusResourceUtil();
            return domibusResourceUtil.domibusResourceToByteArray(resource);
        } catch (Exception e) {
            throw new DomibusCertificateException("Could not read store from [" + location + "]");
        }
    }

    private String decrypt(String trustName, String password) {
        return passwordDecryptionService.decryptPropertyIfEncrypted(domainContextProvider.getCurrentDomainSafely(),
                trustName + ".password", password);
    }

    /**
     * The passwords configured for the private keys of the keystore of the current domain:
     * the legacy private key password and the private key passwords of all the security profiles.
     */
    private List<String> getConfiguredPrivateKeyPasswords() {
        Domain domain = domainContextProvider.getCurrentDomainSafely();
        if (domain == null) {
            LOG.debug("No current domain, so no configured private key passwords");
            return Collections.emptyList();
        }

        Set<String> passwords = new LinkedHashSet<>();
        passwords.add(domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_KEY_PRIVATE_PASSWORD));
        getSecurityProfilePrivateKeyPasswordProperties(domain)
                .forEach(propertyName -> passwords.add(domibusPropertyProvider.getProperty(domain, propertyName)));
        return passwords.stream()
                .filter(StringUtils::isNotEmpty)
                .toList();
    }

    private List<String> getSecurityProfilePrivateKeyPasswordProperties(Domain domain) {
        return domibusPropertyProvider.getNestedProperties(domain, DOMIBUS_SECURITY_PROFILE).stream()
                .filter(this::isSecurityProfilePrivateKeyPassword)
                .map(nestedPropertyName -> DOMIBUS_SECURITY_PROFILE + "." + nestedPropertyName)
                .toList();
    }

    private boolean isSecurityProfilePrivateKeyPassword(String nestedPropertyName) {
        return Strings.CS.endsWith(nestedPropertyName, "." + DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_SIGN_PASSWORD)
                || Strings.CS.endsWith(nestedPropertyName, "." + DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_DECRYPT_PASSWORD);
    }

    class TrustStorePersistenceInfoImpl implements KeystorePersistenceInfo {

        @Override
        public String getName() {
            return DOMIBUS_TRUSTSTORE_NAME;
        }

        @Override
        public boolean isOptional() {
            return false;
        }

        @Override
        public String getFileLocation() {
            return domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_TRUSTSTORE_LOCATION);
        }

        @Override
        public String getType() {
            return domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_TRUSTSTORE_TYPE);
        }

        @Override
        public String getPassword() {
            return domibusRawPropertyProvider.getRawPropertyValue(DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD);
        }

        @Override
        public String toString() {
            return getName() + ":" + getFileLocation() + ":" + getType() + ":" + getPassword();
        }

        @Override
        public void updatePassword(String password) {
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, password);
        }

        @Override
        public void updateType(String type) {
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_TRUSTSTORE_TYPE, type);
        }

        @Override
        public void updateFileLocation(String fileLocation) {
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_TRUSTSTORE_LOCATION, fileLocation);
        }

        @Override
        public boolean isDownloadable() {
            return true;
        }

        @Override
        public boolean isReadOnly() {
            return false;
        }
    }

    class KeyStorePersistenceInfoImpl implements KeystorePersistenceInfo {

        @Override
        public String getName() {
            return DOMIBUS_KEYSTORE_NAME;
        }

        @Override
        public boolean isOptional() {
            return false;
        }

        @Override
        public String getFileLocation() {
            return domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_KEYSTORE_LOCATION);
        }

        @Override
        public String getType() {
            return domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_KEYSTORE_TYPE);
        }

        @Override
        public String getPassword() {
            return domibusRawPropertyProvider.getRawPropertyValue(DOMIBUS_SECURITY_KEYSTORE_PASSWORD);
        }

        @Override
        public String getKeyEntryPassword() {
            return domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_KEY_PRIVATE_PASSWORD);
        }

        @Override
        public List<String> getPrivateKeyPasswords() {
            return getConfiguredPrivateKeyPasswords();
        }

        @Override
        public String toString() {
            return getName() + ":" + getFileLocation() + ":" + getType() + ":" + getPassword();
        }

        @Override
        public void updatePassword(String password) {
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_KEYSTORE_PASSWORD, password);
        }

        @Override
        public void updateType(String type) {
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_KEYSTORE_TYPE, type);
        }

        @Override
        public void updateFileLocation(String fileLocation) {
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_KEYSTORE_LOCATION, fileLocation);
        }

        @Override
        public boolean isDownloadable() {
            return true;
        }

        @Override
        public boolean isReadOnly() {
            return false;
        }
    }

}
