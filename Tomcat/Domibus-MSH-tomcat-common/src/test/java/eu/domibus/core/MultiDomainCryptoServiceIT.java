package eu.domibus.core;

import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.pki.CertificateEntry;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.pki.KeystorePersistenceInfo;
import eu.domibus.api.property.encryption.PasswordEncryptionService;
import eu.domibus.api.security.StoreEntry;
import eu.domibus.core.crypto.spi.CryptoSpiException;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.test.common.PKIUtil;
import org.apache.commons.collections.EnumerationUtils;
import org.apache.commons.lang3.time.DateUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyPair;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.core.crypto.MultiDomainCryptoServiceImpl.DOMIBUS_TRUSTSTORE_NAME;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * @author Ion Perpegel
 * @since 5.0
 */

public class MultiDomainCryptoServiceIT extends MultiDomainCryptoServiceBase {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MultiDomainCryptoServiceIT.class);

    @Autowired
    PasswordEncryptionService passwordEncryptionService;

    @BeforeEach
    public void initializeTest() {
        setClusteredProperty(false);
    }

    @Test
    public void replaceTrustStore() throws IOException {
        String newStoreName = "gateway_truststore2.p12";
        String storePassword = "test123";

//        Path path = getPath(newStoreName);
        byte[] content = getKeystoreContentForDomainFromClasspath(newStoreName, domain);
        KeyStoreContentInfo storeInfo = certificateHelper.createStoreContentInfo(DOMIBUS_TRUSTSTORE_NAME, newStoreName, content, storePassword, false);

        KeyStore initialStore = multiDomainCryptoService.getTrustStore(domain);
        KeyStoreContentInfo initialStoreContent = multiDomainCryptoService.getTrustStoreContent(domain);
        List<StoreEntry> initialStoreEntries = multiDomainCryptoService.getTrustStoreEntries(domain);

        multiDomainCryptoService.replaceTrustStore(domain, storeInfo);

        KeyStore newStore = multiDomainCryptoService.getTrustStore(domain);
        List<StoreEntry> newStoreEntries = multiDomainCryptoService.getTrustStoreEntries(domain);
        KeyStoreContentInfo newStoreContent = multiDomainCryptoService.getTrustStoreContent(domain);

        Assertions.assertNotEquals(initialStore, newStore);
        Assertions.assertNotEquals(initialStoreContent.getContent(), newStoreContent.getContent());
        Assertions.assertNotEquals(initialStoreEntries.size(), newStoreEntries.size());
    }

    @Test
    public void replaceTrustStoreWithDifferentTypeAndPassword() throws IOException {
        String initialPassword = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD);

        try {
            domibusPropertyProvider.setProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, "test123");

            Domain domain = DomainService.DEFAULT_DOMAIN;
            String initialLocation = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_LOCATION);
            String initialType = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_TYPE);

            String newStoreName = "gateway_truststore_diffPass.p12";
            String newStorePassword = "test1234";

