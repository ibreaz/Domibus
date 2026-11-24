package eu.domibus.core.message.splitandjoin;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MSHRoleEntity;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.model.splitandjoin.MessageFragmentEntity;
import eu.domibus.api.model.splitandjoin.MessageGroupEntity;
import eu.domibus.core.message.UserMessageFactory;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.UserMessageLogDefaultService;
import eu.domibus.core.message.dictionary.MshRoleDao;
import eu.domibus.core.plugin.handler.MessageSubmitterImpl;
import eu.domibus.core.scheduler.ReprogrammableService;
import eu.domibus.messaging.MessagingProcessingException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * @author Ion Perpegel
 * @since 5.0
 * <p>
 * Spin-off from splitAndJoinService to break a cyclic dependency
 */
@Service
public class SplitAndJoinHelper {

    @Autowired
    protected UserMessageLogDao userMessageLogDao;

    @Autowired
    protected UserMessageFactory userMessageFactory;

    @Autowired
    MessageSubmitterImpl messageSubmitter;

    @Autowired
    protected MessageGroupDao messageGroupDao;

    @Autowired
    protected MshRoleDao mshRoleDao;

    @Autowired
    protected UserMessageLogDefaultService userMessageLogService;

    @Autowired
    protected ReprogrammableService reprogrammableService;

    @Transactional(propagation = Propagation.REQUIRES_NEW, timeout = 1200) // 20 minutes
    public void createMessageFragments(UserMessage sourceMessage, MessageGroupEntity messageGroupEntity, List<SplitAndJoinFragmentMetadata> fragmentFiles) {
        final UserMessageLog sourceMessageLog = userMessageLogDao.findByEntityId(sourceMessage.getEntityId());
        if (sourceMessageLog == null) {
            throw new SplitAndJoinException("Could not create message fragments: source message log not found for message [" + sourceMessage.getMessageId() + "]");
        }
        if (!SourceMessageSender.canSplit(sourceMessageLog) || messageGroupDao.hasGroupForSource(sourceMessage.getEntityId())) {
            throw new SplitAndJoinException("Source message [" + sourceMessage.getMessageId() + "] is no longer awaiting fragment creation");
        }
        final ProcessingType processingType = sourceMessageLog.getProcessingType();
        if (processingType == null) {
            throw new SplitAndJoinException("Could not create message fragments: processing type is missing for source message [" + sourceMessage.getMessageId() + "]");
        }

        messageGroupDao.create(messageGroupEntity);

        final String backendName = sourceMessageLog.getBackend();
        for (int index = 0; index < fragmentFiles.size(); index++) {
            try {
                final SplitAndJoinFragmentMetadata fragmentFile = fragmentFiles.get(index);
                createMessagingForFragment(sourceMessage, messageGroupEntity, backendName, processingType, fragmentFile, index + 1);
            } catch (MessagingProcessingException e) {
                throw new SplitAndJoinException("Could not create Messaging for fragment " + index, e);
            }
        }

        if (sourceMessageLog.getMessageStatus() == MessageStatus.WAITING_FOR_RETRY) {
            reprogrammableService.removeRescheduleInfo(sourceMessageLog);
            sourceMessageLog.setScheduled(null);
        }
        userMessageLogService.updateUserMessageStatus(sourceMessageLog.getUserMessage(), sourceMessageLog, MessageStatus.WAITING_FOR_RECEIPT);
    }

    protected void createMessagingForFragment(UserMessage sourceUserMessage, MessageGroupEntity messageGroupEntity, String backendName, ProcessingType processingType, SplitAndJoinFragmentMetadata splitAndJoinFragmentMetadata, int index) throws MessagingProcessingException {
        Long fragmentNumber = Long.valueOf(index);
        final UserMessage userMessageFragment = userMessageFactory.createUserMessageFragment(sourceUserMessage, messageGroupEntity, fragmentNumber, splitAndJoinFragmentMetadata.getFragmentFileName());
        final MSHRoleEntity mshRoleEntity = mshRoleDao.findByValue(MSHRole.SENDING); // or the role of the source message
        userMessageFragment.setMshRole(mshRoleEntity);
        MessageFragmentEntity messageFragmentEntity = userMessageFactory.createMessageFragmentEntity(messageGroupEntity, fragmentNumber);
        PartInfo messageFragmentPartInfo = userMessageFactory.createMessageFragmentPartInfo(splitAndJoinFragmentMetadata, fragmentNumber);
        messageSubmitter.submitMessageFragment(userMessageFragment, messageFragmentEntity, messageFragmentPartInfo, backendName, processingType);
    }
}
