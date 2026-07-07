package eu.domibus.ext.delegate.services.message;

import eu.domibus.api.message.compression.DecompressionDataSource;
import eu.domibus.api.message.validation.PayloadValidationMode;
import eu.domibus.api.message.validation.UserMessageValidatorServiceDelegate;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.UserMessage;
import eu.domibus.core.spi.validation.UserMessageValidatorSpi;
import eu.domibus.ext.delegate.mapper.DomibusExtMapper;
import eu.domibus.ext.domain.PartInfoDTO;
import eu.domibus.ext.domain.PayloadInfoDTO;
import eu.domibus.ext.domain.PropertyDTO;
import eu.domibus.ext.domain.UserMessageDTO;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessageConstants;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import jakarta.activation.DataHandler;
import jakarta.xml.soap.SOAPMessage;
import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class UserMessageValidatorServiceDelegateImpl implements UserMessageValidatorServiceDelegate {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(UserMessageValidatorServiceDelegateImpl.class);

    protected UserMessageValidatorSpi userMessageValidatorSpi;
    protected DomibusExtMapper domibusExtMapper;

    public UserMessageValidatorServiceDelegateImpl(@Autowired(required = false) UserMessageValidatorSpi userMessageValidatorSpi,
                                                   DomibusExtMapper domibusExtMapper) {
        this.userMessageValidatorSpi = userMessageValidatorSpi;
        this.domibusExtMapper = domibusExtMapper;
    }

    @Override
    public void validateIncomingMessage(SOAPMessage request, UserMessage userMessage, List<PartInfo> partInfoList) {
        if (!isUserMessageValidatorActive()) {
            LOG.debug("Validation skipped: validator SPI is not active");
            return;
        }
        LOG.debug("Validating incoming user message");

        final UserMessageDTO userMessageDto = toUserMessageDTO(userMessage, partInfoList);
        userMessageValidatorSpi.validateIncomingUserMessage(request, userMessageDto);

        LOG.debug("Finished validating incoming user message");
    }

    @Override
    public void validate(UserMessage userMessage, List<PartInfo> partInfoList) {
        validate(userMessage, partInfoList, PayloadValidationMode.COMPLETE);
    }

    @Override
    public void validate(UserMessage userMessage, List<PartInfo> partInfoList, PayloadValidationMode validationMode) {
        if (!isUserMessageValidatorActive()) {
            LOG.debug("Validation skipped: validator SPI is not active");
            return;
        }

        PayloadValidationMode mode = validationMode != null ? validationMode : PayloadValidationMode.COMPLETE;
        LOG.debug("Validating user message in mode [{}]", mode);

        final UserMessageDTO userMessageDto = toUserMessageDTO(userMessage, partInfoList);
        if (mode == PayloadValidationMode.DRAFT) {
            userMessageValidatorSpi.validateDraftUserMessage(userMessageDto);
        } else {
            userMessageValidatorSpi.validateUserMessage(userMessageDto);
        }

        LOG.debug("Finished validating user message in mode [{}]", mode);
    }

    @Override
    public void validatePayload(InputStream payload, String mimeType) {
        if (!isUserMessageValidatorActive()) {
            LOG.debug("Validation skipped: validator SPI is not active");
            return;
        }
        LOG.debug("Validating payload");

        userMessageValidatorSpi.validatePayload(payload, mimeType);

        LOG.debug("Finished validating payload");
    }

    protected UserMessageDTO toUserMessageDTO(UserMessage userMessage, List<PartInfo> partInfoList) {
        final UserMessageDTO userMessageDto = domibusExtMapper.userMessageToUserMessageDTO(userMessage);
        userMessageDto.setPayloadInfo(toPayloadInfoDTO(partInfoList));
        return userMessageDto;
    }

    protected PayloadInfoDTO toPayloadInfoDTO(List<PartInfo> partInfoList) {
        PayloadInfoDTO payloadInfo = new PayloadInfoDTO();
        Set<PartInfoDTO> partInfoDTOs = new HashSet<>();

        if (partInfoList != null) {
            for (PartInfo partInfo : partInfoList) {
                final PartInfoDTO partInfoDTO = domibusExtMapper.partInfoToDto(partInfo);
                handleDecompression(partInfoDTO);
                partInfoDTOs.add(partInfoDTO);
            }
        }
        payloadInfo.setPartInfo(partInfoDTOs);
        return payloadInfo;
    }

    protected void handleDecompression(PartInfoDTO partInfo) {
        if (!isCompressed(partInfo)) {
            LOG.debug("PartInfo [{}] is not compressed", partInfo.getHref());
            return;
        }
        if (partInfo.getPayloadDatahandler() == null || partInfo.getPayloadDatahandler().getDataSource() == null) {
            LOG.debug("PartInfo [{}] is compressed but has no payload content available; skipping decompression", partInfo.getHref());
            return;
        }
        LOG.debug("Handling decompression for PartInfo [{}]", partInfo.getHref());

        DecompressionDataSource dataSource = new DecompressionDataSource(partInfo.getPayloadDatahandler().getDataSource(), partInfo.getMime());
        partInfo.setPayloadDatahandler(new DataHandler(dataSource));
    }

    protected boolean isCompressed(PartInfoDTO partInfo) {
        if (partInfo.getPartProperties() == null || partInfo.getPartProperties().getProperty() == null) {
            LOG.trace("PartInfo [{}] has no properties; skipping decompression", partInfo.getHref());
            return false;
        }

        for (final PropertyDTO property : partInfo.getPartProperties().getProperty()) {
            if (MessageConstants.COMPRESSION_PROPERTY_KEY.equalsIgnoreCase(property.getName())
                    && MessageConstants.COMPRESSION_PROPERTY_VALUE.equalsIgnoreCase(property.getValue())) {
                LOG.trace("PartInfo [{}] is compressed", partInfo.getHref());
                return true;
            }
        }
        LOG.trace("PartInfo [{}] is not compressed", partInfo.getHref());
        return false;
    }

    protected boolean isUserMessageValidatorActive() {
        return userMessageValidatorSpi != null;
    }
}
