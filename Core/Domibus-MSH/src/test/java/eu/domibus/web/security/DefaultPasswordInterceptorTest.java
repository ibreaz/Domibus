package eu.domibus.web.security;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.mockito.Mockito.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.net.HttpURLConnection;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PASSWORD_POLICY_CHECK_DEFAULT_PASSWORD;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(MockitoExtension.class)
public class DefaultPasswordInterceptorTest {

    @InjectMocks
    private DefaultPasswordInterceptor defaultPasswordInterceptor;
    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    private AuthUtils authUtils;
    @Mock
    private DomibusUserDetailsImpl domibusUserDetails;
    @Mock
    private HttpServletRequest request;
    @Mock
    private HttpServletResponse response;

    @Test
    public void preHandle_DefaultPassword() throws Exception {
        when(domibusPropertyProvider.getProperty(DOMIBUS_PASSWORD_POLICY_CHECK_DEFAULT_PASSWORD)).thenReturn("true");
        when(request.getRequestURI()).thenReturn("domibus/rest/public/authentication");
        when(authUtils.getUserDetails()).thenReturn(domibusUserDetails);
        when(domibusUserDetails.isDefaultPasswordUsed()).thenReturn(true);

        boolean proceed = defaultPasswordInterceptor.preHandle(request, response, null);

        assertFalse(proceed);
        verify(response).setStatus(HttpURLConnection.HTTP_FORBIDDEN);
    }

    @Test
    public void preHandle_ChangedPassword() throws Exception {
        when(domibusPropertyProvider.getProperty(DOMIBUS_PASSWORD_POLICY_CHECK_DEFAULT_PASSWORD)).thenReturn("true");
        when(request.getRequestURI()).thenReturn("domibus/rest/public/authentication");
        when(authUtils.getUserDetails()).thenReturn(domibusUserDetails);
        when(domibusUserDetails.isDefaultPasswordUsed()).thenReturn(false);

        boolean proceed = defaultPasswordInterceptor.preHandle(request, response, null);

        assertTrue(proceed);
        verify(response, never()).setStatus(anyInt());
    }

    @Test
    public void preHandle_NoUserDetails() throws Exception {
        when(domibusPropertyProvider.getProperty(DOMIBUS_PASSWORD_POLICY_CHECK_DEFAULT_PASSWORD)).thenReturn("true");
        when(request.getRequestURI()).thenReturn("domibus/rest/public/authentication");
        when(authUtils.getUserDetails()).thenReturn(null);

        boolean proceed = defaultPasswordInterceptor.preHandle(request, response, null);

        assertTrue(proceed);
        verify(response, never()).setStatus(anyInt());
    }

    @Test
    public void preHandle_CheckIsDisabled() throws Exception {
        when(domibusPropertyProvider.getProperty(DOMIBUS_PASSWORD_POLICY_CHECK_DEFAULT_PASSWORD)).thenReturn("false");

        boolean proceed = defaultPasswordInterceptor.preHandle(request, response, null);

        assertTrue(proceed);
        verify(response, never()).setStatus(anyInt());
    }
}
