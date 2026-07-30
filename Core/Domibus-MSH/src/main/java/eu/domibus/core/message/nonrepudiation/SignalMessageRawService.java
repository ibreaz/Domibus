package eu.domibus.core.message.nonrepudiation;

import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.model.SignalMessage;
import eu.domibus.api.model.SignalMessageRaw;
import eu.domibus.core.message.signal.SignalMessageDao;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SignalMessageRawService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(SignalMessageRawService.class);

    protected SignalMessageDao signalMessageDao;

    protected SignalMessageRawEnvelopeDao signalMessageRawEnvelopeDao;

    public SignalMessageRawService(SignalMessageDao signalMessageDao, SignalMessageRawEnvelopeDao signalMessageRawEnvelopeDao) {
        this.signalMessageDao = signalMessageDao;
        this.signalMessageRawEnvelopeDao = signalMessageRawEnvelopeDao;
    }

    @Transactional
    public void saveSignalMessageRawService(String rawXml, Long signalMessageId) {
        saveSignalMessageRaw(rawXml, signalMessageId, false);
    }

    @Transactional(noRollbackFor = DataIntegrityViolationException.class)
    public void saveSignalMessageRawServiceWithNoRollback(String rawXml, Long signalMessageId) {
        saveSignalMessageRaw(rawXml, signalMessageId, true);
    }

    protected void saveSignalMessageRaw(String rawXml, Long signalMessageId, boolean noRollback) {
        LOG.debug("saveSignalMessageRawService: [{}]", signalMessageId);

        //findByReference does not verify if the signal message id is saved in the database; it just returns a proxy that is used for saving the SignalMessageRaw
        final SignalMessage signalMessage = signalMessageDao.findByReference(signalMessageId);
        if (signalMessage == null) {
            throw new DomibusCoreException("signal message not found for ID: [" + signalMessageId + "]");
        }

        LOG.debug("Creating SignalMessageRaw for signal with id [{}]", signalMessageId);
        SignalMessageRaw signalMessageRaw = new SignalMessageRaw();
        signalMessageRaw.setRawXML(rawXml);
        signalMessageRaw.setSignalMessage(signalMessage);

        if (noRollback) {
            // we use createNoRollback to avoid rolling back the entire transaction in case of a duplicate insert (e.g. retry)
            signalMessageRawEnvelopeDao.createNoRollback(signalMessageRaw);
        } else {
            signalMessageRawEnvelopeDao.create(signalMessageRaw);
        }
    }
}
