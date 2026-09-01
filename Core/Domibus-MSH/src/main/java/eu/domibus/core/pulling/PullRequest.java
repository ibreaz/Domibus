package eu.domibus.core.pulling;


import javax.persistence.*;
import java.util.Date;

/**
 * @author Thomas Dussart
 * @since 5.0
 */
@Entity
@Table(name = "TB_PULL_REQUEST")
@NamedQueries({
        @NamedQuery(name = "PullRequest.count", query = "select count(uuid) from PullRequest"),
        @NamedQuery(name = "PullRequest.delete", query = "delete from PullRequest pr where pr.uuid= :UUID"),
        @NamedQuery(name = "PullRequest.deleteOlderThan", query = "delete from PullRequest pr where pr.creationTime < :creationTime"),
        @NamedQuery(name = "PullRequest.countOlderThanByNodeId", query = "select pr.nodeId, count(pr.uuid) from PullRequest pr where pr.creationTime < :creationTime group by pr.nodeId"),
})
public class PullRequest {

    @Id
    @Column(name = "PULL_REQUEST_UUID")
    private String uuid;

    @Column(name = "MPC")
    private String mpc;

    @Temporal(TemporalType.TIMESTAMP)
    @Column(name = "CREATION_TIME", nullable = false)
    private Date creationTime;

    @Column(name = "NODE_ID", nullable = false)
    private Integer nodeId;

    public PullRequest() {

    }

    public String getUuid() {
        return uuid;
    }

    public void setUuid(String uuid) {
        this.uuid = uuid;
    }

    public String getMpc() {
        return mpc;
    }

    public void setMpc(String mpc) {
        this.mpc = mpc;
    }

    public Date getCreationTime() {
        return creationTime;
    }

    public void setCreationTime(Date creationTime) {
        this.creationTime = creationTime;
    }

    public Integer getNodeId() {
        return nodeId;
    }

    public void setNodeId(Integer nodeId) {
        this.nodeId = nodeId;
    }


}
