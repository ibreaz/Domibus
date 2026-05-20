package eu.domibus.core.user.plugin;

import eu.domibus.api.security.AuthRole;
import eu.domibus.api.user.plugin.AuthenticationEntity;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Soumya Chandran
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class AuthenticationDAOTest {
    @InjectMocks
    AuthenticationDAO authenticationDAO;

    @Mock
    AuthenticationEntity authenticationEntity;

    @Mock
    EntityManager entityManager;

    @Test
    @Disabled("EDELIVERY-16641")
    public void findByUser(@Mock TypedQuery<AuthenticationEntity> query) {
        final String username = "admin";
        when(entityManager.createNamedQuery("AuthenticationEntity.findByUsername", AuthenticationEntity.class)).thenReturn(query);

        authenticationDAO.findByUser(username);
        Object userNameActual;
        verify(query).setParameter(AuthenticationEntity.USER_NAME, userNameActual = any());
        Assertions.assertEquals(username, userNameActual);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void listByUser(@Mock TypedQuery<AuthenticationEntity> query) {
        final String username = "admin";
        when(entityManager.createNamedQuery("AuthenticationEntity.findByUsername", AuthenticationEntity.class)).thenReturn(query);

        authenticationDAO.listByUser(username);
        Object userNameActual;
        verify(query).setParameter(AuthenticationEntity.USER_NAME, userNameActual = any());
        Assertions.assertEquals(username, userNameActual);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getRolesForUser(@Mock TypedQuery<String> query, @Mock AuthRole authRole) {
        final String username = "admin";
        final List<AuthRole> authRoles = new ArrayList<>();
        when(entityManager.createNamedQuery("AuthenticationEntity.getRolesForUsername", String.class)).thenReturn(query);
        when(authenticationDAO.getAuthRoles(query)).thenReturn(authRoles);

        authenticationDAO.getRolesForUser(username);
        verify(query).setParameter(AuthenticationEntity.USER_NAME, username);

        verify(authenticationDAO).getAuthRoles(query);
    }

    @Test
    public void findByCertificateId(@Mock TypedQuery<AuthenticationEntity> query) {
        final String certificateId = "cert";
        when(entityManager.createNamedQuery("AuthenticationEntity.findByCertificateId", AuthenticationEntity.class)).thenReturn(query);

        authenticationDAO.findByCertificateId(certificateId);
        verify(query).setParameter(AuthenticationEntity.CERTIFICATE_ID, certificateId);

        verify(query).getSingleResult();
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void listByCertificateId(@Mock TypedQuery<AuthenticationEntity> query) {
        final String certificateId = "cert";
        when(entityManager.createNamedQuery("AuthenticationEntity.findByCertificateId", AuthenticationEntity.class)).thenReturn(query);

        authenticationDAO.listByCertificateId(certificateId);
        verify(query).setParameter(AuthenticationEntity.CERTIFICATE_ID, certificateId);

        verify(query).getResultList();
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getRolesForCertificateId(@Mock TypedQuery<String> query, @Mock AuthRole authRole) {
        final String certificateId = "cert";
        final List<AuthRole> authRoles = new ArrayList<>();
        when(entityManager.createNamedQuery("AuthenticationEntity.getRolesForCertificateId", String.class)).thenReturn(query);
        when(authenticationDAO.getAuthRoles(query)).thenReturn(authRoles);

        authenticationDAO.getRolesForCertificateId(certificateId);
        verify(query).setParameter(AuthenticationEntity.CERTIFICATE_ID, certificateId);

        verify(authenticationDAO).getAuthRoles(query);
    }

    @Test
    public void getAuthRoles(@Mock TypedQuery<String> query) {
        final String rolesStr = "ROLE_ADMIN;ROLE_USER";
        when(query.getSingleResult()).thenReturn(rolesStr);

        List<AuthRole> authRoles = authenticationDAO.getAuthRoles(query);

        Assertions.assertEquals(authRoles.size(), 2);
    }

    @Test
    public void getPredicates(@Mock CriteriaBuilder cb, @Mock Root<AuthenticationEntity> ele, @Mock Predicate predicate) {
        Map<String, Object> filters = new HashMap<>();
        filters.put("authType", "CERTIFICATE");

        List<Predicate> predicates = authenticationDAO.getPredicates(filters, cb, ele);

        Assertions.assertEquals(predicates.size(), 1);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void findWithPasswordChangedBetween(@Mock LocalDate from, @Mock LocalDate to, @Mock TypedQuery<String> query) {
        final boolean withDefaultPassword = true;
//        when(entityManager.createNamedQuery("AuthenticationEntity.findWithPasswordChangedBetween", AuthenticationEntity.class)).thenReturn(query);

        authenticationDAO.findWithPasswordChangedBetween(from, to, withDefaultPassword);
        verify(query).setParameter("START_DATE", from.atStartOfDay());
        verify(query).setParameter("END_DATE", to.atStartOfDay());
//        when(query.setParameter("DEFAULT_PASSWORD", withDefaultPassword)).thenReturn(Collectors.toList());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void update() {
        final boolean flush = true;

        authenticationDAO.update(authenticationEntity, flush);
        verify(authenticationDAO).update(authenticationEntity);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getSuspendedUsers(@Mock TypedQuery<AuthenticationEntity> query) {
        final Date currentTimeMinusSuspensionInterval = new Date(2323223232L);
        when(entityManager.createNamedQuery("AuthenticationEntity.findSuspendedUsers", AuthenticationEntity.class)).thenReturn(query);

        authenticationDAO.getSuspendedUsers(currentTimeMinusSuspensionInterval);

//        when(query.setParameter("SUSPENSION_INTERVAL", currentTimeMinusSuspensionInterval)).thenReturn(Collectors.toList());
        verify(query).setParameter("SUSPENSION_INTERVAL", currentTimeMinusSuspensionInterval);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void updateUsers() {
        List<AuthenticationEntity> users = new ArrayList<>();
        users.add(authenticationEntity);
        authenticationDAO.update(users);
        verify(authenticationDAO).update(authenticationEntity);
    }

}
