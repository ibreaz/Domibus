package eu.domibus.core.audit;

import com.google.common.collect.Sets;
import eu.domibus.core.audit.model.*;
import org.hamcrest.CoreMatchers;
import org.hibernate.internal.SessionFactoryImpl;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.ArgumentCaptor;
import static org.mockito.Mockito.*;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.*;
import java.util.*;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * @author Thomas Dussart
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
public class AuditDaoImplTest {

    @Mock
    EntityManager entityManager;
    @InjectMocks
    AuditDaoImpl auditDao;

    @Test
    public void whereWithNoArgument() {
        CriteriaBuilder criteriaBuilder = mock(CriteriaBuilder.class);
        CriteriaQuery<?> criteriaQuery = mock(CriteriaQuery.class);
        Root<Audit> root = mock(Root.class);
        Predicate predicate = mock(Predicate.class);
        auditDao.where(new HashSet<>(), new HashSet<>(), new HashSet<>(), null, null, criteriaBuilder, criteriaQuery, root);
        // No further verification needed
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void whereWithAllParametersTarget() {
        CriteriaBuilder criteriaBuilder = mock(CriteriaBuilder.class);
        SessionFactoryImpl sessionFactory = mock(SessionFactoryImpl.class);
        CriteriaQuery<?> criteriaQuery = mock(CriteriaQuery.class);
        Root<Audit> root = mock(Root.class);
        Path<Object> auditTargetField = mock(Path.class);
        Path<Object> actionField = mock(Path.class);
        Path<Object> userField = mock(Path.class);
        Path<Date> changedDate = mock(Path.class);
        Path<Date> changedDate2 = mock(Path.class);
        Predicate predicate1 = mock(Predicate.class);
        Predicate predicate2 = mock(Predicate.class);
        Predicate predicate3 = mock(Predicate.class);
        Predicate predicate4 = mock(Predicate.class);
        Predicate predicate5 = mock(Predicate.class);
        HashSet<String> auditTargets = new HashSet<>(Arrays.asList("User", "Pmode"));
        HashSet<String> action = new HashSet<>(Arrays.asList("ADD"));
        HashSet<String> user = new HashSet<>(Arrays.asList("Admin"));
        Date from = new Date();
        Date to = new Date();
        when(root.get("id").get("auditTargetName")).thenReturn(auditTargetField);
        when(auditTargetField.in(auditTargets)).thenReturn(predicate1);
        when(root.get("id").get("action")).thenReturn(actionField);
        when(actionField.in(action)).thenReturn(predicate2);
//        when(root.get("id").get("changed")).thenReturn(changedDate).thenReturn(changedDate2);
        when(criteriaBuilder.greaterThanOrEqualTo(changedDate, from)).thenReturn(predicate3);
        when(criteriaBuilder.lessThanOrEqualTo(changedDate2, to)).thenReturn(predicate4);
        when(root.get("user")).thenReturn(userField);
        when(userField.in(user)).thenReturn(predicate5);
        auditDao.where(
                auditTargets,
                action,
                user,
                from,
                to,
                criteriaBuilder,
                criteriaQuery,
                root);
        ArgumentCaptor<Predicate[]> predicateCaptor = ArgumentCaptor.forClass(Predicate[].class);
        verify(criteriaQuery).where(predicateCaptor.capture());
        Predicate[] predicateList = predicateCaptor.getValue();
        assertEquals(5, predicateList.length);
        assertThat(Arrays.asList(predicateList), CoreMatchers.hasItems(
                predicate1,
                predicate2,
                predicate3,
                predicate4));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void buildAuditListCriteria() {
        CriteriaBuilder criteriaBuilder = mock(CriteriaBuilder.class);
        CriteriaQuery<Audit> criteriaQuery = mock(CriteriaQuery.class);
        Root<Audit> root = mock(Root.class);
        Set<String> auditTarget = new HashSet<>(Arrays.asList("User", "Pmode"));
        Set<String> action = new HashSet<>(Arrays.asList("ADD"));
        Set<String> user = new HashSet<>(Arrays.asList("Admin"));
        Date from = new Date();
        Date to = new Date();
        when(entityManager.getCriteriaBuilder()).thenReturn(criteriaBuilder);
        when(criteriaBuilder.createQuery(Audit.class)).thenReturn(criteriaQuery);
        when(criteriaQuery.from(Audit.class)).thenReturn(root);
        auditDao.buildAuditListCriteria(auditTarget, action, user, from, to);
        verify(criteriaQuery).select(root);
        verify(auditDao).where(auditTarget, action, user, from, to, criteriaBuilder, criteriaQuery, root);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void buildAuditCountCriteria() {
        CriteriaBuilder criteriaBuilder = mock(CriteriaBuilder.class);
        CriteriaQuery<Audit> criteriaQuery = mock(CriteriaQuery.class);
        Root<Audit> root = mock(Root.class);
        Expression<Audit> expression = mock(Expression.class);
        Set<String> auditTarget = new HashSet<>(Arrays.asList("User", "Pmode"));
        Set<String> action = new HashSet<>(Arrays.asList("ADD"));
        Set<String> user = new HashSet<>(Arrays.asList("Admin"));
        Date from = new Date();
        Date to = new Date();
        when(entityManager.getCriteriaBuilder()).thenReturn(criteriaBuilder);
//        when(criteriaBuilder.createQuery(Long.class)).thenReturn(criteriaQuery);
        when(criteriaQuery.from(Audit.class)).thenReturn(root);
//        when(criteriaBuilder.count(root)).thenReturn(expression);
        auditDao.buildAuditCountCriteria(auditTarget, action, user, from, to);
        verify(criteriaQuery).select(expression);
        verify(auditDao).where(auditTarget, action, user, from, to, criteriaBuilder, criteriaQuery, root);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void listAudit() {
        CriteriaQuery<?> criteriaQuery = mock(CriteriaQuery.class);
        TypedQuery<Audit> query = mock(TypedQuery.class);
        when(entityManager.createQuery(any(CriteriaQuery.class))).thenReturn(query);
        when(query.setFirstResult(anyInt())).thenReturn(query);
        when(query.setMaxResults(anyInt())).thenReturn(query);
        when(query.getResultList()).thenReturn(new ArrayList<>());
        auditDao.listAudit(new HashSet<>(Arrays.asList("User", "Pmode")), new HashSet<>(Arrays.asList("ADD")), new HashSet<>(Arrays.asList("Admin")), new Date(), new Date(), 0, 10);
        verify(query).setFirstResult(0);
        verify(query).setMaxResults(10);
        verify(query).getResultList();
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void countAudit() {
        CriteriaQuery<?> criteriaQuery = mock(CriteriaQuery.class);
        TypedQuery<Long> query = mock(TypedQuery.class);
        when(entityManager.createQuery(any(CriteriaQuery.class))).thenReturn(query);
        when(query.getSingleResult()).thenReturn(1L);
        auditDao.countAudit(new HashSet<>(Arrays.asList("User", "Pmode")), new HashSet<>(Arrays.asList("ADD")), new HashSet<>(Arrays.asList("Admin")), new Date(), new Date());
        verify(query).getSingleResult();
        verify(query, never()).setFirstResult(0);
        verify(query, never()).setMaxResults(10);
    }

    @Test
    public void saveMessageAudit() {
        MessageAudit messageAudit = new MessageAudit();
        auditDao.saveMessageAudit(messageAudit);
        verify(entityManager).persist(messageAudit);
    }

    @Test
    public void savePModeAudit() {
        PModeAudit pModeAudit = new PModeAudit();
        auditDao.savePModeAudit(pModeAudit);
        verify(entityManager).persist(pModeAudit);
    }

    @Test
    public void savePModeArchiveAudit() {
        PModeArchiveAudit pModeArchiveAudit = mock(PModeArchiveAudit.class);
        auditDao.savePModeArchiveAudit(pModeArchiveAudit);
        verify(entityManager).persist(pModeArchiveAudit);
    }

    @Test
    public void saveJmsMessageAudit() {
        JmsMessageAudit messageAudit = new JmsMessageAudit();
        auditDao.saveJmsMessageAudit(messageAudit);
        verify(entityManager).persist(messageAudit);
    }

    @Test
    public void customSortAuditNumeric() {
        Date changed = new Date();
        String auditTargetName = "auditTargetName";
        String revisionId = "revisionId";

        AuditId auditId1 = new AuditId("9", revisionId, auditTargetName, "Deleted", changed);
        Audit el1 = new Audit();
        el1.setUser("user1");
        el1.setId(auditId1);

        AuditId auditId2 = new AuditId("10", revisionId, auditTargetName, "Created", changed);
        Audit el2 = new Audit();
        el2.setUser("user1");
        el2.setId(auditId2);

        List<Audit> list = Arrays.asList(el1, el2);
        List<Audit> result = auditDao.customSortAudit(list);
        assertEquals(result.get(0).getId(), "10");
    }

    @Test
    public void customSortAuditString() {
        Date changed = new Date();
        String auditTargetName = "auditTargetName";
        String revisionId = "revisionId";

        AuditId auditId1 = new AuditId("id9", revisionId, auditTargetName, "Deleted", changed);
        Audit el1 = new Audit();
        el1.setUser("user1");
        el1.setId(auditId1);

        AuditId auditId2 = new AuditId("id10", revisionId, auditTargetName, "Created", changed);
        Audit el2 = new Audit();
        el2.setUser("user1");
        el2.setId(auditId2);

        List<Audit> list = Arrays.asList(el1, el2);
        List<Audit> result = auditDao.customSortAudit(list);
        assertEquals(result.get(0).getId(), "id9");
    }

}
