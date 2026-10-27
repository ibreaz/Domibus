package eu.domibus.ext.delegate.mapper;

import eu.domibus.api.error.ErrorLogInfo;
import eu.domibus.common.ErrorResult;
import eu.domibus.ext.domain.ErrorResultDTO;
import org.springframework.stereotype.Component;

/**
 * Mapper for error log entities to DTOs.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
@Component
public class ErrorLogExtMapper {

    /**
     * Convert ErrorLogInfo (from API) to ErrorResultDTO (for plugins).
     */
    public ErrorResultDTO errorLogInfoToErrorResultDTO(ErrorLogInfo errorLogInfo) {
        if (errorLogInfo == null) {
            return null;
        }

        ErrorResultDTO dto = new ErrorResultDTO();
        dto.setEntityId(errorLogInfo.getEntityId());
        dto.setErrorSignalMessageId(errorLogInfo.getErrorSignalMessageId());
        dto.setMessageInErrorId(errorLogInfo.getMessageInErrorId());
        
        if (errorLogInfo.getMshRole() != null) {
            dto.setMshRole(eu.domibus.common.MSHRole.valueOf(errorLogInfo.getMshRole().name()));
        }
        
        dto.setErrorCode(errorLogInfo.getErrorCode());
        dto.setErrorDetail(errorLogInfo.getErrorDetail());
        dto.setTimestamp(errorLogInfo.getTimestamp());
        dto.setNotified(errorLogInfo.getNotified());

        return dto;
    }

    /**
     * Convert ErrorResult to ErrorResultDTO
     */
    public ErrorResultDTO errorResultToErrorResultDTO(ErrorResult errorResult) {
        if (errorResult == null) {
            return null;
        }

        ErrorResultDTO dto = new ErrorResultDTO();
        dto.setMessageInErrorId(errorResult.getMessageInErrorId());
        dto.setMshRole(errorResult.getMshRole());
        dto.setErrorCode(errorResult.getErrorCodeAsString());
        dto.setErrorDetail(errorResult.getErrorDetail());
        dto.setTimestamp(errorResult.getTimestamp());
        dto.setNotified(errorResult.getNotified());

        return dto;
    }
}
