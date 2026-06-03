package eu.domibus.ext.delegate.services.authentication;

import eu.domibus.api.security.AuthUtils;
import eu.domibus.common.AuthRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

class AuthenticationServiceDelegateTest {

    @InjectMocks
    private AuthenticationServiceDelegate authenticationServiceDelegate;

    @Mock
    private eu.domibus.api.security.AuthenticationService authenticationService;

    @Mock
    private AuthUtils authUtils;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void runWithSecurityContext_forceFlagDelegatesToAuthUtils() {
        Runnable runnable = () -> {
        };

        authenticationServiceDelegate.runWithSecurityContext(runnable, "rest_plugin_user", "rest_plugin_password", AuthRole.ROLE_ADMIN, true);

        verify(authUtils).runWithSecurityContext(any(),
                eq("rest_plugin_user"),
                eq("rest_plugin_password"),
                eq(eu.domibus.api.security.AuthRole.ROLE_ADMIN),
                eq(true));
    }
}