package eu.domibus.ext.delegate.services.error;

import eu.domibus.api.error.ErrorLogInfo;
import eu.domibus.api.error.ErrorLogInfoService;
import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.security.OutOfScopeMessageAccessException;
import eu.domibus.ext.delegate.mapper.ErrorLogExtMapper;
import eu.domibus.ext.domain.ErrorResultDTO;
import eu.domibus.ext.exceptions.AuthenticationExtException;
import eu.domibus.ext.exceptions.ErrorLogExtException;
import eu.domibus.ext.exceptions.OutOfScopeMessageAccessExtException;
import eu.domibus.ext.services.ErrorLogExtService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Delegate service for error log operations exposed to plugins.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
@Service
public class ErrorLogServiceDelegate implements ErrorLogExtService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(ErrorLogServiceDelegate.class);

    private final ErrorLogInfoService errorLogInfoService;
    private final ErrorLogExtMapper errorLogExtMapper;
    private final AuthUtils authUtils;
    private final UserMessageSecurityService userMessageSecurityService;

    public ErrorLogServiceDelegate(ErrorLogInfoService errorLogInfoService,
                                    ErrorLogExtMapper errorLogExtMapper,
                                    AuthUtils authUtils,
                                    UserMessageSecurityService userMessageSecurityService) {
        this.errorLogInfoService = errorLogInfoService;
        this.errorLogExtMapper = errorLogExtMapper;
        this.authUtils = authUtils;
        this.userMessageSecurityService = userMessageSecurityService;
    }

    @Override
    public List<ErrorResultDTO> getErrorsOfMessage(Long messageEntityId)
            throws AuthenticationExtException, ErrorLogExtException {
        try {
            LOG.debug("Getting errors for messageEntityId [{}]", messageEntityId);

            // Check authentication
            authUtils.checkHasAdminRoleOrUserRoleWithOriginalUser();
            checkMessageAuthorization(messageEntityId);

            // Get errors from core service - returns ErrorLogInfo
            List<ErrorLogInfo> errors = errorLogInfoService.getErrorsOfMessage(messageEntityId);

            // Convert to DTOs
            return errors.stream()
                    .map(errorLogExtMapper::errorLogInfoToErrorResultDTO)
                    .collect(Collectors.toList());
        } catch (RuntimeException e) {
            LOG.error("Error getting errors for messageEntityId [{}]", messageEntityId, e);
            throw new ErrorLogExtException("Error getting errors for message entity: " + messageEntityId, e);
        }
    }

    @Override
    public List<ErrorResultDTO> getAllErrorsOfMessage(Long messageEntityId)
            throws AuthenticationExtException, ErrorLogExtException {
        try {
            LOG.debug("Getting all errors for messageEntityId [{}]", messageEntityId);

            authUtils.checkHasAdminRoleOrUserRoleWithOriginalUser();
            checkMessageAuthorization(messageEntityId);

            List<ErrorLogInfo> errors = errorLogInfoService.getAllErrorsOfMessage(messageEntityId);

            return errors.stream()
                    .map(errorLogExtMapper::errorLogInfoToErrorResultDTO)
                    .collect(Collectors.toList());
        } catch (RuntimeException e) {
            LOG.error("Error getting all errors for messageEntityId [{}]", messageEntityId, e);
            throw new ErrorLogExtException("Error getting all errors for message entity: " + messageEntityId, e);
        }
    }

    @Override
    public Map<Long, List<ErrorResultDTO>> getErrorsForMessages(List<Long> messageEntityIds)
            throws AuthenticationExtException, ErrorLogExtException {
        try {
            LOG.debug("Getting errors for [{}] messages", messageEntityIds != null ? messageEntityIds.size() : 0);

            // Check authentication
            authUtils.checkHasAdminRoleOrUserRoleWithOriginalUser();

            if (CollectionUtils.isEmpty(messageEntityIds)) {
                return Map.of();
            }

            for (Long messageEntityId : messageEntityIds) {
                checkMessageAuthorization(messageEntityId);
            }

            // Get errors from core service - returns Map<Long, List<ErrorLogInfo>>
            Map<Long, List<ErrorLogInfo>> errorsMap = errorLogInfoService.getErrorsForMessages(messageEntityIds);

            // Convert to DTOs
            return errorsMap.entrySet().stream()
                    .collect(Collectors.toMap(
                            Map.Entry::getKey,
                            entry -> entry.getValue().stream()
                                    .map(errorLogExtMapper::errorLogInfoToErrorResultDTO)
                                    .collect(Collectors.toList())
                    ));
        } catch (RuntimeException e) {
            LOG.error("Error getting errors for messages", e);
            throw new ErrorLogExtException("Error getting errors for messages", e);
        }
    }

    private void checkMessageAuthorization(Long messageEntityId) {
        try {
            userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(messageEntityId);
        } catch (OutOfScopeMessageAccessException e) {
            throw new OutOfScopeMessageAccessExtException(e.getMessage(), e);
        }
    }

}
