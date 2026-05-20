package eu.domibus.core.security;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.UserDomainService;
import eu.domibus.api.security.*;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.certificate.CertificateServiceImpl;
import eu.domibus.core.user.plugin.AuthenticationDefaultService;
import mockit.Verifications;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;

import jakarta.ws.rs.HttpMethod;
import java.io.UnsupportedEncodingException;
import java.security.cert.X509Certificate;
import java.text.DateFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import static eu.domibus.core.certificate.CertificateTestUtils.loadCertificateFromJKSFile;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.x509;

/**
 * @author idragusa
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class AuthenticationDefaultServiceTest {

    private static final String DOMIBUS_URL = "https://localhost:8080/domibus/services/backend";
    private static final String RESOURCE_PATH = "src/test/resources/eu/domibus/ebms3/common/dao/DynamicDiscoveryPModeProviderTest/";
    private static final String TEST_KEYSTORE = "testkeystore.jks";
    private static final String ALIAS_CN_AVAILABLE = "cn_available";
    private static final String TEST_KEYSTORE_PASSWORD = "1234";

    @Mock
    private AuthenticationProvider securityCustomAuthenticationProvider;

    private MockHttpServletRequest request;

    @Mock
    private CertificateServiceImpl certificateService;

    @Mock
    private AuthUtils authUtils;

    @Mock
    UserDomainService userDomainService;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    DatabaseUtil databaseUtil;

    @InjectMocks
    AuthenticationService authenticationService = new AuthenticationDefaultService();

    @Test
    public void authenticateX509Test() {
        X509Certificate certificate = createCertificate(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_CN_AVAILABLE, TEST_KEYSTORE_PASSWORD);
        MockHttpServletRequest postProcessedRequest = createHttpRequest(certificate, "https");
        X509Certificate[] certs = new X509Certificate[1];
        certs[0] = certificate;
        Authentication authentication = new X509CertificateAuthentication(certs);
        authentication.setAuthenticated(true);
        when(authUtils.isUnsecureLoginAllowed()).thenReturn(false);
        when(securityCustomAuthenticationProvider.authenticate(any(Authentication.class))).thenReturn(authentication);

        authenticationService.authenticate(postProcessedRequest);
    }

    @Test
    void authenticateX509MissingTest() {
        MockHttpServletRequest request = new MockHttpServletRequest(HttpMethod.POST, DOMIBUS_URL);
        request.setScheme("https");

        Assertions.assertThrows(AuthenticationException. class, () -> authenticationService.authenticate(request));
        verify(securityCustomAuthenticationProvider, never()).authenticate(any(Authentication.class));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void authenticateX509InvalidTest() {
        X509Certificate certificate = createCertificate(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_CN_AVAILABLE, TEST_KEYSTORE_PASSWORD);
        when(securityCustomAuthenticationProvider.authenticate(any(Authentication.class))).thenThrow(new AuthenticationCredentialsNotFoundException(anyString()));

        MockHttpServletRequest postProcessedRequest = createHttpRequest(certificate, "https");
        Assertions.assertThrows(AuthenticationException. class, () -> authenticationService.authenticate(postProcessedRequest));
        verify(securityCustomAuthenticationProvider).authenticate(any(Authentication.class));
    }

    @Test
    public void authenticateDisabledTest() {
        X509Certificate certificate = createCertificate(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_CN_AVAILABLE, TEST_KEYSTORE_PASSWORD);
        MockHttpServletRequest postProcessedRequest = createHttpRequest(certificate, "https");
        when(authUtils.isUnsecureLoginAllowed()).thenReturn(true);

        authenticationService.authenticate(postProcessedRequest);
        verify(securityCustomAuthenticationProvider, never()).authenticate(any(Authentication.class));
    }

    @Test
    public void authenticateBasicValidTest() {
        MockHttpServletRequest request = createHttpBasicAuthRequest();
        Authentication authentication = new BasicAuthentication(AuthRole.ROLE_USER);
        authentication.setAuthenticated(true);
        when(securityCustomAuthenticationProvider.authenticate(any(Authentication.class))).thenReturn(authentication);
        when(userDomainService.getDomainForUser(anyString())).thenReturn("default");

        authenticationService.authenticate(request);
        verify(securityCustomAuthenticationProvider).authenticate(any(Authentication.class));
    }

    @Test
    void authenticateBasicInvalidTest() {
        MockHttpServletRequest request = createHttpBasicAuthRequest();
        Authentication authentication = new BasicAuthentication(AuthRole.ROLE_USER);
        authentication.setAuthenticated(false);
        when(securityCustomAuthenticationProvider.authenticate(any(Authentication.class))).thenReturn(authentication);
        when(userDomainService.getDomainForUser(anyString())).thenReturn("default");

        Assertions.assertThrows(AuthenticationException. class, () -> authenticationService.authenticate(request));
        verify(securityCustomAuthenticationProvider).authenticate(any(Authentication.class));
    }

    @Test
    public void authenticateBasic_wrongHeaderTest() {
        String headerValueToTest = "Basicx YWRtaW46MTIzNDU2";
        MockHttpServletRequest request = createHttpBasicAuthRequest(headerValueToTest);

        try {
            authenticationService.authenticate(request);
            Assertions.fail("Authorization header [" + headerValueToTest + "] should not pass authentication");
        } catch (AuthenticationException ex) {
            // the exception is expected,
            // but we need to verify the auth provider is not called at all
            new Verifications() {{
                securityCustomAuthenticationProvider.authenticate((Authentication) any);
                times = 0;
            }};
        }
    }

    @Test
    void authenticateBasic_wrongEncodingTest() {
        String headerValueToTest = "Basic aaa";
        MockHttpServletRequest request = createHttpBasicAuthRequest(headerValueToTest);

        Assertions.assertThrows(AuthenticationException. class,() -> authenticationService.authenticate(request));
    }

    @Test
    public void authenticateBLueCoatValidTest() throws UnsupportedEncodingException, ParseException {
        String certHeaderValue = createCertHeaderValue();
        MockHttpServletRequest request = createHttpBlueCoatRequest(certHeaderValue);
        Authentication authentication = new BlueCoatClientCertificateAuthentication(certHeaderValue);
        authentication.setAuthenticated(true);
        when(securityCustomAuthenticationProvider.authenticate(any(Authentication.class))).thenReturn(authentication);

        authenticationService.authenticate(request);
        verify(securityCustomAuthenticationProvider).authenticate(any(Authentication.class));
    }

    @Test
    void authenticateEnabledMissingTest() {
        MockHttpServletRequest request = new MockHttpServletRequest(HttpMethod.POST, DOMIBUS_URL);
        when(authUtils.isUnsecureLoginAllowed()).thenReturn(false);

        Assertions.assertThrows(AuthenticationException. class, () -> authenticationService.authenticate(request));
        verify(securityCustomAuthenticationProvider, never()).authenticate(any(Authentication.class));
    }


    private MockHttpServletRequest createHttpRequest(X509Certificate certificate) {
        return createHttpRequest(certificate, null);

    }

    private MockHttpServletRequest createHttpRequest(X509Certificate certificate, String scheme) {
        MockHttpServletRequest request = new MockHttpServletRequest(HttpMethod.POST, DOMIBUS_URL);
        if (scheme != null) {
            request.setScheme(scheme);
        }

        MockHttpServletRequest postProcessedRequest = x509(certificate).postProcessRequest(request);

        return postProcessedRequest;
    }

    private X509Certificate createCertificate(String keystore, String alias, String password) {
        X509Certificate certificate = loadCertificateFromJKSFile(keystore, alias, password);
        assertNotNull(certificate);
        return certificate;
    }

    private MockHttpServletRequest createHttpBasicAuthRequest() {
        return createHttpBasicAuthRequest("Basic YWRtaW46MTIzNDU2");
    }

    private MockHttpServletRequest createHttpBasicAuthRequest(String basicAuthCredentials) {
        MockHttpServletRequest request = new MockHttpServletRequest(HttpMethod.POST, DOMIBUS_URL);
        request.addHeader(AuthenticationDefaultService.BASIC_AUTH_HEADER_KEY, basicAuthCredentials);
        return request;
    }

    private String createCertHeaderValue() throws ParseException {
        String serial = "123ABCD";
        String issuer = "CN=PEPPOL SERVICE METADATA PUBLISHER TEST CA,OU=FOR TEST PURPOSES ONLY,O=NATIONAL IT AND TELECOM AGENCY,C=DK";
        String subject = "O=DG-DIGIT,CN=SMP_1000000007,C=BE";
        DateFormat df = new SimpleDateFormat("MMM d hh:mm:ss yyyy zzz", Locale.US);
        Date validFrom = df.parse("Jun 01 10:37:53 2015 CEST");
        Date validTo = df.parse("Jun 01 10:37:53 2035 CEST");

        String certHeaderValue = "serial=" + serial + "&subject=" + subject + "&validFrom=" + df.format(validFrom) + "&validTo=" + df.format(validTo) + "&issuer=" + issuer;
        return certHeaderValue;
    }

    private MockHttpServletRequest createHttpBlueCoatRequest(String certHeaderValue) throws ParseException {
        MockHttpServletRequest request = new MockHttpServletRequest(HttpMethod.POST, DOMIBUS_URL);
        request.addHeader(AuthenticationDefaultService.CLIENT_CERT_HEADER_KEY, certHeaderValue);

        return request;
    }
}
