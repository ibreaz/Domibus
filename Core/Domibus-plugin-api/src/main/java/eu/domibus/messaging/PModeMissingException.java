
package eu.domibus.messaging;

import eu.domibus.common.ErrorCode;

/**
 * This exception indicates that no PMode configuration is present/loaded at all, so no message can be processed.
 * This is distinct from {@link PModeMismatchException}, which indicates a PMode is loaded but does not match
 * the submitted message's business context.
 *
 * @author Lucian Furca
 * @since 5.2
 */
public class PModeMissingException extends MessagingProcessingException {

    private String messageId;

    private String mshRole;

    public PModeMissingException(String message) {
        super(message);
        super.setEbms3ErrorCode(ErrorCode.EBMS_0010);
    }

    public PModeMissingException(String message, Throwable cause) {
        super(message, cause);
        super.setEbms3ErrorCode(ErrorCode.EBMS_0010);
    }

    public PModeMissingException(Throwable cause) {
        super(cause);
        super.setEbms3ErrorCode(ErrorCode.EBMS_0010);
    }

    public String getMessageId() {
        return messageId;
    }

    public void setRefToMessageId(String messageId) {
        this.messageId = messageId;
    }

    public String getMshRole() {
        return mshRole;
    }

    public void setMshRole(String mshRole) {
        this.mshRole = mshRole;
    }

    public ErrorCode.EbMS3ErrorCode getEbMS3ErrorCode() {
        return ErrorCode.EbMS3ErrorCode.EBMS_0010;
    }
}
