package eu.domibus.core.user.ui;

import eu.domibus.api.security.AuthRole;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Soumya Chandran
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class UserDaoImplTest {
    @InjectMocks
    UserDaoImpl userDao;

    @Mock
    EntityManager entityManager;

    @Mock
    TypedQuery<User> namedQuery;

    @Mock
    User user;

    @Test
    public void listUsers() {

        when(entityManager.createNamedQuery("User.findAll", User.class)).thenReturn(namedQuery);

        userDao.listUsers();
        verify(namedQuery).getResultList();
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getSuspendedUsers() {
        final Date currentTimeMinusSuspensionInterval = new Date(2323223232L);
        when(entityManager.createNamedQuery("User.findSuspendedUsers", User.class)).thenReturn(namedQuery);

        userDao.getSuspendedUsers(currentTimeMinusSuspensionInterval);

//        when(namedQuery.setParameter("SUSPENSION_INTERVAL", currentTimeMinusSuspensionInterval)).thenReturn(Collectors.toList());
        verify(namedQuery).setParameter("SUSPENSION_INTERVAL", currentTimeMinusSuspensionInterval);
    }

    @Test
    public void loadUserByUsername() {
        final String userName = "admin";
        when(entityManager.createNamedQuery("User.findByUserName", User.class)).thenReturn(namedQuery);

        userDao.loadUserByUsername(userName);
        verify(namedQuery).setParameter(User.USER_NAME, userName);

        verify(namedQuery).getSingleResult();
    }

    @Test
    public void loadActiveUserByUsername() {
        final String userName = "admin";
        when(entityManager.createNamedQuery("User.findActiveByUserName", User.class)).thenReturn(namedQuery);

        userDao.loadActiveUserByUsername(userName);
        verify(namedQuery).setParameter(User.USER_NAME, userName);

        verify(namedQuery).getSingleResult();
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void update() {
        List<User> users = new ArrayList<>();
        users.add(user);

        userDao.update(users);
        verify(userDao).update(user);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void delete() {
        List<User> users = new ArrayList<>();
        users.add(user);

        userDao.delete(users);
        verify(userDao).update(user);
    }


    @Test
    @Disabled("EDELIVERY-16641")
    public void findByUserName() {
        final String userName = "admin";

        userDao.findByUserName(userName);
        verify(userDao).loadUserByUsername(userName);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void findWithPasswordChangedBetween(@Mock LocalDate start, @Mock LocalDate end, @Mock TypedQuery<String> query) {
        final boolean withDefaultPassword = true;
//        when(entityManager.createNamedQuery("User.findWithPasswordChangedBetween", User.class)).thenReturn(query);

        userDao.findWithPasswordChangedBetween(start, end, withDefaultPassword);
        verify(query).setParameter("START_DATE", start.atStartOfDay());

        verify(query).setParameter("END_DATE", end.atStartOfDay());

//        when(query.setParameter("DEFAULT_PASSWORD", withDefaultPassword)).thenReturn(Collectors.toList());

        verify(query).setParameter("DEFAULT_PASSWORD", withDefaultPassword);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void updateUser() {
        final boolean flush = true;

        userDao.update(user, flush);
        verify(userDao).update(user);
        verify(userDao).flush();
    }

    @Test
    public void findByRole() {

        when(entityManager.createNamedQuery("User.findByRoleName", User.class)).thenReturn(namedQuery);

        userDao.findByRole(AuthRole.ROLE_ADMIN);
    }


    @Test
    public void existsWithId() {
        final String userID = "admin";
        when(entityManager.createNamedQuery("User.findAllByUserName", User.class)).thenReturn(namedQuery);

        userDao.existsWithId(userID);
    }
}
