package eu.domibus.core.message.validation;

import eu.domibus.core.spi.validation.UserMessageValidatorSpiException;
import eu.domibus.core.spi.validation.UserMessageValidatorSpi;
import eu.domibus.ext.domain.PartInfoDTO;
import eu.domibus.ext.domain.UserMessageDTO;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.io.IOUtils;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

public class UserMessageValidatorSpiMock implements UserMessageValidatorSpi {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(UserMessageValidatorSpiMock.class);
    private final AtomicInteger validateUserMessageInvocations = new AtomicInteger();
    private final AtomicInteger validateDraftUserMessageInvocations = new AtomicInteger();

    @Override
    public void validateUserMessage(UserMessageDTO userMessage) throws UserMessageValidatorSpiException {
        validateUserMessageInvocations.incrementAndGet();
        final Set<PartInfoDTO> partInfo = userMessage.getPayloadInfo().getPartInfo();

        for (PartInfoDTO partInfoDTO : partInfo) {
            try {
                LOG.debug("Consuming part info [{}]", partInfoDTO.getHref());
                //consume the data handler
                IOUtils.toByteArray(partInfoDTO.getPayloadDatahandler().getInputStream());
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }
    }

    @Override
    public void validateDraftUserMessage(UserMessageDTO userMessage) throws UserMessageValidatorSpiException {
        validateDraftUserMessageInvocations.incrementAndGet();
        final Set<PartInfoDTO> partInfo = userMessage.getPayloadInfo().getPartInfo();

        for (PartInfoDTO partInfoDTO : partInfo) {
            if (partInfoDTO.getPayloadDatahandler() == null) {
                LOG.debug("Draft payload [{}] has no content yet; validation accepts placeholder", partInfoDTO.getHref());
                continue;
            }
            try {
                LOG.debug("Consuming draft part info [{}]", partInfoDTO.getHref());
                IOUtils.toByteArray(partInfoDTO.getPayloadDatahandler().getInputStream());
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }
    }

    @Override
    public void validatePayload(InputStream payload, String mimeType) throws UserMessageValidatorSpiException {

    }

    public int getValidateUserMessageInvocations() {
        return validateUserMessageInvocations.get();
    }

    public int getValidateDraftUserMessageInvocations() {
        return validateDraftUserMessageInvocations.get();
    }

    public void resetCounters() {
        validateUserMessageInvocations.set(0);
        validateDraftUserMessageInvocations.set(0);
    }
}
