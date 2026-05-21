package eu.domibus.core.security;

import eu.domibus.api.security.*;
import eu.domibus.api.user.plugin.AuthenticationEntity;
import eu.domibus.core.alerts.service.PluginUserAlertsServiceImpl;
import eu.domibus.core.certificate.CertificateServiceImpl;
import eu.domibus.core.user.plugin.AuthenticationDAO;
import eu.domibus.core.user.plugin.security.PluginUserSecurityPolicyManager;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.io.UnsupportedEncodingException;
import java.security.cert.X509Certificate;
import java.text.DateFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import static eu.domibus.core.certificate.CertificateTestUtils.loadCertificateFromJKSFile;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.when;

/**
 * @author idragusa
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class CustomAuthenticationProviderTest {

    @Mock
    private CertificateServiceImpl certificateService;

    private static final String RESOURCE_PATH = "src/test/resources/eu/domibus/ebms3/common/dao/DynamicDiscoveryPModeProviderTest/";
    private static final String TEST_KEYSTORE = "testkeystore.jks";
    private static final String ALIAS_CN_AVAILABLE = "cn_available";
    private static final String TEST_KEYSTORE_PASSWORD = "1234";

    @Mock
    private AuthenticationDAO securityAuthenticationDAO;

    @Mock
    private BlueCoatCertificateService securityBlueCoatCertificateServiceImpl;

    @Mock
    private X509CertificateService securityX509CertificateServiceImpl;

    @Mock
    PluginUserAlertsServiceImpl userAlertsService;

    @Mock
    BCryptPasswordEncoder bcryptEncoder;

    @Mock
    PluginUserSecurityPolicyManager passwordValidator;

    @Mock
    protected AuthUtils authUtils;

    @InjectMocks
    CustomAuthenticationProvider securityCustomAuthenticationProvider;

    @Test
    @Disabled("EDELIVERY-16641")
    public void authenticateX509Test() {
        Authentication authentication = createX509Auth();
        when(securityAuthenticationDAO.getRolesForCertificateId(anyString())).thenReturn(createAuthRoles());

        securityCustomAuthenticationProvider.authenticate(authentication);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void authenticateBlueCoatTest() throws UnsupportedEncodingException, ParseException {
        Authentication authentication = createBlueCoatAuth();
        when(securityAuthenticationDAO.getRolesForCertificateId(anyString())).thenReturn(createAuthRoles());

        securityCustomAuthenticationProvider.authenticate(authentication);
    }

    @Test
    public void authenticateBasicTest() throws UnsupportedEncodingException, ParseException {
        Authentication authentication = new BasicAuthentication("admin", "123456");
        AuthenticationEntity basicAuthenticationEntity = new AuthenticationEntity();
        basicAuthenticationEntity.setAuthRoles("ROLE_ADMIN");
        basicAuthenticationEntity.setUserName("admin");
        basicAuthenticationEntity.setPassword("123456");
        when(securityAuthenticationDAO.findByUser(anyString())).thenReturn(basicAuthenticationEntity);
        when(securityAuthenticationDAO.getRolesForUser(anyString())).thenReturn(createAuthRoles());

        securityCustomAuthenticationProvider.authenticate(authentication);
    }

    private List<AuthRole> createAuthRoles() {
        List<AuthRole> authRoles = new ArrayList<>();
        authRoles.add(AuthRole.ROLE_ADMIN);
        authRoles.add(AuthRole.ROLE_USER);
        return authRoles;
    }

    private Authentication createX509Auth() {
        X509Certificate certificate = loadCertificateFromJKSFile(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_CN_AVAILABLE, TEST_KEYSTORE_PASSWORD);
        assertNotNull(certificate);
        X509Certificate[] certificates = new X509Certificate[1];
        certificates[0] = certificate;

        return new X509CertificateAuthentication(certificates);
    }

    private Authentication createBlueCoatAuth() throws ParseException {
        String serial = "123ABCD";
        String issuer = "CN=PEPPOL SERVICE METADATA PUBLISHER TEST CA,OU=FOR TEST PURPOSES ONLY,O=NATIONAL IT AND TELECOM AGENCY,C=DK";
        String subject = "O=DG-DIGIT,CN=SMP_1000000007,C=BE";
        DateFormat df = new SimpleDateFormat("MMM d hh:mm:ss yyyy zzz", Locale.US);
        Date validFrom = df.parse("Jun 01 10:37:53 2015 CEST");
        Date validTo = df.parse("Jun 01 10:37:53 2035 CEST");
        String certHeaderValue = "serial=" + serial + "&subject=" + subject + "&validFrom=" + df.format(validFrom) + "&validTo=" + df.format(validTo) + "&issuer=" + issuer;

        return new BlueCoatClientCertificateAuthentication(certHeaderValue);
    }

}
