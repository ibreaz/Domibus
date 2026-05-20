package eu.domibus.core.user.ui;

import eu.domibus.core.dao.BasicDao;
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
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * @author Soumya Chandran
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class UserFilteringDaoTest {

    @InjectMocks
    UserFilteringDao userFilteringDao;

    @Mock
    Predicate predicate;

    @Mock
    CriteriaBuilder criteriaBuilder;

    @Mock
    Root<User> userEntity;

    @Mock
    BasicDao basicDao;

    @Mock
    EntityManager entityManager;

    @Test
    @Disabled("EDELIVERY-16641")
    public void getPredicates() {
        Map<String, Object> filters = new HashMap<>();
        filters.put(userFilteringDao.USER_ROLE, "ROLE_ADMIN");
        filters.put(userFilteringDao.USER_NAME, "admin");
        filters.put(userFilteringDao.DELETED_USER, true);

        List<Predicate> predicates = userFilteringDao.getPredicates(filters, criteriaBuilder, userEntity);

        Assertions.assertEquals(predicates.size(), 3);
    }
}
