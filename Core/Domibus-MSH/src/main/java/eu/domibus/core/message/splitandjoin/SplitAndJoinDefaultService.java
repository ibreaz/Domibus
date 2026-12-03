package eu.domibus.core.message.splitandjoin;

import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3MessagingWithSecurityProfileMetadata;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.messaging.MessageNotFoundException;
import eu.domibus.api.model.*;
import eu.domibus.api.model.splitandjoin.MessageGroupEntity;
import eu.domibus.api.model.splitandjoin.MessageHeaderEntity;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.SecurityProfileException;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.ebms3.receiver.handler.IncomingSourceMessageHandler;
import eu.domibus.core.ebms3.sender.EbMS3MessageBuilder;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.ebms3.sender.retry.UpdateRetryLoggingService;
import eu.domibus.core.ebms3.ws.attachment.AttachmentCleanupService;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.*;
import eu.domibus.core.message.dictionary.MshRoleDao;
import eu.domibus.core.message.receipt.AS4ReceiptService;
import eu.domibus.core.message.retention.MessageRetentionDefaultService;
import eu.domibus.core.payload.persistence.DomibusPayloadManagerSpiProviderImpl;
import eu.domibus.core.payload.persistence.PayloadPersistence;
import eu.domibus.core.payload.temp.TemporaryPayloadService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.spi.payload.DomibusPayloadManagerSpi;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessageConstants;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Validate;
import org.apache.cxf.attachment.AttachmentDeserializer;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.message.Message;
import org.apache.cxf.message.MessageImpl;
import org.apache.http.entity.ContentType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.activation.DataHandler;
import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;

import java.io.*;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ATTACHMENT_TEMP_STORAGE_LOCATION;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */
@Service
public class SplitAndJoinDefaultService implements SplitAndJoinService {

    private static final Long MB_IN_BYTES = 1048576L;
    public static final String BOUNDARY = "boundary";
    public static final String START = "start";
    public static final String FRAGMENT_FILENAME_SEPARATOR = "_";

    public static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(SplitAndJoinDefaultService.class);
    public static final String ERROR_MESSAGE_GROUP_HAS_EXPIRED = "Group has expired";
    public static final String ERROR_GENERATING_THE_SIGNAL_SOAPMESSAGE_FOR_SOURCE_MESSAGE = "Error generating the Signal SOAPMessage for SourceMessage [";

    @Autowired
    protected DomainContextProvider domainContextProvider;

    @Autowired
    protected MessageGroupDao messageGroupDao;

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    protected SoapUtil soapUtil;

    @Autowired
    protected PModeProvider pModeProvider;

    @Autowired
    DomibusPayloadManagerSpiProviderImpl domibusPayloadManagerSpiProvider;

    @Autowired
    protected MessageUtil messageUtil;

    @Autowired
    protected UserMessageDefaultService userMessageDefaultService;

    @Autowired
    protected UserMessageLogDao userMessageLogDao;

    @Autowired
    protected UpdateRetryLoggingService updateRetryLoggingService;

    @Autowired
    protected AttachmentCleanupService attachmentCleanupService;

    @Autowired
    protected MessagingService messagingService;

    @Autowired
    protected UserMessageService userMessageService;

    @Autowired
    protected IncomingSourceMessageHandler incomingSourceMessageHandler;

    @Autowired
    protected MSHDispatcher mshDispatcher;

    @Autowired
    protected AS4ReceiptService as4ReceiptService;

    @Autowired
    protected EbMS3MessageBuilder messageBuilder;

    @Autowired
    protected MessageRetentionDefaultService messageRetentionService;

    @Autowired
    protected MessageGroupService messageGroupService;

    @Autowired
    protected ErrorLogService errorLogService;

    @Autowired
    protected Ebms3Converter ebms3Converter;

    @Autowired
    protected PartInfoDao partInfoDao;

    @Autowired
    protected MshRoleDao mshRoleDao;

    @Autowired
    protected UserMessageDao userMessageDao;

    @Autowired
    protected SplitAndJoinHelper splitAndJoinHelper;

    @Autowired
    protected SecurityProfileProviderImpl securityProfileProvider;

    @Autowired
    protected TemporaryPayloadService temporaryPayloadService;

    @Override
    public void createUserFragmentsFromSourceFile(String sourceMessageFileName, SOAPMessage sourceMessageRequest, UserMessage userMessage, String contentTypeString, boolean compression, ProcessingType processingType) {
        try {
            createUserFragmentsFromSourceFile(sourceMessageFileName, userMessage, contentTypeString, compression, processingType);
        } finally {
            try {
                attachmentCleanupService.cleanAttachments(sourceMessageRequest);
            } catch (RuntimeException e) {
                LOG.warn("Could not release source message attachments for [{}]", sourceMessageFileName, e);
            }
            deleteTemporaryFile(new File(sourceMessageFileName));
            if (compression) {
                deleteTemporaryFile(new File(sourceMessageFileName + ".zip"));
            }
        }
    }

