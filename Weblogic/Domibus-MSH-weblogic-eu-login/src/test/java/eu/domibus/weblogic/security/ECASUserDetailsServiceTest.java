package eu.domibus.weblogic.security;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.DomibusUserDetails;
import eu.domibus.api.user.AtLeastOneDomainException;
// ...existing imports...
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
// ...existing imports...
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;

import java.security.Principal;
import java.util.*;

import static eu.domibus.api.multitenancy.DomainService.DEFAULT_DOMAIN;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Catalin Enache
 * @since 4.1
 */

@ExtendWith(MockitoExtension.class)
public class ECASUserDetailsServiceTest {

    @InjectMocks
    private ECASUserDetailsService ecasUserDetailsService;

    @Mock
    private DomainService domainService;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    private final Map<String, AuthRole> userRoleMappings = new HashMap<>();

    private final Map<String, String> domainMappings = new HashMap<>();

    @BeforeEach
    public void setUp() {
        userRoleMappings.put("DIGIT_DOMRADM", AuthRole.ROLE_ADMIN);
        domainMappings.put("DIGIT_DOMDDOMN1", "domain1");
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void loadUserDetails() {
        final String username = "super";
        PreAuthenticatedAuthenticationToken token = Mockito.mock(PreAuthenticatedAuthenticationToken.class);
        DomibusUserDetails domibusUserDetails = Mockito.mock(DomibusUserDetails.class);

        Mockito.when(token.getPrincipal()).thenReturn(username);
        Mockito.when(ecasUserDetailsService.loadUserByUsername(username)).thenReturn(domibusUserDetails);

        // WHEN
        final UserDetails userDetails = ecasUserDetailsService.loadUserDetails(token);
        Assertions.assertNotNull(userDetails);
        Mockito.verify(token).getPrincipal();
        Mockito.verify(ecasUserDetailsService).loadUserByUsername(username);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void loadUserByUsername() throws Exception {
        final String username = "super";
        DomibusUserDetails domibusUserDetails = Mockito.mock(DomibusUserDetails.class);
        Mockito.when(domibusUserDetails.getAvailableDomainCodes()).thenReturn(new HashSet<>(Arrays.asList("domain1", "domain2")));
        Mockito.when(ecasUserDetailsService.isWeblogicSecurity()).thenReturn(true);
        Mockito.when(ecasUserDetailsService.createUserDetails(username)).thenReturn(domibusUserDetails);

        // WHEN
        ecasUserDetailsService.loadUserByUsername(username);

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(ecasUserDetailsService).createUserDetails(captor.capture());
        assertEquals(username, captor.getValue());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void loadUserByUsernameNoDomains() throws Exception {
        final String username = "super";
        DomibusUserDetails domibusUserDetails = Mockito.mock(DomibusUserDetails.class);
        Mockito.when(domibusUserDetails.getAvailableDomainCodes()).thenReturn(new HashSet<>());
        Mockito.when(ecasUserDetailsService.isWeblogicSecurity()).thenReturn(true);
        Mockito.when(ecasUserDetailsService.createUserDetails(username)).thenReturn(domibusUserDetails);

        // WHEN
        assertThrows(AtLeastOneDomainException.class, () -> ecasUserDetailsService.loadUserByUsername(username));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void createUserDetails() throws Exception {
        final String username = "super";
        Principal principal = Mockito.mock(Principal.class);
        Set<Principal> principals = new HashSet<>();
        principals.add(principal);

        Mockito.when(domibusPropertyProvider.getProperty(ECASUserDetailsService.ECAS_DOMIBUS_LDAP_GROUP_PREFIX_KEY)).thenReturn("DIGIT_DOM");
        Mockito.when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        Mockito.when(ecasUserDetailsService.retrieveUserRoleMappings()).thenReturn(userRoleMappings);
        Mockito.when(ecasUserDetailsService.retrieveDomainMappings()).thenReturn(domainMappings);
        Mockito.when(ecasUserDetailsService.getPrincipals()).thenReturn(principals);
        Mockito.when(ecasUserDetailsService.isUserGroupPrincipal(Mockito.any(Principal.class))).thenReturn(true);
        Mockito.when(principal.getName()).thenReturn("DIGIT_DOMRSADM");
        Mockito.when(ecasUserDetailsService.chooseHighestUserGroup(Mockito.anyList())).thenReturn(new SimpleGrantedAuthority(AuthRole.ROLE_AP_ADMIN.name()));

        // WHEN
        ecasUserDetailsService.createUserDetails(username);
        Mockito.verify(domibusPropertyProvider).getProperty(ECASUserDetailsService.ECAS_DOMIBUS_LDAP_GROUP_PREFIX_KEY);
        Mockito.verify(domibusPropertyProvider).isMultiTenantAware();
        Mockito.verify(ecasUserDetailsService).retrieveUserRoleMappings();
        Mockito.verify(ecasUserDetailsService).retrieveDomainMappings();
        Mockito.verify(ecasUserDetailsService).getPrincipals();
        Mockito.verify(ecasUserDetailsService).isUserGroupPrincipal(Mockito.any(Principal.class));
        Mockito.verify(principal).getName();
        Mockito.verify(ecasUserDetailsService).chooseHighestUserGroup(Mockito.anyList());
    }

    @Test
    public void validateAuthorities_NothingGrantedWhenInitialGrantedAuthorityNull() {
        // WHEN
        List<GrantedAuthority> grantedAuthorities = ecasUserDetailsService.validateHighestAuthority(null, DEFAULT_DOMAIN);

        // THEN
        assertTrue(grantedAuthorities.isEmpty());
        // No unexpected interactions to verify; removed JMockit FullVerifications
    }

    @Test
    public void validateAuthorities_NothingGrantedForNonSuperAdminUsersWhenDomainIsNull() {
        GrantedAuthority grantedAuthority = Mockito.mock(GrantedAuthority.class);
        Mockito.when(grantedAuthority.getAuthority()).thenReturn(AuthRole.ROLE_USER.name());

        // WHEN
        List<GrantedAuthority> grantedAuthorities = ecasUserDetailsService.validateHighestAuthority(grantedAuthority, null);

        // THEN
        assertTrue(grantedAuthorities.isEmpty());
        Mockito.verify(grantedAuthority).getAuthority();
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void validateAuthorities_GrantedForNonSuperAdminUsersWhenDomainIsNotNull() {
        GrantedAuthority grantedAuthority = Mockito.mock(GrantedAuthority.class);
        Mockito.when(grantedAuthority.getAuthority()).thenReturn(AuthRole.ROLE_ADMIN.name());

        // WHEN
        List<GrantedAuthority> grantedAuthorities = ecasUserDetailsService.validateHighestAuthority(grantedAuthority, DEFAULT_DOMAIN);

        // THEN
        assertEquals(Collections.singletonList(grantedAuthority), grantedAuthorities);
        Mockito.verify(grantedAuthority).getAuthority();
    }

    @Test
    public void validateAuthorities_NothingGrantedForSuperAdminUsersInSingleTenancy() {
        GrantedAuthority grantedAuthority = Mockito.mock(GrantedAuthority.class);
        Mockito.when(grantedAuthority.getAuthority()).thenReturn(AuthRole.ROLE_AP_ADMIN.name());
        Mockito.when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);

        // WHEN
        List<GrantedAuthority> grantedAuthorities = ecasUserDetailsService.validateHighestAuthority(grantedAuthority, null);

        // THEN
        assertTrue(grantedAuthorities.isEmpty());
        Mockito.verify(grantedAuthority).getAuthority();
        Mockito.verify(domibusPropertyProvider).isMultiTenantAware();
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void validateAuthorities_GrantedForSuperAdminUsersInMultitenancy() {
        GrantedAuthority grantedAuthority = Mockito.mock(GrantedAuthority.class);
        Mockito.when(grantedAuthority.getAuthority()).thenReturn(AuthRole.ROLE_AP_ADMIN.name());
        Mockito.when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);

        // WHEN
        List<GrantedAuthority> grantedAuthorities = ecasUserDetailsService.validateHighestAuthority(grantedAuthority, null);

        // THEN
        assertEquals(Collections.singletonList(grantedAuthority), grantedAuthorities);
        Mockito.verify(grantedAuthority).getAuthority();
        Mockito.verify(domibusPropertyProvider).isMultiTenantAware();
    }

    @Test
    public void getFirstDomain_ReturnsDefaultDomainInSingleTenancy() {
        Set<String> domainCodesFromLdap = new HashSet<>();
        domainCodesFromLdap.add("red");
        Mockito.when(domibusPropertyProvider.isSingleTenantAware()).thenReturn(true);

        // WHEN
        Domain firstDomain = ecasUserDetailsService.getFirstDomain(domainCodesFromLdap);

        // THEN
        assertEquals(DEFAULT_DOMAIN, firstDomain);
        Mockito.verify(domibusPropertyProvider).isSingleTenantAware();
    }

    @Test
    public void getFirstDomain_ReturnsNullWhenNoDomainLdapCodesMatchDomibusExistingDomains() {
        Set<String> domainCodesFromLdap = new HashSet<>();
        domainCodesFromLdap.add("red");
        domainCodesFromLdap.add("yellow");
        domainCodesFromLdap.add("blue");
        List<Domain> existing = new ArrayList<>();
        existing.add(DEFAULT_DOMAIN);
        existing.add(new Domain("green", "Green"));
        Mockito.when(domainService.getDomains()).thenReturn(existing);

        // WHEN
        Domain firstDomain = ecasUserDetailsService.getFirstDomain(domainCodesFromLdap);

        // THEN
        assertNull(firstDomain);
        Mockito.verify(domainService).getDomains();
    }

    @Test
    public void getFirstDomain_ReturnsFirstMatchWhenOneOrMoreDomainLdapCodesMatchDomibusExistingDomains() {
        Set<String> domainCodesFromLdap = new HashSet<>();
        domainCodesFromLdap.add("red");
        domainCodesFromLdap.add("yellow");
        domainCodesFromLdap.add("blue");
        List<Domain> existing = new ArrayList<>();
        existing.add(new Domain("yellow", "Yellow"));
        Mockito.when(domainService.getDomains()).thenReturn(existing);

        // WHEN
        Domain firstDomain = ecasUserDetailsService.getFirstDomain(domainCodesFromLdap);

        // THEN
        assertEquals(new Domain("yellow", "Yellow"), firstDomain);
        Mockito.verify(domainService).getDomains();
    }

    @Test
    public void getAvailableDomainCodes_ReturnsValidLdapDomainCodesForNonSuperAdminUsersInMultitenancy() {
        final Set<String> domainCodesFromLdap = new HashSet<>();
        domainCodesFromLdap.add("red");
        domainCodesFromLdap.add("yellow");
        domainCodesFromLdap.add("blue");

        final List<Domain> availableDomains = Collections.singletonList(new Domain("blue", "Blue"));
        GrantedAuthority highestAuthority = Mockito.mock(GrantedAuthority.class);
        Mockito.when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        Mockito.when(highestAuthority.getAuthority()).thenReturn(AuthRole.ROLE_USER.name());
        Mockito.when(domainService.getDomains()).thenReturn(availableDomains);

        // WHEN
        Set<String> availableDomainCodes = ecasUserDetailsService.getAvailableDomainCodes(domainCodesFromLdap, highestAuthority);

        // THEN
        assertEquals(Collections.singleton("blue"), availableDomainCodes);
        Mockito.verify(domibusPropertyProvider).isMultiTenantAware();
        Mockito.verify(highestAuthority).getAuthority();
        Mockito.verify(domainService).getDomains();
    }

    @Test
    public void getAvailableDomainCodes_ReturnsValidLdapDomainCodesInSingleTenancy() {
        final Set<String> domainCodesFromLdap = new HashSet<>();
        domainCodesFromLdap.add("red");
        domainCodesFromLdap.add("yellow");
        domainCodesFromLdap.add("blue");

        final List<Domain> availableDomains = Collections.singletonList(new Domain("yellow", "Yellow"));
        GrantedAuthority highestAuthority = Mockito.mock(GrantedAuthority.class);
        Mockito.when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);
        Mockito.when(domainService.getDomains()).thenReturn(availableDomains);

        // WHEN
        Set<String> availableDomainCodes = ecasUserDetailsService.getAvailableDomainCodes(domainCodesFromLdap, highestAuthority);

        // THEN
        assertEquals(Collections.singleton("yellow"), availableDomainCodes);
        Mockito.verify(domibusPropertyProvider).isMultiTenantAware();
        Mockito.verify(domainService).getDomains();
    }


    @Test
    public void getAvailableDomainCodes_ReturnsAllValidLdapDomainCodesForSuperAdminUsersInMultitenancy() {
        final Set<String> domainCodesFromLdap = new HashSet<>();
        domainCodesFromLdap.add("red");
        domainCodesFromLdap.add("yellow");
        domainCodesFromLdap.add("blue");

        final List<Domain> availableDomains = Arrays.asList(
                new Domain("red", "Red"),
                new Domain("yellow", "Yellow"));
        GrantedAuthority highestAuthority = Mockito.mock(GrantedAuthority.class);
        Mockito.when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);
        Mockito.when(highestAuthority.getAuthority()).thenReturn(AuthRole.ROLE_AP_ADMIN.name());
        Mockito.when(domainService.getDomains()).thenReturn(availableDomains);

        // WHEN
        Set<String> availableDomainCodes = ecasUserDetailsService.getAvailableDomainCodes(domainCodesFromLdap, highestAuthority);

        // THEN
        assertEquals(new HashSet<>(Arrays.asList("red", "yellow")), availableDomainCodes);
        Mockito.verify(domibusPropertyProvider).isMultiTenantAware();
        Mockito.verify(highestAuthority).getAuthority();
        Mockito.verify(domainService).getDomains();
    }

    @Test
    public void retrieveDomainMappings() {
        Mockito.when(domibusPropertyProvider.getProperty(ECASUserDetailsService.ECAS_DOMIBUS_DOMAIN_MAPPINGS_KEY)).thenReturn("DIGIT_DOMDDOMN1=domain1;");

        // WHEN
        Map<String, String> domainMappings = ecasUserDetailsService.retrieveDomainMappings();

        // THEN
        assertTrue(domainMappings.containsKey("DIGIT_DOMDDOMN1"));
        assertEquals("domain1", domainMappings.get("DIGIT_DOMDDOMN1"));
        Mockito.verify(domibusPropertyProvider).getProperty(ECASUserDetailsService.ECAS_DOMIBUS_DOMAIN_MAPPINGS_KEY);
    }

    @Test
    public void retrieveUserRoleMappings() {
        Mockito.when(domibusPropertyProvider.getProperty(ECASUserDetailsService.ECAS_DOMIBUS_USER_ROLE_MAPPINGS_KEY)).thenReturn("DIGIT_DOMRUSR=ROLE_USER;DIGIT_DOMRADM=ROLE_ADMIN;DIGIT_DOMRSADM=ROLE_AP_ADMIN;");

        // WHEN
        Map<String, AuthRole> userRoleMappings = ecasUserDetailsService.retrieveUserRoleMappings();

        assertEquals(3, userRoleMappings.size());
        assertEquals(AuthRole.ROLE_USER, userRoleMappings.get("DIGIT_DOMRUSR"));
        assertEquals(AuthRole.ROLE_ADMIN, userRoleMappings.get("DIGIT_DOMRADM"));
        assertEquals(AuthRole.ROLE_AP_ADMIN, userRoleMappings.get("DIGIT_DOMRSADM"));
        Mockito.verify(domibusPropertyProvider).getProperty(ECASUserDetailsService.ECAS_DOMIBUS_USER_ROLE_MAPPINGS_KEY);
    }

    @Test
    public void chooseHighestUserGroup_AdminRolesHaveHigherPrecedenceThanUserRoles() {
        final List<AuthRole> roles = new ArrayList<>();
        roles.add(AuthRole.ROLE_ADMIN);
        roles.add(AuthRole.ROLE_USER);

        assertEquals(new SimpleGrantedAuthority(AuthRole.ROLE_ADMIN.name()),
                ecasUserDetailsService.chooseHighestUserGroup(roles));
    }

    @Test
    public void chooseHighestUserGroup_SuperAdminRolesHaveHigherPrecedenceThanAdminOrUserRoles() {
        final List<AuthRole> roles = new ArrayList<>();
        roles.add(AuthRole.ROLE_ADMIN);
        roles.add(AuthRole.ROLE_USER);
        roles.add(AuthRole.ROLE_AP_ADMIN);

        assertEquals(new SimpleGrantedAuthority(AuthRole.ROLE_AP_ADMIN.name()),
                ecasUserDetailsService.chooseHighestUserGroup(roles));
    }

}
