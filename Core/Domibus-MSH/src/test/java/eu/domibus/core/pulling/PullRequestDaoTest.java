package eu.domibus.core.pulling;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Thomas Dussart
 * @since 4.2
 */

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PullRequestDaoTest {

    @InjectMocks
    PullRequestDao pullRequestDao;

    @Mock
    private EntityManager em;

    @Test
    public void testPersist() {
        PullRequest pullRequest = new PullRequest();
        pullRequestDao.savePullRequest(pullRequest);
        verify(em).persist(pullRequest);
    }

    @Test
    public void testDeletePullRequest(@Mock final Query query) {
        when(em.createNamedQuery("PullRequest.delete")).thenReturn(query);
        String uuid = "uuid";
        pullRequestDao.deletePullRequest(uuid);
        verify(query).setParameter("UUID", uuid);
        verify(query).executeUpdate();

    }

    @Test
    public void countPendingPullRequest(@Mock final TypedQuery<Long> query) {
        when(em.createNamedQuery("PullRequest.count", Long.class)).thenReturn(query);
        pullRequestDao.countPendingPullRequest();
        verify(query).getSingleResult();
    }

}