    private void createUserFragmentsFromSourceFile(String sourceMessageFileName, UserMessage userMessage, String contentTypeString, boolean compression, ProcessingType processingType) {
        MessageGroupEntity messageGroupEntity = new MessageGroupEntity();

        UserMessageDefaultService.setMDCContext(userMessage);
        LOG.debug("Creating UserMessage fragments from source file [{}] for message [{}]. Compression is [{}]", sourceMessageFileName, userMessage.getMessageId(), compression);

        MSHRoleEntity mshRoleEntity = mshRoleDao.findByValue(MSHRole.SENDING);
        messageGroupEntity.setMshRole(mshRoleEntity);
        messageGroupEntity.setGroupId(userMessage.getMessageId());
        messageGroupEntity.setProcessingType(processingType);
        File sourceMessageFile = new File(sourceMessageFileName);
        messageGroupEntity.setMessageSize(BigInteger.valueOf(sourceMessageFile.length()));
        if (compression) {
            final File compressSourceMessage = compressSourceMessage(sourceMessageFileName);
            deleteTemporaryFile(sourceMessageFile);

            LOG.debug("Using [{}] as source message file ", compressSourceMessage);
            sourceMessageFile = compressSourceMessage;
            messageGroupEntity.setCompressedMessageSize(BigInteger.valueOf(compressSourceMessage.length()));
            messageGroupEntity.setCompressionAlgorithm(MessageConstants.COMPRESSION_PROPERTY_VALUE);
        }

        messageGroupEntity.setSoapAction(StringUtils.EMPTY);
        final UserMessage dbUserMessage = userMessageDao.findByMessageId(userMessage.getMessageId(), MSHRole.SENDING);
        messageGroupEntity.setSourceMessage(dbUserMessage);

        MessageExchangeConfiguration exchangeConfig;
        LegConfiguration legConfiguration;
        try {
            exchangeConfig = pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, processingType);
            legConfiguration = pModeProvider.getLegConfigurationByName(exchangeConfig.getLeg());
            LOG.debug("Leg found : [{}]", legConfiguration.getName());
        } catch (EbMS3Exception e) {
            throw new SplitAndJoinException("Could not split SourceMessage " + userMessage.getMessageId() + ". Could not get LegConfiguration", e);
        }

        if (legConfiguration.getSplitting() == null) {
            throw new SplitAndJoinException("Could not split SourceMessage " + userMessage.getMessageId() + ". Splitting configuration is missing for leg " + legConfiguration.getName());
        }

        final ContentType contentType = ContentType.parse(contentTypeString);
        MessageHeaderEntity messageHeaderEntity = new MessageHeaderEntity();
        messageHeaderEntity.setBoundary(contentType.getParameter(BOUNDARY));
        final String start = contentType.getParameter(START);
        messageHeaderEntity.setStart(StringUtils.replaceEach(start, new String[]{"<", ">"}, new String[]{"", ""}));
        messageGroupEntity.setMessageHeaderEntity(messageHeaderEntity);

        List<SplitAndJoinFragmentMetadata> fragmentFiles;
        try {
            fragmentFiles = splitSourceMessage(sourceMessageFile, legConfiguration.getSplitting().getFragmentSize());
        } catch (IOException e) {
            throw new SplitAndJoinException("Could not split SourceMessage " + sourceMessageFileName, e);
        }
        messageGroupEntity.setFragmentCount(Long.valueOf(fragmentFiles.size()));
        deleteTemporaryFile(sourceMessageFile);
        try {
            splitAndJoinHelper.createMessageFragments(dbUserMessage, messageGroupEntity, fragmentFiles);
        } catch (RuntimeException e) {
            deleteUncommittedFragments(fragmentFiles, messageGroupEntity.getEntityId());
            throw e;
        }

