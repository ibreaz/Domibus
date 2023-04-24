package eu.domibus.core.message.retention;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.usermessage.UserMessageLogService;
import eu.domibus.core.earchive.EArchiveBatchUserMessage;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.pmode.ConfigurationDAO;
import eu.domibus.core.scheduler.DomibusQuartzJobBean;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.stream.Collectors;

/**
 * @author maierga
 * @since 5.0.5
 */

@DisallowConcurrentExecution
public class OngoingMessagesSanitizingWorker  extends DomibusQuartzJobBean {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(OngoingMessagesSanitizingWorker.class);

    @Autowired
    private AuthUtils authUtils;

    @Autowired
    private ConfigurationDAO configurationDAO;

    @Autowired
    private UserMessageLogService userMessageLogService;

    @Autowired
    private UserMessageLogDao userMessageLogDao;

    @Override
    protected void executeJob(JobExecutionContext context, Domain domain) throws JobExecutionException {
        LOG.debug("OngoingMessagesSanitizingWorker to be executed");
        authUtils.runWithSecurityContext(this::executeJob, "retention_user", "retention_password");
    }

    protected void executeJob() {
        if (!configurationDAO.configurationExists()) {
            LOG.debug("Missing pMode configuration.");
            return;
        }

        List<EArchiveBatchUserMessage> messagesNotFinalAsc = userMessageLogDao.findMessagesNotFinalAsc(0, Long.MAX_VALUE);
        if(messagesNotFinalAsc.isEmpty()){
            LOG.debug("No ongoing messages found.");
            return;
        }
        String messageIds = messagesNotFinalAsc.stream().map(EArchiveBatchUserMessage::getMessageId)
                .collect(Collectors.joining(","));
        LOG.debug("Found these ongoing messages : {}", messageIds);

        //todo
    }
}
