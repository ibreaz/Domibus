package eu.domibus.core.util;

import eu.domibus.api.crypto.SecurityProviderService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * @author François Gautier
 * @since 6.0
 */
public class EncryptionUtilImplTest {

    private static final String PASSWORD = "Pąßwörd|ALPHA: α";

    private final EncryptionUtilImpl encryptionUtil = newEncryptionUtil();

    @Test
    public void decrypt_readsTheUtf8BytesOfTheEncryptedPassword() {
        SecretKey secretKey = encryptionUtil.generateSecretKey();
        GCMParameterSpec iv = encryptionUtil.getSecretKeySpec(encryptionUtil.generateIV());

        // the bytes PasswordEncryptionServiceImpl encrypts, whatever the JVM default charset
        byte[] encrypted = encryptionUtil.encrypt(PASSWORD.getBytes(StandardCharsets.UTF_8), secretKey, iv);

        Assertions.assertEquals(PASSWORD, encryptionUtil.decrypt(encrypted, secretKey, iv));
    }

    private static EncryptionUtilImpl newEncryptionUtil() {
        SecurityProviderService securityProviderService = mock(SecurityProviderService.class);
        when(securityProviderService.newSecureRandom()).thenAnswer(invocation -> new SecureRandom());
        return new EncryptionUtilImpl(securityProviderService);
    }
}