//            Path path = getPath(newStoreName);
            byte[] content = getResourceFromClasspath("keystores/" + newStoreName);//  Files.readAllBytes(path);
            KeyStoreContentInfo storeInfo = certificateHelper.createStoreContentInfo(DOMIBUS_TRUSTSTORE_NAME, newStoreName, content, newStorePassword, false);

            KeyStore initialStore = multiDomainCryptoService.getTrustStore(domain);
            KeyStoreContentInfo initialStoreContent = multiDomainCryptoService.getTrustStoreContent(domain);
            List<StoreEntry> initialStoreEntries = multiDomainCryptoService.getTrustStoreEntries(domain);

            multiDomainCryptoService.replaceTrustStore(domain, storeInfo);

            String newLocation = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_LOCATION);
            String newType = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_TYPE);
            String newPassword = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD);

            // initial properties didn't change
            Assertions.assertEquals(initialLocation, newLocation);
            Assertions.assertEquals(initialType, newType);
            Assertions.assertEquals(initialPassword, newPassword);

            // can still open the store
            KeyStore newStore = multiDomainCryptoService.getTrustStore(domain);
            List<StoreEntry> newStoreEntries = multiDomainCryptoService.getTrustStoreEntries(domain);
            KeyStoreContentInfo newStoreContent = multiDomainCryptoService.getTrustStoreContent(domain);

            Assertions.assertNotEquals(initialStore, newStore);
            Assertions.assertNotEquals(initialStoreContent.getContent(), newStoreContent.getContent());
            Assertions.assertNotEquals(initialStoreEntries.size(), newStoreEntries.size());

        } finally {
            domibusPropertyProvider.setProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, initialPassword);
        }
    }

    @Test
    public void replaceTrustStoreWithDifferentTypeAndPasswordWhenCurrentStoreIsBroken() throws IOException {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        String initialLocation = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_LOCATION);
        String initialType = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_TYPE);
        String initialPassword = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD);
        //change the password domibus property to incur error when trying to get it
        domibusPropertyProvider.setProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, "test111");
        String modifiedInitialPassword = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD);

        String newStoreName = "gateway_truststore_diffPass.p12";
        String newStorePassword = "test1234";

        Path path = Paths.get(domibusConfigurationService.getConfigLocation(), KEYSTORES, newStoreName);
        byte[] content = Files.readAllBytes(path);
        KeyStoreContentInfo storeInfo = certificateHelper.createStoreContentInfo(DOMIBUS_TRUSTSTORE_NAME, newStoreName, content, newStorePassword, false);

        // error trying to check that the store is changed on disk and reload since the password is not correct
        Assertions.assertThrows(CryptoException.class, () -> multiDomainCryptoService.isTrustStoreChangedOnDisk(domain));
        Assertions.assertThrows(CryptoSpiException.class, () -> multiDomainCryptoService.resetTrustStore(domain));

        // still can replace it
        multiDomainCryptoService.replaceTrustStore(domain, storeInfo);

        String newLocation = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_LOCATION);
        String newType = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_TYPE);
        String newPassword = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD);

        // initial properties didn't change
        Assertions.assertEquals(initialLocation, newLocation);
        Assertions.assertEquals(initialType, newType);
        Assertions.assertEquals(modifiedInitialPassword, newPassword);

        // can still open the store
        List<StoreEntry> newStoreEntries = multiDomainCryptoService.getTrustStoreEntries(domain);

        Assertions.assertEquals(1, newStoreEntries.size());
    }

    @Test
    public void getTrustStoreEntries() {
        String initialPassword = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD);

        try {
            domibusPropertyProvider.setProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, "test123");
            List<StoreEntry> trustStoreEntries = multiDomainCryptoService.getTrustStoreEntries(DomainService.DEFAULT_DOMAIN);

            KeystorePersistenceInfo trustPersistInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
            List<StoreEntry> trustStoreEntries2 = certificateService.getStoreEntries(trustPersistInfo);

            Assertions.assertEquals(trustStoreEntries2.size(), trustStoreEntries.size());
            Assertions.assertEquals(trustStoreEntries2.get(0), trustStoreEntries.get(0));

            Assertions.assertEquals(2, trustStoreEntries.size());
        } finally {
            domibusPropertyProvider.setProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, initialPassword);
        }
    }

    @Test
    public void getTrustStoreEntriesWithEncryptedTruststorePassword() {
        String initialPassword = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD);
        String initialEncryptionActive = domibusPropertyProvider.getProperty(domain, DOMIBUS_PASSWORD_ENCRYPTION_ACTIVE);

        try {
            propertyChangeManager.setInternalOrExternalProperty(domain, DOMIBUS_PASSWORD_ENCRYPTION_ACTIVE, "true", true);

            String encryptedPassword = passwordEncryptionService.encryptProperty(domain,
                    DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, initialPassword).getFormattedBase64EncryptedValue();
            propertyChangeManager.setInternalOrExternalProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, encryptedPassword, true);

            List<StoreEntry> trustStoreEntries = multiDomainCryptoService.getTrustStoreEntries(DomainService.DEFAULT_DOMAIN);

            KeystorePersistenceInfo trustPersistInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
            List<StoreEntry> trustStoreEntries2 = certificateService.getStoreEntries(trustPersistInfo);

            Assertions.assertEquals(trustStoreEntries2.size(), trustStoreEntries.size());
            Assertions.assertEquals(trustStoreEntries2.get(0), trustStoreEntries.get(0));
            Assertions.assertEquals(2, trustStoreEntries.size());
        } finally {
            domibusPropertyProvider.setProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, initialPassword);
            propertyChangeManager.setInternalOrExternalProperty(domain, DOMIBUS_PASSWORD_ENCRYPTION_ACTIVE, initialEncryptionActive, true);
        }
    }

    @Test
    public void addCertificate() throws IOException {
        List<StoreEntry> initialStoreEntries = multiDomainCryptoService.getTrustStoreEntries(domain);
        Assertions.assertEquals(2, initialStoreEntries.size());

        String certName = "green_gw.cer";
        byte[] content = getKeystoreContentForDomainFromClasspath(certName, domain);
        String green_gw = "green_gw";
        X509Certificate x509Certificate = certificateService.loadCertificate(Base64.getEncoder().encodeToString(content));
        multiDomainCryptoService.addCertificatesToTrustStore(domainContextProvider.getCurrentDomain(), Arrays.asList(new CertificateEntry(green_gw, x509Certificate)), true);

        List<StoreEntry> trustStoreEntries = multiDomainCryptoService.getTrustStoreEntries(domain);
        assertNotNull(trustStoreEntries);
        List<String> trustStoreEntryNames = trustStoreEntries.stream().map(StoreEntry::getName).collect(Collectors.toList());
        assertThat("Truststore entry size is not as expected: " + trustStoreEntryNames, trustStoreEntryNames, hasSize(3));
        assertThat("Truststore doesn't contain the expected alias: " + trustStoreEntryNames, trustStoreEntryNames, hasItem(green_gw));
    }

    @Test
    public void addCertificatesWithSameIssuerSN() throws Exception {
        PKIUtil pkiUtil = new PKIUtil();
        KeyPair keyPair1 = PKIUtil.generateKeyPair();
        KeyPair keyPair2 = PKIUtil.generateKeyPair();
        Date notBefore = DateUtils.addDays(Calendar.getInstance().getTime(), -30);
        Date notAfter = DateUtils.addDays(Calendar.getInstance().getTime(), 30);
        final X509Certificate newCert1 = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(1),
                "C=BE,O=eDelivery,CN=new_certif", notBefore, notAfter, keyPair1);
        final X509Certificate newCert2 = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(1),
                "C=BE,O=eDelivery,CN=new_certif", notBefore, notAfter, keyPair2);

        multiDomainCryptoService.addCertificatesToTrustStore(domain, Arrays.asList(new CertificateEntry("new_cert1", newCert1)), true);
        Throwable exception = Assertions.assertThrows(Exception.class,
                () -> multiDomainCryptoService.addCertificatesToTrustStore(domain, Arrays.asList(new CertificateEntry("new_cert2", newCert2)), true)
        );
        assertThat(exception.getMessage(), containsString("Duplicate Issuer and Serial Number found"));
    }

    @Test
    public void addSameCertificateTwiceWithDiffAlias() throws Exception {
        PKIUtil pkiUtil = new PKIUtil();
        KeyPair keyPair1 = PKIUtil.generateKeyPair();
        Date notBefore = DateUtils.addDays(Calendar.getInstance().getTime(), -30);
        Date notAfter = DateUtils.addDays(Calendar.getInstance().getTime(), 30);
        final X509Certificate newCert1 = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(1),
                "C=BE,O=eDelivery,CN=new_certif", notBefore, notAfter, keyPair1);

        multiDomainCryptoService.addCertificatesToTrustStore(domain, Arrays.asList(new CertificateEntry("new_cert3", newCert1)), true);
        multiDomainCryptoService.addCertificatesToTrustStore(domain, Arrays.asList(new CertificateEntry("new_cert4", newCert1)), true);
    }

    @Test
    public void getCertificateFromTruststore() throws KeyStoreException {
        String initialPassword = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD);

        try {
            domibusPropertyProvider.setProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, "test123");

            List<StoreEntry> initialStoreEntries = multiDomainCryptoService.getTrustStoreEntries(domain);

            Assertions.assertEquals(2, initialStoreEntries.size());

            String blue_gw = "blue_gw";
            X509Certificate certificateFromTruststore = multiDomainCryptoService.getCertificateFromTruststore(domain, blue_gw);

            Assertions.assertTrue(certificateFromTruststore.getIssuerDN().getName().contains(blue_gw));

        } finally {
            domibusPropertyProvider.setProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, initialPassword);
        }
    }

    @Test
    public void getTrustStoreReplaceTrustStore() throws KeyStoreException, IOException {
        String fileName = "cefsupportgwtruststore.p12";

        KeyStore trustStore = multiDomainCryptoService.getTrustStore(domain);
        Assertions.assertTrue(trustStore.containsAlias("blue_gw"));

//        Path path = getPath(file_name);
        byte[] content = getKeystoreContentForDomainFromClasspath(fileName, domain);

        String password = "test123";
        KeyStoreContentInfo storeInfo = certificateHelper.createStoreContentInfo(DOMIBUS_TRUSTSTORE_NAME, fileName, content, password, false);

        multiDomainCryptoService.replaceTrustStore(DomainService.DEFAULT_DOMAIN, storeInfo);

        trustStore = multiDomainCryptoService.getTrustStore(domain);
        Assertions.assertTrue(trustStore.containsAlias("ceftestparty4gw"));
    }

    @Test
    public void isCertificateChainValid() {
        String blue_gw = "blue_gw";

        String initialPassword = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD);

        try {
            domibusPropertyProvider.setProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, "test123");
            boolean certificateChainValid = multiDomainCryptoService.isCertificateChainValid(domainContextProvider.getCurrentDomain(), blue_gw);
            Assertions.assertTrue(certificateChainValid);
        } finally {
            domibusPropertyProvider.setProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, initialPassword);
        }
    }

    /**
     * A validation result is cached for the certificate it was computed for. When the certificate held under an
     * alias is replaced, as dynamic discovery does when a renewed certificate is published, the result of the
     * previous certificate must not be reused: an expired certificate replaced by a valid one is valid at once.
     */
    @Test
    public void replacedCertificateIsValidatedAgain() {
        final String alias = "renewed_gw";
        final String subject = "CN=" + alias + ",OU=Domibus,O=eDelivery,C=EU";
        final Date now = Calendar.getInstance().getTime();
        final X509Certificate expiredCertificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(17741),
                subject, DateUtils.addDays(now, -30), DateUtils.addDays(now, -1));
        final X509Certificate renewedCertificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(17742),
                subject, DateUtils.addDays(now, -1), DateUtils.addDays(now, 30));
        Assertions.assertTrue(multiDomainCryptoService.addCertificateToTrustStore(domain, expiredCertificate, alias, true));
        Assertions.assertFalse(multiDomainCryptoService.isCertificateChainValid(domain, alias),
                "The expired certificate is not valid, and that result is cached");

        Assertions.assertTrue(multiDomainCryptoService.addCertificateToTrustStore(domain, renewedCertificate, alias, true));

        Assertions.assertTrue(multiDomainCryptoService.isCertificateChainValid(domain, alias),
                "The renewed certificate must be validated itself, not answered with the cached result of the expired one");
    }

    @Test
    public void removeCertificate() {
        String initialPassword = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD);

        try {
            domibusPropertyProvider.setProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, "test123");

            List<StoreEntry> trustStoreEntries = multiDomainCryptoService.getTrustStoreEntries(domain);
            Assertions.assertEquals(2, trustStoreEntries.size());

            String red_gw = "red_gw";
            boolean removed = multiDomainCryptoService.removeCertificateFromTrustStore(domainContextProvider.getCurrentDomain(), red_gw);

            Assertions.assertTrue(removed);
            trustStoreEntries = multiDomainCryptoService.getTrustStoreEntries(domain);
            Assertions.assertEquals(1, trustStoreEntries.size());
            Assertions.assertTrue(trustStoreEntries.stream().noneMatch(entry -> entry.getName().equals(red_gw)));
        } finally {
            domibusPropertyProvider.setProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, initialPassword);
        }
    }

    @Test
    public void removeSameCertificate() {
        String initialPassword = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD);

        try {
            domibusPropertyProvider.setProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, "test123");

            List<StoreEntry> trustStoreEntries = multiDomainCryptoService.getTrustStoreEntries(domain);
            Assertions.assertEquals(2, trustStoreEntries.size());

            String red_gw = "red_gw";
            boolean removed = multiDomainCryptoService.removeCertificateFromTrustStore(domainContextProvider.getCurrentDomain(), red_gw);

            Assertions.assertTrue(removed);
            trustStoreEntries = multiDomainCryptoService.getTrustStoreEntries(domain);
            Assertions.assertEquals(1, trustStoreEntries.size());
            Assertions.assertTrue(trustStoreEntries.stream().noneMatch(entry -> entry.getName().equals(red_gw)));

            removed = multiDomainCryptoService.removeCertificateFromTrustStore(domainContextProvider.getCurrentDomain(), red_gw);

            Assertions.assertFalse(removed);
            trustStoreEntries = multiDomainCryptoService.getTrustStoreEntries(domain);
            Assertions.assertEquals(1, trustStoreEntries.size());
            Assertions.assertTrue(trustStoreEntries.stream().noneMatch(entry -> entry.getName().equals(red_gw)));

        } finally {
            domibusPropertyProvider.setProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, initialPassword);
        }
    }

    @Test
    public void isChangedOnDisk() throws KeyStoreException, IOException, CertificateException, NoSuchAlgorithmException {
        String initialPassword = domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD);
        String newCertificateAlias = "tmp_cert";
        char[] password = "test123".toCharArray();
        try {
            domibusPropertyProvider.setProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, "test123");

            KeyStore trustStore = multiDomainCryptoService.getTrustStore(domain);
            Assertions.assertTrue(trustStore.containsAlias("blue_gw"));

            List<StoreEntry> initialStoreEntries = multiDomainCryptoService.getTrustStoreEntries(domain);
            Assertions.assertEquals(2, initialStoreEntries.size());

            String truststorePath = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_TRUSTSTORE_LOCATION);
            addCertificateAndPersist(newCertificateAlias, password, truststorePath);

            boolean isChangedOnDisk = multiDomainCryptoService.isTrustStoreChangedOnDisk(domain);
            Assertions.assertTrue(isChangedOnDisk, "The keyStore on disk should have changed. Found: "
                    +  EnumerationUtils.toList(multiDomainCryptoService.getTrustStore(domain).aliases()));

            trustStore = multiDomainCryptoService.getTrustStore(domain);
            Assertions.assertFalse(trustStore.containsAlias(newCertificateAlias));

            multiDomainCryptoService.resetTrustStore(domain);
            trustStore = multiDomainCryptoService.getTrustStore(domain);
            Assertions.assertTrue(trustStore.containsAlias(newCertificateAlias));
        } finally {
            domibusPropertyProvider.setProperty(domain, DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, initialPassword);
            String truststorePath = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_TRUSTSTORE_LOCATION);
            deleteCertificateAndPersist(newCertificateAlias, password, truststorePath);
        }
    }

    private void deleteCertificateAndPersist(String newCertificateAlias, char[] password, String truststorePath) throws IOException, NoSuchAlgorithmException, CertificateException, KeyStoreException {
        KeyStore keyStore = pkiUtil.loadKeyStore(truststorePath, password);
        try (FileInputStream fis = new FileInputStream(truststorePath)) {
            keyStore.load(fis, password);
        }
        keyStore.deleteEntry(newCertificateAlias);
        try (FileOutputStream fos = new FileOutputStream(truststorePath)) {
            keyStore.store(fos, password);
        }
    }

    private void addCertificateAndPersist(String newCertificateAlias, char[] password, String truststorePath) throws IOException, KeyStoreException, CertificateException, NoSuchAlgorithmException {
        KeyStore keyStore = pkiUtil.loadKeyStore(truststorePath, password);
        final X509Certificate x509Certificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(10L),
                "CN=red_gw,OU=Domibus,O=eDelivery,C=EU",
                DateUtils.addDays(Calendar.getInstance().getTime(), -1),
                DateUtils.addDays(Calendar.getInstance().getTime(), 100));
        keyStore.setCertificateEntry(newCertificateAlias, x509Certificate);
        try (FileOutputStream fos = new FileOutputStream(truststorePath)) {
            keyStore.store(fos, password);
        }
    }
}
