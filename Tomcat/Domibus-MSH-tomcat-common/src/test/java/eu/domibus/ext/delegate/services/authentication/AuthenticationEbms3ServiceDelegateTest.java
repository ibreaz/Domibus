package eu.domibus.ext.delegate.services.authentication;

import eu.domibus.api.security.AuthUtils;
import eu.domibus.ext.exceptions.AuthenticationExtException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import jakarta.servlet.http.HttpServletRequest;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author migueti, Cosmin Baciu
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class AuthenticationEbms3ServiceDelegateTest {

    @InjectMocks
    AuthenticationServiceDelegate messageAcknowledgeServiceDelegate;

    @Mock
    eu.domibus.api.security.AuthenticationService authenticationService;

    @Mock
    protected AuthUtils authUtils;

    @Test
    public void testAuthenticate(@Mock final HttpServletRequest httpRequest) throws Exception {
        messageAcknowledgeServiceDelegate.authenticate(httpRequest);
        verify(authenticationService).authenticate(httpRequest);
    }


    @Test
    @Disabled("EDELIVERY-16641")
    void testAuthenticateWhenAuthenticationExceptionIsRaised(@Mock final HttpServletRequest httpRequest) throws Exception {

//        when(authenticationService.authenticate(httpRequest)).thenThrow(new eu.domibus.api.security.AuthenticationException("not authenticated"));

        Assertions.assertThrows(AuthenticationExtException. class, () -> messageAcknowledgeServiceDelegate.authenticate(httpRequest));
        verify(authenticationService).authenticate(httpRequest);
    }

}
