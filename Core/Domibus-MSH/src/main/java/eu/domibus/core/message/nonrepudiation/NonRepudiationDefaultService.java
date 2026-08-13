package eu.domibus.core.message.nonrepudiation;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.messaging.MessageNotFoundException;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.RawEnvelopeDto;
import eu.domibus.api.model.SignalMessageRaw;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageRaw;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.audit.AuditService;
import eu.domibus.core.audit.envers.ModificationType;
import eu.domibus.core.ebms3.receiver.policy.SetPolicyInClientInterceptor;
import eu.domibus.core.logging.cxf.DomibusLoggingEventHelper;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.cxf.phase.PhaseInterceptorChain;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.xml.soap.SOAPMessage;
import javax.xml.transform.TransformerException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_NONREPUDIATION_AUDIT_ACTIVE;
import static eu.domibus.messaging.MessageConstants.RAW_MESSAGE_XML;

/**
 * @author Cosmin Baciu
 * @author Ion Perpegel
 * @since 3.3
 */
@Service
public class NonRepudiationDefaultService implements NonRepudiationService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(NonRepudiationDefaultService.class);
    public static final String PERSIST_RAW_XML_ENVELOPE = "Persist raw XML envelope: [{}]";
    public static final String NON_REPUDIATION_AUDIT_IS_DISABLED_SKIP_SAVING_NON_REPUDIATION_DATA = "Non Repudiation Audit is disabled, skip saving non-repudiation data.";

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    protected UserMessageRawEnvelopeDao rawEnvelopeLogDao;

    @Autowired
    protected SignalMessageRawEnvelopeDao signalMessageRawEnvelopeDao;

    @Autowired
    protected SoapUtil soapUtil;

    @Autowired
    private UserMessageDao userMessageDao;

    @Autowired
    private AuditService auditService;

    @Autowired
    protected SignalMessageRawService signalMessageRawService;

    @Override
    @Transactional
    public void saveUserMessageRawEnvelope(String rawXMLMessage, Long messageEntityId) {
        saveUserMessageRawEnvelopeInternal(rawXMLMessage, messageEntityId);
    }

    @Override
    @Transactional
    public void saveUserMessageRawEnvelope(byte[] rawXMLMessage, Long messageEntityId, boolean compressed) {
        saveUserMessageRawEnvelopeInternal(rawXMLMessage, messageEntityId, compressed);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void saveUserMessageRawEnvelopeInANewTransaction(String rawXMLMessage, Long messageEntityId) {
        saveUserMessageRawEnvelopeInternal(rawXMLMessage, messageEntityId);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void saveUserMessageRawEnvelopeInANewTransaction(byte[] rawXMLMessage, Long messageEntityId, boolean compressed) {
        saveUserMessageRawEnvelopeInternal(rawXMLMessage, messageEntityId, compressed);
    }

    protected void saveUserMessageRawEnvelopeInternal(String rawXMLMessage, Long messageEntityId) {
        if (isNonRepudiationAuditDisabled()) {
            LOG.debug(NON_REPUDIATION_AUDIT_IS_DISABLED_SKIP_SAVING_NON_REPUDIATION_DATA);
            return;
        }

        printRawXml(rawXMLMessage);
        UserMessageRaw rawEnvelopeLog = new UserMessageRaw();
        rawEnvelopeLog.setUserMessage(userMessageDao.findByReference(messageEntityId));
        rawEnvelopeLog.setRawXML(rawXMLMessage);

        rawEnvelopeLogDao.create(rawEnvelopeLog);
    }

    protected void saveUserMessageRawEnvelopeInternal(byte[] rawXMLMessage, Long messageEntityId, boolean compressed) {
        if (isNonRepudiationAuditDisabled()) {
            LOG.debug(NON_REPUDIATION_AUDIT_IS_DISABLED_SKIP_SAVING_NON_REPUDIATION_DATA);
            return;
        }

        UserMessageRaw rawEnvelopeLog = new UserMessageRaw();
        rawEnvelopeLog.setUserMessage(userMessageDao.findByReference(messageEntityId));
        rawEnvelopeLog.setRawXMLBytes(rawXMLMessage, compressed);

        rawEnvelopeLogDao.create(rawEnvelopeLog);
    }

    /**
     * Updates the raw envelope for a UserMessage.
     *
     * @param rawXMLMessage    the raw XML content
     * @param messageEntityId  the entity id of the UserMessage
     */
    @Override
    @Transactional
    public void updateUserMessageRawEnvelope(String rawXMLMessage, Long messageEntityId) {
        updateUserMessageRawEnvelopeInternal(rawXMLMessage, messageEntityId);
    }

    @Override
    @Transactional
    public void updateUserMessageRawEnvelope(byte[] rawXMLMessage, Long messageEntityId, boolean compressed) {
        updateUserMessageRawEnvelopeInternal(rawXMLMessage, messageEntityId, compressed);
    }

    /**
     * Updates the raw envelope for a UserMessage.
     * We use REQUIRES_NEW to ensure the update is performed in a new transaction,
     * so in case it fails the existing transaction will not be rolled back.
     *
     * @param rawXMLMessage    the raw XML content
     * @param messageEntityId  the entity id of the UserMessage
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void updateUserMessageRawEnvelopeInANewTransaction(String rawXMLMessage, Long messageEntityId) {
        updateUserMessageRawEnvelopeInternal(rawXMLMessage, messageEntityId);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void updateUserMessageRawEnvelopeInANewTransaction(byte[] rawXMLMessage, Long messageEntityId, boolean compressed) {
        updateUserMessageRawEnvelopeInternal(rawXMLMessage, messageEntityId, compressed);
    }

    protected void updateUserMessageRawEnvelopeInternal(String rawXMLMessage, Long messageEntityId) {
        if (isNonRepudiationAuditDisabled()) {
            LOG.debug(NON_REPUDIATION_AUDIT_IS_DISABLED_SKIP_SAVING_NON_REPUDIATION_DATA);
            return;
        }

        UserMessageRaw entity = new UserMessageRaw();
        entity.setRawXML(rawXMLMessage);
        rawEnvelopeLogDao.updateRawXML(messageEntityId, entity.getRawXMLBytes(), entity.getCompressed());
    }

    protected void updateUserMessageRawEnvelopeInternal(byte[] rawXMLMessage, Long messageEntityId, boolean compressed) {
        if (isNonRepudiationAuditDisabled()) {
            LOG.debug(NON_REPUDIATION_AUDIT_IS_DISABLED_SKIP_SAVING_NON_REPUDIATION_DATA);
            return;
        }

        rawEnvelopeLogDao.updateRawXML(messageEntityId, rawXMLMessage, compressed);
    }

    private void printRawXml(String rawXMLMessage) {
        if (LOG.isDebugEnabled()) {
            LOG.debug(PERSIST_RAW_XML_ENVELOPE, soapUtil.getRawXmlForLogging(rawXMLMessage));
        }
    }

    @Override
    public UserMessageRaw createReceivedUserMessageRaw(SOAPMessage request) throws TransformerException {
        String rawXMLMessage = null;
        if (PhaseInterceptorChain.getCurrentMessage() != null && PhaseInterceptorChain.getCurrentMessage().getExchange() != null) {
            //For push
            rawXMLMessage = (String) PhaseInterceptorChain.getCurrentMessage().getExchange().get(RAW_MESSAGE_XML);
        }

        if (StringUtils.isBlank(rawXMLMessage)) {
            //For pull
            rawXMLMessage = SetPolicyInClientInterceptor.RAW_MESSAGE_XML.get();
        }

        if (rawXMLMessage == null) {
            rawXMLMessage = soapUtil.getRawXMLMessage(request);
        }

        UserMessageRaw rawEnvelopeLog = new UserMessageRaw();
        rawEnvelopeLog.setRawXML(rawXMLMessage);
        return rawEnvelopeLog;
    }

    @Override
    @Transactional
    public void saveSignalMessageRawEnvelope(String rawXMLMessage, Long messageEntityId) {
        saveSignalMessageRawEnvelopeInternal(rawXMLMessage, messageEntityId);
    }

    @Override
    @Transactional
    public void saveSignalMessageRawEnvelope(byte[] rawXMLMessage, Long messageEntityId, boolean compressed) {
        saveSignalMessageRawEnvelopeInternal(rawXMLMessage, messageEntityId, compressed);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void saveSignalMessageRawEnvelopeInANewTransaction(String rawXMLMessage, Long messageEntityId) {
        saveSignalMessageRawEnvelopeInternal(rawXMLMessage, messageEntityId);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void saveSignalMessageRawEnvelopeInANewTransaction(byte[] rawXMLMessage, Long messageEntityId, boolean compressed) {
        saveSignalMessageRawEnvelopeInternal(rawXMLMessage, messageEntityId, compressed);
    }

    protected void saveSignalMessageRawEnvelopeInternal(String rawXMLMessage, Long messageEntityId) {
        if (isNonRepudiationAuditDisabled()) {
            LOG.debug(NON_REPUDIATION_AUDIT_IS_DISABLED_SKIP_SAVING_NON_REPUDIATION_DATA);
            return;
        }
        if (StringUtils.isBlank(rawXMLMessage)) {
            LOG.warn("Could not save the outgoing raw envelope for signal message with entity id [{}]: raw envelope is null", messageEntityId);
            return;
        }

        printRawXml(rawXMLMessage);
        try {
            signalMessageRawService.saveSignalMessageRawService(rawXMLMessage, messageEntityId);
        } catch (Exception e) {//a typical error is DataIntegrityViolationException see EDELIVERY-12914
            LOG.error("Could not persist Signal raw envelope for signal message with id [{}]: [{}]", messageEntityId, rawXMLMessage);
            throw new DomibusCoreException(DomibusCoreErrorCode.DOM_001, "Error saving the signal raw message with id [" + messageEntityId + "]", e);
        }
    }

    protected void saveSignalMessageRawEnvelopeInternal(byte[] rawXMLMessage, Long messageEntityId, boolean compressed) {
        if (isNonRepudiationAuditDisabled()) {
            LOG.debug(NON_REPUDIATION_AUDIT_IS_DISABLED_SKIP_SAVING_NON_REPUDIATION_DATA);
            return;
        }
        if (rawXMLMessage == null) {
            LOG.warn("Could not save the outgoing raw envelope for signal message with entity id [{}]: raw envelope is null", messageEntityId);
            return;
        }
        try {
            signalMessageRawService.saveSignalMessageRawService(rawXMLMessage, messageEntityId, compressed);
        } catch (Exception e) {//a typical error is DataIntegrityViolationException see EDELIVERY-12914
            LOG.error("Could not persist Signal raw envelope, compressed [{}] for signal message with id [{}]: [{}]", compressed, messageEntityId, rawXMLMessage);
            throw new DomibusCoreException(DomibusCoreErrorCode.DOM_001, "Error saving the signal raw message with id [" + messageEntityId + "]", e);
        }
    }

    /**
     * Updates the raw envelope for a SignalMessage.
     *
     * @param rawXMLMessage    the raw XML content
     * @param messageEntityId  the entity id of the SignalMessage
     */
    @Override
    @Transactional
    public void updateSignalMessageRawEnvelope(String rawXMLMessage, Long messageEntityId) {
        updateSignalMessageRawEnvelopeInternal(rawXMLMessage, messageEntityId);
    }

    @Override
    @Transactional
    public void updateSignalMessageRawEnvelope(byte[] rawXMLMessage, Long messageEntityId, boolean compressed) {
        updateSignalMessageRawEnvelopeInternal(rawXMLMessage, messageEntityId, compressed);
    }

    /**
     * Updates the raw envelope for a SignalMessage.
     * We use REQUIRES_NEW to ensure the update is performed in a new transaction,
     * which is necessary when this method is called after a failed save attempt (e.g. DataIntegrityViolationException during retries)
     * that might have marked the current transaction for rollback.
     *
     * @param rawXMLMessage    the raw XML content
     * @param messageEntityId  the entity id of the SignalMessage
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void updateSignalMessageRawEnvelopeInANewTransaction(String rawXMLMessage, Long messageEntityId) {
        updateSignalMessageRawEnvelopeInternal(rawXMLMessage, messageEntityId);
        }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void updateSignalMessageRawEnvelopeInANewTransaction(byte[] rawXMLMessage, Long messageEntityId, boolean compressed) {
        updateSignalMessageRawEnvelopeInternal(rawXMLMessage, messageEntityId, compressed);
    }

    protected void updateSignalMessageRawEnvelopeInternal(String rawXMLMessage, Long messageEntityId) {
        if (isNonRepudiationAuditDisabled()) {
            LOG.debug(NON_REPUDIATION_AUDIT_IS_DISABLED_SKIP_SAVING_NON_REPUDIATION_DATA);
            return;
        }

        SignalMessageRaw entity = new SignalMessageRaw();
        entity.setRawXML(rawXMLMessage);
        signalMessageRawEnvelopeDao.updateRawXML(messageEntityId, entity.getRawXMLBytes(), entity.getCompressed());
    }

    protected void updateSignalMessageRawEnvelopeInternal(byte[] rawXMLMessage, Long messageEntityId, boolean compressed) {
        if (isNonRepudiationAuditDisabled()) {
            LOG.debug(NON_REPUDIATION_AUDIT_IS_DISABLED_SKIP_SAVING_NON_REPUDIATION_DATA);
            return;
        }

        signalMessageRawEnvelopeDao.updateRawXML(messageEntityId, rawXMLMessage, compressed);
    }

    @Override
    public String extractRawXMLMessage(SOAPMessage message) {
        try {
            return soapUtil.getRawXMLMessage(message);
        } catch (TransformerException e) {
            LOG.warn("Unable to get the raw message XML", e);
            return null;
        }
    }

    @Override
    @Transactional
    public String getUserMessageEnvelope(String messageId, MSHRole mshRole) {
        UserMessage userMessage = getUserMessageById(messageId, mshRole);

        RawEnvelopeDto rawEnvelopeDto = rawEnvelopeLogDao.findUserMessageEnvelopeById(userMessage.getEntityId());
        if (rawEnvelopeDto == null) {
            LOG.debug("User message envelope with entity id [{}] was not found.", userMessage.getEntityId());
            return null;
        }

        auditService.addMessageEnvelopesDownloadedAudit(messageId, ModificationType.USER_MESSAGE_ENVELOPE_DOWNLOADED);
        LOG.debug("Returning the user message envelope with id [{}]: [{}]", messageId, rawEnvelopeDto.getRawXmlMessage());
        return rawEnvelopeDto.getRawXmlMessage();
    }

    @Override
    @Transactional
    public String getSignalMessageEnvelope(String userMessageId, MSHRole mshRole) {
        RawEnvelopeDto rawEnvelopeDto = signalMessageRawEnvelopeDao.findSignalMessageByUserMessageId(userMessageId, mshRole);
        if (rawEnvelopeDto == null) {
            if (userMessageDao.findByMessageId(userMessageId, mshRole) == null) {
                throw new MessageNotFoundException(userMessageId);
            }
            LOG.debug("Signal message with corresponding user message id [{}] was not found.", userMessageId);
            return null;
        }

        auditService.addMessageEnvelopesDownloadedAudit(userMessageId, ModificationType.SIGNAL_MESSAGE_ENVELOPE_DOWNLOADED);
        if (LOG.isDebugEnabled()) {
            LOG.debug("Returning the signal message envelope with user message id [{}]: [{}]", userMessageId, soapUtil.getRawXmlForLogging(rawEnvelopeDto.getRawXmlMessage()));
        }
        return rawEnvelopeDto.getRawXmlMessage();
    }

    @Override
    @Transactional
    public Map<String, InputStream> getMessageEnvelopes(String messageId, MSHRole mshRole) {
        Map<String, InputStream> result = new HashMap<>();

        String userMessageEnvelope = getUserMessageEnvelope(messageId, mshRole);
        if (userMessageEnvelope != null) {
            try (InputStream userEnvelopeStream = new ByteArrayInputStream(userMessageEnvelope.getBytes())) {
                result.put("user_message_envelope.xml", userEnvelopeStream);
            } catch (IOException e) {
                LOG.debug("Error creating stream for the user message raw envelope with corresponding user message id [{}].", messageId);
            }
        }

        String signalEnvelope = getSignalMessageEnvelope(messageId, mshRole);
        if (signalEnvelope != null) {
            try (InputStream signalEnvelopeStream = new ByteArrayInputStream(signalEnvelope.getBytes())) {
                result.put("signal_message_envelope.xml", signalEnvelopeStream);
            } catch (IOException e) {
                LOG.debug("Error creating stream for the signal message raw envelope with corresponding user message id [{}].", messageId);
            }
        }

        return result;
    }

    protected UserMessage getUserMessageById(String messageId, MSHRole mshRole) throws MessageNotFoundException {
        UserMessage userMessage = userMessageDao.findByMessageId(messageId, mshRole);
        if (userMessage == null) {
            throw new MessageNotFoundException(messageId);
        }

        return userMessage;
    }

    protected boolean isNonRepudiationAuditDisabled() {
        return !domibusPropertyProvider.getBooleanProperty(DOMIBUS_NONREPUDIATION_AUDIT_ACTIVE);
    }
}
