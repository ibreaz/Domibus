package eu.domibus.core.crypto;

import eu.domibus.api.pki.DomibusCertificateException;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.CertificatePurpose;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.core.ebms3.SoapElementsExtractorUtilImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class SecurityProfileServiceImplTest {
    @Mock
    SoapElementsExtractorUtilImpl soapElementsExtractorUtil;
    @Mock
    DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    SecurityProfileHelper securityProfileHelper;
    @InjectMocks
    SecurityProfileServiceImpl securityProfileService;

    @ParameterizedTest
    @ValueSource(strings = {"domibus_c3dom2_gw_rsa_decrypt", "domibus_c3dom2_gw_rsa_decrypt_key"})
    void extractCertificatePurposeCorrectValue(String alias) {
        CertificatePurpose certificatePurpose = securityProfileService.extractCertificatePurpose(alias);
        assertEquals(CertificatePurpose.DECRYPT, certificatePurpose);
    }

    @Test
    void extractCertificatePurposeUnexpectedValue() {
        assertThrows(DomibusCertificateException.class, () -> securityProfileService.extractCertificatePurpose("abc"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"domibus_c3dom2_gw_rsa_decrypt", "domibus_c3dom2_gw_rsa_decrypt_key"})
    void extractSecurityProfile(String alias) {
        SecurityProfile rsaProfile = new SecurityProfile("RSA", "RSA", 1);
        SecurityProfile ecdsaProfile = new SecurityProfile("ECDSA", "ECDSA", 2);
        SecurityProfile actualSecurityProfile = securityProfileService.extractSecurityProfile(List.of(rsaProfile, ecdsaProfile), alias);
        assertEquals(rsaProfile, actualSecurityProfile);
    }
}
