package eu.domibus.core.pulling;

import eu.domibus.AbstractTomcatTestIT;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Date;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public class PullRequestDaoIT extends AbstractTomcatTestIT {

    @Autowired
    private PullRequestDao pullRequestDao;

    private void savePullRequestTransactional(PullRequest pullRequest) {
        pullRequestDao.savePullRequest(pullRequest);
    }

    @Test
    public void testPersist() {
        String uuid = UUID.randomUUID().toString();
        savePullRequestTransactional(getPullRequest(uuid, "mpc"));

        Assertions.assertEquals(1L, pullRequestDao.countPendingPullRequest());
        pullRequestDao.deletePullRequest(uuid);
    }

    private PullRequest getPullRequest(String string, String mpc) {
        PullRequest pullRequest = new PullRequest();
        pullRequest.setUuid(string);
        pullRequest.setMpc(mpc);
        pullRequest.setCreationTime(new Date());
        pullRequest.setNodeId(-1);
        return pullRequest;
    }

    @Test
    public void testDeletePullRequestsOlderThan() {
        String oldUuid = UUID.randomUUID().toString();
        PullRequest oldPullRequest = getPullRequest(oldUuid, "mpc");
        oldPullRequest.setCreationTime(new Date(System.currentTimeMillis() - TimeUnit.MINUTES.toMillis(10)));
        savePullRequestTransactional(oldPullRequest);

        String recentUuid = UUID.randomUUID().toString();
        PullRequest recentPullRequest = getPullRequest(recentUuid, "mpc");
        recentPullRequest.setCreationTime(new Date());
        savePullRequestTransactional(recentPullRequest);

        int deletedCount = pullRequestDao.deletePullRequestsOlderThan(new Date(System.currentTimeMillis() - TimeUnit.MINUTES.toMillis(5)));

        Assertions.assertEquals(1, deletedCount);
        Assertions.assertEquals(1L, pullRequestDao.countPendingPullRequest());

        pullRequestDao.deletePullRequest(recentUuid);
    }

    @Test
    public void testDeletePullRequest() {
        String uuid = UUID.randomUUID().toString();
        savePullRequestTransactional(getPullRequest(uuid, "mpc"));

        pullRequestDao.deletePullRequest(uuid);

        Assertions.assertEquals(0L, pullRequestDao.countPendingPullRequest());
    }

    @Test
    public void countPendingPullRequest() {
        String uuid1 = UUID.randomUUID().toString();
        savePullRequestTransactional(getPullRequest(uuid1, "mpc"));
        String uuid2 = UUID.randomUUID().toString();
        savePullRequestTransactional(getPullRequest(uuid2, "mpc"));
        String uuid3 = UUID.randomUUID().toString();
        savePullRequestTransactional(getPullRequest(uuid3, "mpc"));

        Assertions.assertEquals(3L, pullRequestDao.countPendingPullRequest());

        pullRequestDao.deletePullRequest(uuid1);
        pullRequestDao.deletePullRequest(uuid2);
        pullRequestDao.deletePullRequest(uuid3);
    }

}