        LOG.debug("Finished processing source message file");
    }

    private void deleteTemporaryFile(File file) {
        try {
            Files.deleteIfExists(file.toPath());
        } catch (IOException | RuntimeException e) {
            LOG.warn("Could not delete temporary source file [{}]", file, e);
        }
    }

    @Override
    public void rejoinSourceMessage(String groupId, String sourceMessageFile, String backendName) {
        LOG.debug("Rejoining SourceMessage for group [{}]", groupId);

        final MessageGroupEntity messageGroupEntity = messageGroupDao.findByGroupIdWithMessageHeader(groupId);
        final SOAPMessage sourceRequest = rejoinSourceMessage(messageGroupEntity, new File(sourceMessageFile));
        Ebms3MessagingWithSecurityProfileMetadata ebms3MessagingWithSecurityProfileMetadata = messageUtil.getMessagingWithSecurityProfileMetadata(sourceRequest);

        Ebms3Messaging ebms3Messaging = ebms3MessagingWithSecurityProfileMetadata.getEbms3Messaging();
        UserMessage userMessage = ebms3Converter.convertFromEbms3(ebms3Messaging.getUserMessage());
        UserMessageDefaultService.setMDCContext(userMessage);
        userMessage.setSourceMessage(true);

        MessageExchangeConfiguration exchangeConfig;
        try {
            exchangeConfig = pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.RECEIVING, messageGroupEntity.getProcessingType());
            sourceRequest.setProperty(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY, exchangeConfig.getPmodeKey());
            sourceRequest.setProperty(ProcessingType.class.getName(), messageGroupEntity.getProcessingType());
        } catch (EbMS3Exception | SOAPException e) {
            throw new SplitAndJoinException("Error getting the pmodeKey for source message [" + userMessage.getMessageId() + "]", e);
        }

        incomingSourceMessageHandler.processMessage(sourceRequest, ebms3MessagingWithSecurityProfileMetadata);

        final String sourceMessageId = userMessage.getMessageId();
        messageGroupService.setSourceMessageId(sourceMessageId, groupId);

        userMessageService.scheduleSourceMessageReceipt(sourceMessageId, exchangeConfig.getReversePmodeKey());

        LOG.info("Finished rejoining SourceMessage for group [{}]", groupId);
    }

    @Override
    public void sendSourceMessageReceipt(String sourceMessageId, MessageExchangeConfiguration exchangeConfig) {
        SOAPMessage receiptMessage;
        try {
            receiptMessage = as4ReceiptService.generateReceipt(sourceMessageId, MSHRole.RECEIVING, false);
        } catch (EbMS3Exception e) {
            throw new SplitAndJoinException("Error generating the source message receipt", e);
        }

        try {
            sendSignalMessage(receiptMessage, exchangeConfig);
        } catch (EbMS3Exception e) {
            throw new SplitAndJoinException("Error sending the signal message for the source message", e);
        }

    }

    @Override
    public void sendSignalError(String messageId, String ebMS3ErrorCode, String errorDetail, MessageExchangeConfiguration exchangeConfig) {
        final ErrorCode.EbMS3ErrorCode errorCode = ErrorCode.EbMS3ErrorCode.findErrorCodeBy(ebMS3ErrorCode);

        EbMS3Exception ebMS3Exception = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(errorCode)
                .message(errorDetail)
                .refToMessageId(messageId)
                .mshRole(MSHRole.RECEIVING)
                .build();

        SOAPMessage soapMessage;
        try {
            soapMessage = messageBuilder.buildSOAPFaultMessage(ebMS3Exception.getFaultInfoError());
            sendSignalMessage(soapMessage, exchangeConfig);
        } catch (EbMS3Exception e) {
            throw new SplitAndJoinException(ERROR_GENERATING_THE_SIGNAL_SOAPMESSAGE_FOR_SOURCE_MESSAGE + messageId + "]", e);
        }
    }

    protected void sendSignalMessage(SOAPMessage soapMessage, MessageExchangeConfiguration exchangeConfig) throws EbMS3Exception {
        final LegConfiguration legConfiguration = pModeProvider.getLegConfigurationByName(exchangeConfig.getLeg());
        final Party receiverParty = pModeProvider.getPartyByName(exchangeConfig.getReceiverParty());

        SecurityProfileConfiguration securityProfileConfiguration;
        try {
            securityProfileConfiguration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(legConfiguration.getSecurity().getSecurityProfile());
            Validate.notNull(securityProfileConfiguration, "Security configuration was not found");
        } catch (final SecurityProfileException | NullPointerException e) {
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                    .message("No security configuration found")
                    .mshRole(MSHRole.SENDING)
                    .cause(e)
                    .build();
        }

        try {
            mshDispatcher.dispatch(soapMessage, receiverParty.getEndpoint(), false, securityProfileConfiguration, legConfiguration, exchangeConfig.getPmodeKey());
        } catch (EbMS3Exception e) {
            throw new SplitAndJoinException("Error dispatching SourceMessage receipt", e);
        }
    }

    @Override
    public String generateSourceFileName(String temporaryDirectoryLocation) {
        final String uuid = UUID.randomUUID().toString();
        return temporaryDirectoryLocation + "/" + uuid;
    }

    @Override
    public String getTemporaryDirectoryLocation() {
        final String configuredLocation = domibusPropertyProvider.getProperty(DOMIBUS_ATTACHMENT_TEMP_STORAGE_LOCATION);
        if (StringUtils.isBlank(configuredLocation)) {
            throw new SplitAndJoinException(DomibusCoreErrorCode.DOM_001, "The property [" + DOMIBUS_ATTACHMENT_TEMP_STORAGE_LOCATION + "] is not defined");
        }
        final String temporaryDirectoryLocation = temporaryPayloadService.getAbsoluteLocation(configuredLocation);
        try {
            Files.createDirectories(Paths.get(temporaryDirectoryLocation));
        } catch (IOException | RuntimeException e) {
            throw new SplitAndJoinException(DomibusCoreErrorCode.DOM_001, "Could not create the directory [" + temporaryDirectoryLocation
                    + "] configured with the property [" + DOMIBUS_ATTACHMENT_TEMP_STORAGE_LOCATION + "]", e);
        }
        return temporaryDirectoryLocation;
    }

    @Override
    public File rejoinMessageFragments(String groupId) {
        LOG.debug("Rejoining the SourceMessage for group [{}]", groupId);

        final MessageGroupEntity messageGroupEntity = messageGroupDao.findByGroupId(groupId);
        if (messageGroupEntity == null) {
            throw new SplitAndJoinException("Could not rejoin fragments: could not find group [" + groupId + "]");
        }

        final List<UserMessage> userMessageFragments = userMessageDao.findUserMessageByGroupId(groupId, MSHRole.RECEIVING);

        if (messageGroupEntity.getFragmentCount() != userMessageFragments.size()) {
            throw new SplitAndJoinException("Could not rejoin fragments: number of fragments found [" + userMessageFragments.size() + "] do not correspond with the total fragment count [" + messageGroupEntity.getFragmentCount() + "]");
        }


        List<DataHandler> fragmentFilesInOrder = new ArrayList<>();
        for (UserMessage userMessage : userMessageFragments) {
            List<PartInfo> partInfos = partInfoDao.findPartInfoByUserMessageEntityId(userMessage.getEntityId());
            final PartInfo partInfo = partInfos.iterator().next();
            final String fileName = partInfo.getFileName();
            final DataHandler payloadDatahandler = partInfo.getPayloadDatahandler();
            if (StringUtils.isBlank(fileName)) {
                throw new SplitAndJoinException("Could not rejoin fragments: filename is null for part [" + partInfo.getHref() + "]");
            }
            fragmentFilesInOrder.add(payloadDatahandler);
        }

        final File sourceMessageFile = mergeSourceFile(fragmentFilesInOrder, messageGroupEntity);
        LOG.debug("Rejoined the SourceMessage for group [{}] into file [{}] of length [{}]", groupId, sourceMessageFile, sourceMessageFile.length());

        return sourceMessageFile;
    }

    protected SOAPMessage rejoinSourceMessage(MessageGroupEntity messageGroupEntity, File sourceMessageFile) {
        LOG.debug("Creating the SOAPMessage for group [{}] from file [{}] ", messageGroupEntity.getGroupId(), sourceMessageFile);

        final String contentType = createContentType(messageGroupEntity.getMessageHeaderEntity().getBoundary(), messageGroupEntity.getMessageHeaderEntity().getStart());

        return getUserMessage(sourceMessageFile, contentType);
    }

    public SOAPMessage getUserMessage(File sourceMessageFileName, String contentTypeString) {
        LOG.debug("Parsing the SOAPMessage from file [{}]", sourceMessageFileName);

        try (InputStream rawInputStream = new FileInputStream(sourceMessageFileName)) {
            MessageImpl messageImpl = new MessageImpl();
            final String temporaryDirectoryLocation = getTemporaryDirectoryLocation();
            LOG.debug("Using temporaryDirectoryLocation for attachments [{}]", temporaryDirectoryLocation);
            messageImpl.put(AttachmentDeserializer.ATTACHMENT_DIRECTORY, temporaryDirectoryLocation);
            // the SourceMessage file is created by Domibus itself so the CXF default limit of 50MB per attachment must not apply
            messageImpl.put(AttachmentDeserializer.ATTACHMENT_MAX_SIZE, Long.MAX_VALUE);
            messageImpl.setContent(InputStream.class, rawInputStream);
            messageImpl.put(Message.CONTENT_TYPE, contentTypeString);

            LOG.debug("Start initializeAttachments");
            new AttachmentDeserializer(messageImpl).initializeAttachments();
            LOG.debug("End initializeAttachments");

            LOG.debug("Start createUserMessage");
            final SOAPMessage soapMessage = soapUtil.createUserMessage(messageImpl);
            LOG.debug("End createUserMessage");

            return soapMessage;
        } catch (Exception e) {
            throw new SplitAndJoinException(e);
        }
    }

    @Transactional
    @Override
    public void setSourceMessageAsFailed(UserMessage userMessage) {
        updateRetryLoggingService.setSourceMessageAsFailed(userMessage);
    }

    @Transactional
    @Override
    public void handleSourceMessageSplitFailure(long sourceEntityId, int previousSendAttempts, Throwable failure) {
        UserMessageLog sourceLog = userMessageLogDao.findByEntityId(sourceEntityId);
        if (sourceLog == null) {
            LOG.warn("Source message log [{}] was not found after splitting failed", sourceEntityId);
            return;
        }
        if (sourceLog.getSendAttempts() != previousSendAttempts || !SourceMessageSender.canSplit(sourceLog)) {
            LOG.debug("Ignoring stale split failure for source [{}] in status [{}] with [{}] send attempts",
                    sourceEntityId, sourceLog.getMessageStatus(), sourceLog.getSendAttempts());
            return;
        }
        if (messageGroupDao.hasGroupForSource(sourceEntityId)) {
            LOG.debug("Fragments for source [{}] have already been committed", sourceEntityId);
            return;
        }

        UserMessage sourceMessage = sourceLog.getUserMessage();
        UserMessageDefaultService.setMDCContext(sourceMessage);
        final LegConfiguration leg;
        try {
            leg = pModeProvider.getLegConfiguration(sourceMessage, MSHRole.SENDING, sourceLog.getProcessingType());
        } catch (EbMS3Exception e) {
            LOG.error("Could not resolve the sending leg for source [{}]", sourceMessage.getMessageId(), e);
            updateRetryLoggingService.messageFailed(sourceMessage, sourceLog);
            return;
        }
        updateRetryLoggingService.updatePushedMessageRetryLogging(sourceMessage, leg, null, failure);
    }

    @Transactional
    @Override
    public void setUserMessageFragmentAsFailed(String messageId, MSHRole mshRole) {
        LOG.debug("Setting the UserMessage fragment [{}] as failed", messageId);

        if (mshRole == MSHRole.RECEIVING) {
            LOG.error("Invalid MSHRole [{}] for message fragment [{}]: we can only mark SENDING message fragments as failed", mshRole, messageId);
            return;
        }

        final UserMessage userMessage = userMessageDao.findByMessageId(messageId, mshRole);
        if (userMessage == null) {
            LOG.error("UserMessage not found for message fragment [{}]: could not mark the message fragment as failed", messageId);
            return;
        }

        final UserMessageLog messageLog = userMessageLogDao.findByEntityId(userMessage.getEntityId());
        if (messageLog == null) {
            LOG.error("UserMessageLogEntity not found for message [{}] with entityId [{}]: could not mark the message fragment as failed", messageId, userMessage.getEntityId());
            return;
        }
        final MessageStatus messageStatus = messageLog.getMessageStatus();
        if (MessageStatus.ACKNOWLEDGED == messageStatus || MessageStatus.SEND_FAILURE == messageStatus) {
            LOG.debug("UserMessage fragment [{}] not scheduled to be marked as failed: status is already [{}]", messageId, messageStatus);
            return;
        }

        LOG.info("[Split-and-Join] Changing status of message fragment [{}] from [{}] to [{}]", messageId, messageStatus, MessageStatus.SEND_FAILURE);
        updateRetryLoggingService.messageFailed(userMessage, messageLog);

        // TODO: EDELIVERY-4092 delete/update to DEL the messagingLock record
    }

    @Transactional(propagation = Propagation.REQUIRED)
    @Override
    public void handleSourceMessageSignalError(String messageId) {
        LOG.debug("SplitAndJoin handleSourceMessageSignalError for message [{}]", messageId);

        sendSplitAndJoinFailed(messageId);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    @Override
    public void handleExpiredGroups(BooleanSupplier shouldStop) {
        handleExpiredReceivedGroups(shouldStop);
        handleExpiredSendGroups(shouldStop);
    }

    protected void handleExpiredSendGroups(BooleanSupplier shouldStop) {
        LOG.trace("Handling expired send groups");

        final List<MessageGroupEntity> sendNonExpiredOrRejected = messageGroupDao.findOngoingSendNonExpiredOrRejected();
        final List<MessageGroupEntity> sendExpiredGroups = getSendExpiredGroups(sendNonExpiredOrRejected);

        if (CollectionUtils.isEmpty(sendExpiredGroups)) {
            LOG.trace("No send expired groups found");
            return;
        }
        LOG.debug("Found send expired groups [{}]", sendExpiredGroups);
        for (MessageGroupEntity messageGroupEntity : sendExpiredGroups) {
            if (shouldStop != null && shouldStop.getAsBoolean()) {
                LOG.info("Handle expired send groups needs to stop now.");
                break;
            }
            setSendGroupAsExpired(messageGroupEntity);
        }

        LOG.trace("Finished handling expired send groups");
    }

    protected List<MessageGroupEntity> getSendExpiredGroups(final List<MessageGroupEntity> sendNonExpiredOrRejected) {
        return sendNonExpiredOrRejected.stream().filter(this::isSendGroupExpired).collect(Collectors.toList());
    }

    protected void setSendGroupAsExpired(MessageGroupEntity messageGroupEntity) {
        LOG.debug("Setting the group [{}] as expired", messageGroupEntity.getGroupId());
        messageGroupEntity.setExpired(true);
        messageGroupDao.update(messageGroupEntity);
        userMessageService.scheduleSplitAndJoinSendFailed(messageGroupEntity.getGroupId(), String.format("Message group [%s] has expired", messageGroupEntity.getGroupId()));
    }


    protected void handleExpiredReceivedGroups(BooleanSupplier shouldStop) {
        LOG.trace("Handling expired received groups");

        final List<MessageGroupEntity> receivedNonExpiredOrRejected = messageGroupDao.findOngoingReceivedNonExpiredOrRejected();
        final List<MessageGroupEntity> receivedExpiredGroups = getReceivedExpiredGroups(receivedNonExpiredOrRejected);

        if (CollectionUtils.isEmpty(receivedExpiredGroups)) {
            LOG.trace("No received expired groups found");
            return;
        }
        LOG.debug("Found received expired groups [{}]", receivedExpiredGroups);
        for (MessageGroupEntity receivedExpiredGroup : receivedExpiredGroups) {
            if (shouldStop != null && shouldStop.getAsBoolean()) {
                LOG.info("Handle expired received groups needs to stop now.");
                break;
            }
            setReceivedGroupAsExpired(receivedExpiredGroup);
        }

        LOG.trace("Finished handling expired received groups");
    }


    protected void setReceivedGroupAsExpired(MessageGroupEntity messageGroupEntity) {
        messageGroupEntity.setExpired(true);
        messageGroupDao.update(messageGroupEntity);
        UserMessage sourceMessage = userMessageDao.findByGroupEntityId(messageGroupEntity.getEntityId());
        if (sourceMessage == null) {
            LOG.error("Source message not found for group [{}]: could not schedule receive failed", messageGroupEntity.getGroupId());
            return;
        }
        userMessageService.scheduleSplitAndJoinReceiveFailed(messageGroupEntity.getGroupId(), sourceMessage.getMessageId(), ErrorCode.EbMS3ErrorCode.EBMS_0051.getCode().getErrorCode().getErrorCodeName(), ERROR_MESSAGE_GROUP_HAS_EXPIRED);
    }

    protected List<MessageGroupEntity> getReceivedExpiredGroups(final List<MessageGroupEntity> receivedNonExpiredOrRejected) {
        return receivedNonExpiredOrRejected.stream().filter(this::isReceivedGroupExpired).collect(Collectors.toList());
    }

    protected boolean isSendGroupExpired(MessageGroupEntity messageGroupEntity) {
        final UserMessage sourceUserMessage = userMessageDao.findByGroupEntityId(messageGroupEntity.getEntityId());
        if (sourceUserMessage == null) {
            LOG.error("Source message not found for group [{}]: could not check if the group is expired", messageGroupEntity.getGroupId());
            return false;
        }
        return isGroupExpired(sourceUserMessage, messageGroupEntity.getGroupId(), MSHRole.SENDING, messageGroupEntity.getProcessingType());
    }

    protected boolean isReceivedGroupExpired(MessageGroupEntity messageGroupEntity) {
        final String groupId = messageGroupEntity.getGroupId();
        final List<UserMessage> fragments = userMessageDao.findUserMessageByGroupId(groupId, MSHRole.RECEIVING);
        if (CollectionUtils.isEmpty(fragments)) {
            LOG.debug("No fragments found for group [{}]", groupId);
            return false;
        }

        fragments.sort(Comparator.comparing(UserMessage::getTimestamp));
        final UserMessage firstFragment = fragments.get(0);
        return isGroupExpired(firstFragment, groupId, MSHRole.RECEIVING, messageGroupEntity.getProcessingType());
    }

    protected boolean isGroupExpired(final UserMessage userMessage, String groupId, final MSHRole mshRole, final ProcessingType processingType) {
        LegConfiguration legConfiguration;
        try {
            MessageExchangeConfiguration exchangeConfig = pModeProvider.findUserMessageExchangeContext(userMessage, mshRole, processingType);
            legConfiguration = pModeProvider.getLegConfigurationByName(exchangeConfig.getLeg());
        } catch (EbMS3Exception e) {
            throw new SplitAndJoinException("Error getting the pmodeKey for group " + groupId, e);
        }
        if (legConfiguration.getSplitting() == null) {
            LOG.warn("Could not find Splitting configuration");
            return false;
        }

        final long userMessageEntityId = userMessage.getEntityId();
        //in minutes
        final int joinInterval = legConfiguration.getSplitting().getJoinInterval();
        final UserMessageLog userMessageLog = userMessageLogDao.findByEntityId(userMessageEntityId);
        if (userMessageLog == null) {
            throw new MessageNotFoundException(userMessageEntityId);
        }
        final boolean messageExpired = isMessageExpired(userMessage.getMessageId(), userMessageLog.getReceived(), joinInterval);
        if (messageExpired) {
            LOG.debug("Message group [{}] is expired", groupId);
            return true;
        }
        return false;
    }

    protected boolean isMessageExpired(final String messageId, final Date messageCreationDate, final int joinInterval) {
        final LocalDateTime now = LocalDateTime.now();
        final LocalDateTime messageCreationTime = new Timestamp(messageCreationDate.getTime()).toLocalDateTime();

        LOG.debug("Checking if the (current time [{}] - message [{}] creationTime  time [{}]) > join interval [{} minutes]", now, messageId, messageCreationTime, joinInterval);
        if (Duration.between(messageCreationTime, now).toMinutes() > joinInterval) {
            LOG.debug("Message [{}] creationTime [{}] is older than join interval [{} minutes]", messageId, messageCreationTime, joinInterval);
            return true;
        }
        return false;
    }

    @Transactional
    @Override
    public void splitAndJoinSendFailed(final String groupId, final String errorDetail) {
        LOG.debug("SplitAndJoin send failed for group [{}]. Reason: {}", groupId, errorDetail);

        sendSplitAndJoinFailed(groupId);

        final List<UserMessage> groupUserMessages = userMessageDao.findUserMessageByGroupId(groupId, MSHRole.SENDING);
        groupUserMessages.forEach(userMessage ->
                userMessageService.scheduleSetUserMessageFragmentAsFailed(userMessage.getMessageId(), userMessage.getMshRole().getRole()));

        LOG.debug("Creating error entry for message [{}]", groupId);
        errorLogService.createErrorLog(groupId, ErrorCode.EBMS_0004, "[SPLIT] " + errorDetail, MSHRole.SENDING, groupUserMessages.stream().findAny().orElse(null));
    }


    protected void sendSplitAndJoinFailed(final String groupId) {
        final MessageGroupEntity messageGroupEntity = messageGroupDao.findByGroupId(groupId);
        if (messageGroupEntity == null) {
            LOG.error("Group not found [{}]: couldn't clear SplitAndJoin messages for group", groupId);
            return;
        }

        if (BooleanUtils.isTrue(messageGroupEntity.getRejected())) {
            LOG.debug("The group [{}] is already marked as rejected", groupId);
            return;
        }

        LOG.debug("Marking the group [{}] as rejected", groupId);
        messageGroupEntity.setRejected(true);
        messageGroupDao.update(messageGroupEntity);

        final UserMessage sourceUserMessage = userMessageDao.findByGroupEntityId(messageGroupEntity.getEntityId());
        setSourceMessageAsFailed(sourceUserMessage);
    }

    @Transactional
    @Override
    public void splitAndJoinReceiveFailed(final String groupId, final String sourceMessageId, final String ebMS3ErrorCode, final String errorDetail) {
        LOG.debug("SplitAndJoin receiving failed for group [{}]", groupId);

        final MessageGroupEntity messageGroupEntity = messageGroupDao.findByGroupId(groupId);
        if (messageGroupEntity == null) {
            LOG.error("Group not found [{}]: could not handle splitAndJoinReceiveFailed", groupId);
            return;
        }

        LOG.debug("Marking the group [{}] as rejected", groupId);
        messageGroupEntity.setRejected(true);
        messageGroupDao.update(messageGroupEntity);

        final List<UserMessage> userMessageFragments = userMessageDao.findUserMessageByGroupId(groupId, MSHRole.RECEIVING);
        if (userMessageFragments == null || userMessageFragments.isEmpty()) {
            throw new SplitAndJoinException(ERROR_GENERATING_THE_SIGNAL_SOAPMESSAGE_FOR_SOURCE_MESSAGE + sourceMessageId + "]: no message fragments found");
        }

        messageRetentionService.scheduleDeleteMessages(userMessageFragments);

        if (StringUtils.isNotEmpty(sourceMessageId)) {
            LOG.debug("Scheduling sending the Signal error for SourceMessage [{}]", sourceMessageId);

            final UserMessage messageFragment = userMessageFragments.iterator().next();
            MessageExchangeConfiguration exchangeConfig;
            try {
                exchangeConfig = pModeProvider.findUserMessageExchangeContext(messageFragment, MSHRole.RECEIVING, messageGroupEntity.getProcessingType());
            } catch (EbMS3Exception e) {
                throw new SplitAndJoinException(ERROR_GENERATING_THE_SIGNAL_SOAPMESSAGE_FOR_SOURCE_MESSAGE + sourceMessageId + "]: could not get the MessageExchangeConfiguration", e);
            }
            userMessageDefaultService.scheduleSendingSignalError(sourceMessageId, ebMS3ErrorCode, errorDetail, exchangeConfig.getReversePmodeKey());
        }
    }

    protected File compressSourceMessage(String fileName) {
        String compressedFileName = fileName + ".zip";
        LOG.debug("Compressing the source message file [{}] to [{}]", fileName, compressedFileName);
        try (GZIPOutputStream out = new GZIPOutputStream(new BufferedOutputStream(new FileOutputStream(compressedFileName)));
             FileInputStream sourceMessageInputStream = new FileInputStream(fileName)) {
            byte[] buffer = new byte[PayloadPersistence.DEFAULT_BUFFER_SIZE];
            int len;
            while ((len = sourceMessageInputStream.read(buffer)) != -1) {
                out.write(buffer, 0, len);
            }
        } catch (IOException e) {
            LOG.error("Could not compress the message content to file " + fileName);
            throw new Fault(e);
        }
        LOG.debug("Finished compressing the source message file [{}] to [{}]", fileName, compressedFileName);
        return new File(compressedFileName);
    }


    protected List<SplitAndJoinFragmentMetadata> splitSourceMessage(File sourceMessageFile, int fragmentSizeInMB) throws IOException {
        LOG.debug("Source file [{}] will be split into fragments", sourceMessageFile);

        final long sourceSize = sourceMessageFile.length();
        long fragmentSizeInBytes = fragmentSizeInMB * MB_IN_BYTES;

        long bytesPerSplit;
        long fragmentCount = 1;
        long remainingBytes = 0;
        if (sourceSize > fragmentSizeInBytes) {
            fragmentCount = sourceSize / fragmentSizeInBytes;
            bytesPerSplit = fragmentSizeInBytes;

            if (fragmentCount > 0) {
                remainingBytes = sourceSize % (fragmentCount * fragmentSizeInBytes);
            }
        } else {
            bytesPerSplit = sourceSize;
        }
        return splitSourceFileIntoFragments(sourceMessageFile, fragmentCount, bytesPerSplit, remainingBytes);
    }

    protected List<SplitAndJoinFragmentMetadata> splitSourceFileIntoFragments(File sourceMessageFile, long fragmentCount, long bytesPerSplit, long remainingBytes) throws IOException {
        List<SplitAndJoinFragmentMetadata> result = new ArrayList<>();

        LOG.debug("Splitting SourceMessage [{}] into [{}] fragments, bytesPerSplit [{}], remainingBytes [{}]", sourceMessageFile, fragmentCount, bytesPerSplit, remainingBytes);

        int maxReadBufferSize = PayloadPersistence.DEFAULT_BUFFER_SIZE;
        try (RandomAccessFile raf = new RandomAccessFile(sourceMessageFile, "r")) {
            long totalFragments = fragmentCount + (remainingBytes > 0 ? 1 : 0);
            for (long index = 1; index <= totalFragments; index++) {
                final String fragmentFileName = getFragmentFileName(sourceMessageFile.getName(), index);
                final long size = index <= fragmentCount ? bytesPerSplit : remainingBytes;
                result.add(new SplitAndJoinFragmentMetadata(fragmentFileName, size));
                saveFragmentPayload(size, maxReadBufferSize, raf, fragmentFileName);
            }
        } catch (IOException | RuntimeException e) {
            deleteUncommittedFragments(result, 0);
            throw e;
        }
        return result;
    }

    private void deleteUncommittedFragments(List<SplitAndJoinFragmentMetadata> fragments, long groupEntityId) {
        try {
            // A notification can fail after the database committed this attempt's group and fragments.
            if (groupEntityId != 0 && messageGroupDao.read(groupEntityId) != null) {
                return;
            }
            String domain = domainContextProvider.getCurrentDomain().getCode();
            DomibusPayloadManagerSpi storage = domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpiForCurrentDomain();
            if (storage.arePayloadsStoredInDomibusDatabase()) {
                return;
            }
            for (SplitAndJoinFragmentMetadata fragment : fragments) {
                try {
                    String location = storage.getAbsolutePayloadLocation(domain, fragment.getFragmentFileName());
                    storage.deletePayload(domain, location);
                } catch (RuntimeException e) {
                    LOG.warn("Could not delete provisional fragment [{}]", fragment.getFragmentFileName(), e);
                }
            }
        } catch (RuntimeException e) {
            LOG.warn("Could not clean up provisional fragments for group entity [{}]", groupEntityId, e);
        }
    }

    protected void saveFragmentPayload(long bytesPerSplit, int maxReadBufferSize, RandomAccessFile raf, final String fragmentFileName) throws IOException {
        LOG.debug("Saving fragment file [{}]", fragmentFileName);

        final Domain currentDomain = domainContextProvider.getCurrentDomain();
        final DomibusPayloadManagerSpi domibusPayloadManagerSpiForCurrentDomain = domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpiForCurrentDomain();

        try (final OutputStream outputStream = domibusPayloadManagerSpiForCurrentDomain.getStreamForStoringPayload(currentDomain.getCode(), fragmentFileName);
             BufferedOutputStream bw = new BufferedOutputStream(outputStream)) {
            if (bytesPerSplit > maxReadBufferSize) {
                long numReads = bytesPerSplit / maxReadBufferSize;
                long numRemainingRead = bytesPerSplit % maxReadBufferSize;
                for (int index = 0; index < numReads; index++) {
                    copyToOutputStream(raf, bw, maxReadBufferSize);
                }
                if (numRemainingRead > 0) {
                    copyToOutputStream(raf, bw, numRemainingRead);
                }
            } else {
                copyToOutputStream(raf, bw, bytesPerSplit);
            }
        }
    }

    protected void copyToOutputStream(RandomAccessFile raf, BufferedOutputStream bw, long numBytes) throws IOException {
        byte[] buf = new byte[(int) numBytes];
        int val = raf.read(buf);
        if (val != -1) {
            bw.write(buf);
        }
    }

    protected String getFragmentFileName(String sourceFileName, long fragmentNumber) {
        return sourceFileName + FRAGMENT_FILENAME_SEPARATOR + fragmentNumber;
    }

    protected String createContentType(String boundary, String start) {
        final String contentType = "multipart/related; type=\"application/soap+xml\"; boundary=" + boundary + "; start=" + start + "; start-info=\"application/soap+xml\"";
        LOG.debug("Created contentType [{}]", contentType);
        return contentType;
    }

    protected File mergeSourceFile(List<DataHandler> fragmentFilesInOrder, MessageGroupEntity messageGroupEntity) {
        final String temporaryDirectoryLocation = getTemporaryDirectoryLocation();
        String sourceFileName = generateSourceFileName(temporaryDirectoryLocation);
        String outputFileName = sourceFileName;
        final boolean sourceMessageCompressed = isSourceMessageCompressed(messageGroupEntity);
        if (sourceMessageCompressed) {
            outputFileName = sourceFileName + "_compressed";
        }

        final File outputFile = new File(outputFileName);

        LOG.debug("Merging files [{}] for group [{}] into file [{}]", fragmentFilesInOrder, messageGroupEntity.getGroupId(), outputFile);

        try (OutputStream mergingStream = new FileOutputStream(outputFile)) {
            mergeFiles(fragmentFilesInOrder, mergingStream);
        } catch (IOException exp) {
            throw new SplitAndJoinException("Could not rejoin fragments", exp);
        }
        if (!sourceMessageCompressed) {
            return outputFile;
        }

        final File decompressedSourceFile = new File(sourceFileName);
        try {
            LOG.debug("Decompressing SourceMessage file [{}] into file [{}]", outputFile, decompressedSourceFile);
            decompressGzip(outputFile, decompressedSourceFile);
            LOG.debug("Deleting file [{}]", outputFile);
            final boolean delete = outputFile.delete();
            if (!delete) {
                LOG.warn("Could not delete file [{}]", outputFile);
            }
        } catch (IOException exp) {
            throw new SplitAndJoinException("Could not rejoin fragments", exp);
        }
        return decompressedSourceFile;
    }

    protected boolean isSourceMessageCompressed(MessageGroupEntity messageGroupEntity) {
        return StringUtils.isNotBlank(messageGroupEntity.getCompressionAlgorithm());
    }

    protected void mergeFiles(List<DataHandler> dataHandlers, OutputStream mergingStream) throws IOException {
        for (DataHandler dataHandler : dataHandlers) {
            try (InputStream inputStream = dataHandler.getInputStream()) {
                IOUtils.copy(inputStream, mergingStream, PayloadPersistence.DEFAULT_BUFFER_SIZE);
                mergingStream.flush();
            }
        }
    }

    protected void decompressGzip(File input, File output) throws IOException {
        try (GZIPInputStream in = new GZIPInputStream(new FileInputStream(input))) {
            try (FileOutputStream out = new FileOutputStream(output)) {
                IOUtils.copy(in, out, PayloadPersistence.DEFAULT_BUFFER_SIZE);
            }
        }
    }
}
