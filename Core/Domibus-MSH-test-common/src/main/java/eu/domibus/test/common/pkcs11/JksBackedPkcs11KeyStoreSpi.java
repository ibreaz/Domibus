package eu.domibus.test.common.pkcs11;

import org.apache.commons.lang3.Strings;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.Key;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.KeyStoreSpi;
import java.security.NoSuchAlgorithmException;
import java.security.UnrecoverableKeyException;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.util.Date;
import java.util.Enumeration;

/**
 * Simulates a PKCS11 keystore, delegates to an in-memory JKS keystore loaded from the classpath
 */
public class JksBackedPkcs11KeyStoreSpi extends KeyStoreSpi {

    private KeyStore delegate;

    @Override
    public void engineLoad(InputStream stream, char[] password) throws IOException, NoSuchAlgorithmException, CertificateException {
        try {
            delegate = KeyStore.getInstance("JKS");
            try (InputStream in = MockPkcs11Provider.openKeystoreResource()) {
                delegate.load(in, MockPkcs11Provider.keystorePassword());
            }
        } catch (KeyStoreException e) {
            throw new IOException("Could not initialize JKS-backed PKCS11 mock keystore", e);
        }
    }

    @Override
    public Key engineGetKey(String alias, char[] password) throws NoSuchAlgorithmException, UnrecoverableKeyException {
        try {
            String keyAlias = Strings.CS.endsWith(alias, "_cert") ? alias.substring(0, alias.length() - "_cert".length()) : alias;
            return delegate.getKey(keyAlias, password == null ? MockPkcs11Provider.keystorePassword() : password);
        } catch (KeyStoreException e) {
            throw new UnrecoverableKeyException("Could not get key for alias " + alias + ": " + e.getMessage());
        }
    }

    @Override
    public Certificate[] engineGetCertificateChain(String alias) {
        try {
            if (isValidCertificateAlias(alias)) {
                return delegate.getCertificateChain(alias.replace("_cert", ""));
            }
            return null;
        } catch (KeyStoreException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public Certificate engineGetCertificate(String alias) {
        try {
            if (isValidCertificateAlias(alias)) {
                return delegate.getCertificate(alias.replace("_cert", ""));
            }
            return null;
        } catch (KeyStoreException e) {
            throw new IllegalStateException(e);
        }
    }

    private boolean isValidCertificateAlias(String alias) {
        return Strings.CS.endsWith(alias, "_cert");
    }

    @Override
    public Date engineGetCreationDate(String alias) {
        try {
            return delegate.getCreationDate(alias);
        } catch (KeyStoreException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void engineSetKeyEntry(String alias, Key key, char[] password, Certificate[] chain) throws KeyStoreException {
        throw new KeyStoreException("HSM mock keystore is read-only");
    }

    @Override
    public void engineSetKeyEntry(String alias, byte[] key, Certificate[] chain) throws KeyStoreException {
        throw new KeyStoreException("HSM mock keystore is read-only");
    }

    @Override
    public void engineSetCertificateEntry(String alias, Certificate cert) throws KeyStoreException {
        throw new KeyStoreException("HSM mock keystore is read-only");
    }

    @Override
    public void engineDeleteEntry(String alias) throws KeyStoreException {
        throw new KeyStoreException("HSM mock keystore is read-only");
    }

    @Override
    public Enumeration<String> engineAliases() {
        try {
            return delegate.aliases();
        } catch (KeyStoreException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public boolean engineContainsAlias(String alias) {
        try {
            return delegate.containsAlias(alias);
        } catch (KeyStoreException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public int engineSize() {
        try {
            return delegate.size();
        } catch (KeyStoreException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public boolean engineIsKeyEntry(String alias) {
        try {
           String keyAlias = Strings.CS.endsWith(alias, "_cert") ? alias.substring(0, alias.length() - "_cert".length()) : alias;
            return delegate.isKeyEntry(keyAlias);
        } catch (KeyStoreException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public boolean engineIsCertificateEntry(String alias) {
        try {
            return delegate.isCertificateEntry(alias);
        } catch (KeyStoreException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public String engineGetCertificateAlias(Certificate cert) {
        try {
            return delegate.getCertificateAlias(cert);
        } catch (KeyStoreException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void engineStore(OutputStream stream, char[] password) {
        throw new UnsupportedOperationException("HSM mock keystore is read-only");
    }
}
