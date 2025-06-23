package eu.domibus.core.message;

import eu.domibus.api.exceptions.DomibusDateTimeException;
import eu.domibus.api.message.UserMessageException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.util.DateUtil;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.scheduler.DomibusQuartzJobBean;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.springframework.beans.factory.annotation.Autowired;
import static org.apache.commons.collections4.CollectionUtils.isEmpty;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MESSAGES_STUCK_IGNORE_RECENT_MINUTES;
import static java.util.concurrent.TimeUnit.MINUTES;

/**
 * A worker that picks up unsent messages that are still in ${@code SEND_ENQUEUED} and ${@code WAITING_FOR_RETRY} states
 * and tries to dispatch them again. Recent messages are ignored by specifying an interval in minutes that should be
 * ignored when looking up for stuck messages.
 *
 * @author Sebastian-Ion TINCU
 * @since 5.0.7
 */
@DisallowConcurrentExecution
public class UnsentMessageSanitizingWorker extends DomibusQuartzJobBean {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(UnsentMessageSanitizingWorker.class);

    @Autowired
    private AuthUtils authUtils;

    @Autowired
    private UserMessageLogDao userMessageLogDao;

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    private UserMessageDefaultService userMessageService;

    @Autowired
    private DateUtil dateUtil;

    @Autowired
    private PModeProvider pModeProvider;

    @Override
    protected void executeJob(JobExecutionContext context, Domain domain) throws JobExecutionException {
        LOG.debug("UnsentMessageSanitizingWorker to be executed");
        authUtils.runWithSecurityContext(this::sanitize, "unsent_user", "unsent_password");
    }

    // TODO IB this is executed every 3 hours by default
    protected void sanitize() {
        // TODO IB this is by default 360 minutes = 6 hours
        int ignoreMinutes = domibusPropertyProvider.getIntegerProperty(DOMIBUS_MESSAGES_STUCK_IGNORE_RECENT_MINUTES);
        LOG.debug("Checking for scheduled messages that have been stuck for more than [{}] minutes", ignoreMinutes);

        int maxRetryTimeout = pModeProvider.getMaxRetryTimeout();
        int retryIgnoreMinutes = maxRetryTimeout + ignoreMinutes;
        LOG.debug("Checking for retry messages that have been stuck for more than [{}] minutes", retryIgnoreMinutes);

        Date minutesAgo;
        try {
            minutesAgo = dateUtil.getDateMinutesAgo(ignoreMinutes);
        } catch (DomibusDateTimeException e) {
            LOG.error("Please use only positive values greater than 0 for the [{}] property", DOMIBUS_MESSAGES_STUCK_IGNORE_RECENT_MINUTES, e);
            return;
        }

        long maxEntityId = dateUtil.getMaxEntityId(MINUTES.toSeconds(retryIgnoreMinutes));
        // TODO IB here the sanitizer gets unsend messages
        List<String> unsentMessageIds = userMessageLogDao.findUnsentMessageIds(minutesAgo, maxEntityId);

        if (unsentMessageIds == null || unsentMessageIds.isEmpty()) {
            LOG.info("No unsent stuck messages found to dispatch");
            return;
        } else {
            LOG.info("{} unsent stuck messages found to dispatch", unsentMessageIds.size());
        }

        List<String> skippedMessageIds = new ArrayList<>();
        LOG.info("Prepare [{}] unsent messages for dispatch", unsentMessageIds.size());
        if (LOG.isDebugEnabled()) {
            LOG.debug("Unsent messages {}", unsentMessageIds);
        }
        for (String unsentMessageId : unsentMessageIds) {
            try {
                // TODO IB here apply again the filter conditions inside
                userMessageService.sendEnqueuedMessage(unsentMessageId);
            } catch (UserMessageException e) {
                skippedMessageIds.add(unsentMessageId);
                LOG.debug("UserMessage [{}] skipped", unsentMessageId, e);
            }
        }
        if (!isEmpty(skippedMessageIds)) {
            LOG.info("[{}] messages skipped {}", skippedMessageIds.size(), skippedMessageIds);
        }
    }
}
