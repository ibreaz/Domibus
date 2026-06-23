package eu.domibus.core.payload;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ID_VALIDATION_ACTIVE;

/**
 * @author idragusa
 * @since 5.1.11
 */
@Service
public class PayloadIdValidator {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PayloadIdValidator.class);

    public static final String BLACKLIST_CHARACTERS = "/\\";

    public static final String BLACKLIST_PATH_TRAVERSAL = "..";

    protected final DomibusPropertyProvider domibusPropertyProvider;

    public PayloadIdValidator(DomibusPropertyProvider domibusPropertyProvider) {
        this.domibusPropertyProvider = domibusPropertyProvider;
    }

    public void validatePayloadId(String payloadId, String messageId, MSHRole mshRole) throws EbMS3Exception {
        if (!domibusPropertyProvider.getBooleanProperty(DOMIBUS_PAYLOAD_ID_VALIDATION_ACTIVE)) {
            LOG.debug("Skipping payload id validation for payload id [{}].", payloadId);
            return;
        }
        if (StringUtils.isBlank(payloadId)) {
            LOG.debug("Payload id is empty, skipping validation.");
            return;
        }

        LOG.debug("Validating payload id [{}]", payloadId);
        if (StringUtils.containsAny(payloadId, BLACKLIST_CHARACTERS)) {
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0009)
                    .message("PayloadId [" + payloadId + "] contains unsafe characters (path separators)")
                    .refToMessageId(messageId)
                    .mshRole(mshRole)
                    .build();
        }
        if (StringUtils.contains(payloadId, BLACKLIST_PATH_TRAVERSAL)) {
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0009)
                    .message("PayloadId [" + payloadId + "] contains unsafe characters (..)")
                    .refToMessageId(messageId)
                    .mshRole(mshRole)
                    .build();
        }
    }
}