package eu.domibus.ext.domain.messagelog;

import java.io.Serializable;
import java.util.List;

/**
 * DTO representing the result of a message log query for plugins.
 *
 * @author Ion Perpegel
 * @since 5.2
 */
public class MessageLogResultDTO implements Serializable {

    private List<MessageLogDTO> messageLogEntries;
    private Long count;
    private boolean estimatedCount;
    private Integer page;
    private Integer pageSize;

    public List<MessageLogDTO> getMessageLogEntries() {
        return messageLogEntries;
    }

    public void setMessageLogEntries(List<MessageLogDTO> messageLogEntries) {
        this.messageLogEntries = messageLogEntries;
    }

    public Long getCount() {
        return count;
    }

    public void setCount(Long count) {
        this.count = count;
    }

    public boolean isEstimatedCount() {
        return estimatedCount;
    }

    public void setEstimatedCount(boolean estimatedCount) {
        this.estimatedCount = estimatedCount;
    }

    public Integer getPage() {
        return page;
    }

    public void setPage(Integer page) {
        this.page = page;
    }

    public Integer getPageSize() {
        return pageSize;
    }

    public void setPageSize(Integer pageSize) {
        this.pageSize = pageSize;
    }
}
