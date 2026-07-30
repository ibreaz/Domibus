package eu.domibus.core.pulling;

import eu.domibus.common.JPAConstants;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * @author Thomas Dussart
 * @since 5.0
 */

@Repository("pullRequestDAO")
public class PullRequestDao {

    @PersistenceContext(unitName = JPAConstants.PERSISTENCE_UNIT_NAME)
    protected EntityManager em;

    @Transactional(propagation = Propagation.REQUIRED)
    public void savePullRequest(PullRequest pullRequest) {
        em.persist(pullRequest);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void deletePullRequest(String pullRequestUUID) {
        Query query = this.em.createNamedQuery("PullRequest.delete");
        query.setParameter("UUID",pullRequestUUID);
        query.executeUpdate();
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public Long countPendingPullRequest() {
        final TypedQuery<Long> query = this.em.createNamedQuery("PullRequest.count", Long.class);
        return query.getSingleResult();
    }

    public Map<Integer, Long> getStalePullRequestCountByNodeId(Date creationTime) {
        TypedQuery<Object[]> query = em.createNamedQuery("PullRequest.countOlderThanByNodeId", Object[].class);
        query.setParameter("creationTime", creationTime);

        Map<Integer, Long> countByNodeId = new TreeMap<>();
        List<Object[]> rows = query.getResultList();
        for (Object[] row : rows) {
            countByNodeId.put((Integer) row[0], (Long) row[1]);
        }
        return countByNodeId;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public int deletePullRequestsOlderThan(Date creationTime) {
        Query query = this.em.createNamedQuery("PullRequest.deleteOlderThan");
        query.setParameter("creationTime", creationTime);
        return query.executeUpdate();
    }
}
