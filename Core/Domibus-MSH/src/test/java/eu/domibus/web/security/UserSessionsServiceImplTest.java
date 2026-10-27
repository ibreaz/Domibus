package eu.domibus.web.security;

import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.user.User;
import eu.domibus.api.user.UserState;
import eu.domibus.core.security.UserSessionsServiceImpl;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Spy;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;

import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.Set;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class UserSessionsServiceImplTest {
    @Spy
    @InjectMocks
    UserSessionsServiceImpl userSessionsService;

    @Mock
    SessionRegistry sessionRegistry;

    @Mock
    SignalService signalService;

    @Test
    public void invalidateUserSessions(@Mock User user) {
        Set<GrantedAuthority> authorities = new HashSet<>();
        String userName = "userName";
        final DomibusUserDetailsImpl domibusUserDetails = new DomibusUserDetailsImpl(userName, "password", authorities);

        SessionInformation sinfo = new SessionInformation(domibusUserDetails, "id", new Date());

        when(user.getUserName()).thenReturn(userName);

        when(sessionRegistry.getAllPrincipals()).thenReturn(Arrays.asList(domibusUserDetails));

        when(sessionRegistry.getAllSessions(domibusUserDetails, false)).thenReturn(Arrays.asList(sinfo));

        userSessionsService.invalidateSessions(user);
        sinfo.expireNow();
    }

    @Test
    public void invalidateDomainSessions(@Mock User user, @Mock DomibusUserDetailsImpl domibusUserDetails) {
        Set<GrantedAuthority> authorities = new HashSet<>();
        String userName = "userName";

        String domainCode = "default";
        Domain domain = new Domain(domainCode, "Default");

        SessionInformation sinfo = new SessionInformation(domibusUserDetails, "id", new Date());

        when(domibusUserDetails.getDomain()).thenReturn(domainCode);

        when(domibusUserDetails.getUsername()).thenReturn(userName);

        when(sessionRegistry.getAllPrincipals()).thenReturn(Arrays.asList(domibusUserDetails));

        when(sessionRegistry.getAllSessions(domibusUserDetails, false)).thenReturn(Arrays.asList(sinfo));

        userSessionsService.invalidateSessions(domain);

        // the domain path no longer routes through invalidateSessions(userName); assert the outcome
        Assertions.assertTrue(sinfo.isExpired());
    }

}
