package eu.domibus.test.common.pkcs11;

import java.io.IOException;
import java.io.InputStream;
import java.security.Provider;
import java.security.Security;

/**
 * Test-only {@link Provider} that simulates a PKCS11 HSM provider for Domibus integration tests.
 * <p>
 * Registered under the name {@value #PROVIDER_NAME}. Exposes a single service,
 * {@code KeyStore.PKCS11}, implemented by {@link JksBackedPkcs11KeyStoreSpi}, which delegates
 * to a JKS keystore loaded from {@value #KEYSTORE_RESOURCE} on the classpath using password
 * {@value #KEYSTORE_PASSWORD}.
 * <p>
 * Referencing this class (e.g. via {@code Class.forName(...)}) forces its static block to run
 * and registers the provider with the JVM. The registration is idempotent.
 */
public final class MockPkcs11Provider extends Provider {

    public static final String PROVIDER_NAME = "MockPKCS11";
    public static final String KEYSTORE_RESOURCE = "keystores/gateway_keystore.jks";
    public static final String KEYSTORE_PASSWORD = "test123";

    static {
        if (Security.getProvider(PROVIDER_NAME) == null) {
            Security.addProvider(new MockPkcs11Provider());
        }
    }

    public MockPkcs11Provider() {
        super(PROVIDER_NAME, "1.0", "Mock PKCS11 provider for Domibus integration tests");
        put("KeyStore.PKCS11", JksBackedPkcs11KeyStoreSpi.class.getName());
    }

    /**
     * Force class loading so the static block runs and the provider gets registered.
     */
    public static void register() {
    }

    static InputStream openKeystoreResource() throws IOException {
        InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(KEYSTORE_RESOURCE);
        if (in == null) {
            in = MockPkcs11Provider.class.getClassLoader().getResourceAsStream(KEYSTORE_RESOURCE);
        }
        if (in == null) {
            throw new IOException("Mock PKCS11 keystore resource not found on classpath: " + KEYSTORE_RESOURCE);
        }
        return in;
    }

    static char[] keystorePassword() {
        return KEYSTORE_PASSWORD.toCharArray();
    }
}
