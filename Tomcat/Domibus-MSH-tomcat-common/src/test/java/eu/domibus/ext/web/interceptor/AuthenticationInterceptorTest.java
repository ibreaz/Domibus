package eu.domibus.ext.web.interceptor;

import eu.domibus.ext.exceptions.AuthenticationExtException;
import eu.domibus.ext.exceptions.DomibusErrorCode;
import eu.domibus.ext.services.AuthenticationExtService;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author migueti, Cosmin Baciu
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class AuthenticationInterceptorTest {

    @InjectMocks
    AuthenticationInterceptor authenticationInterceptor;

    @Mock
    AuthenticationExtService authenticationExtService;

    @Test
    public void testPreHandle(@Mock final HttpServletRequest httpRequest,
            @Mock final HttpServletResponse httpServletResponse) throws Exception {

        assertTrue(authenticationInterceptor.preHandle(httpRequest, httpServletResponse, new Object()));
        verify(authenticationExtService).enforceAuthentication(httpRequest);
    }


    @Test
    @Disabled("EDELIVERY-16641")
    public void testPreHandleWhenExceptionIsRaised(@Mock final HttpServletRequest httpRequest,
            @Mock final HttpServletResponse httpServletResponse) throws Exception {

//        when(authenticationExtService.enforceAuthentication(httpRequest)).thenThrow(new AuthenticationExtException(DomibusErrorCode.DOM_002, "authentication error"));

        assertFalse(authenticationInterceptor.preHandle(httpRequest, httpServletResponse, new Object()));
    }

}
