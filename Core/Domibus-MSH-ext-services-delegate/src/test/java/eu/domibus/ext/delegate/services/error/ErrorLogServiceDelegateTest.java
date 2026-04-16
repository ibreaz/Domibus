package eu.domibus.ext.delegate.services.error;

import eu.domibus.api.error.ErrorLogInfo;
import eu.domibus.api.error.ErrorLogInfoService;
import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.ext.delegate.mapper.ErrorLogExtMapper;
import eu.domibus.ext.domain.ErrorResultDTO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ErrorLogServiceDelegateTest {

    @InjectMocks
    private ErrorLogServiceDelegate errorLogServiceDelegate;

    @Mock
    private ErrorLogInfoService errorLogInfoService;

    @Mock
    private ErrorLogExtMapper errorLogExtMapper;

    @Mock
    private AuthUtils authUtils;

    @Mock
    private UserMessageSecurityService userMessageSecurityService;

    @BeforeEach
    void setupMocks() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void getAllErrorsOfMessage_enforcesMessageAuthorizationBeforeQuery() {
        Long messageEntityId = 123L;
        ErrorLogInfo errorLogInfo = new ErrorLogInfo();
        ErrorResultDTO dto = new ErrorResultDTO();

        when(errorLogInfoService.getAllErrorsOfMessage(messageEntityId)).thenReturn(Collections.singletonList(errorLogInfo));
        when(errorLogExtMapper.errorLogInfoToErrorResultDTO(errorLogInfo)).thenReturn(dto);

        List<ErrorResultDTO> result = errorLogServiceDelegate.getAllErrorsOfMessage(messageEntityId);

        Assertions.assertEquals(1, result.size());
        verify(authUtils).checkHasAdminRoleOrUserRoleWithOriginalUser();
        verify(userMessageSecurityService).checkMessageAuthorizationWithUnsecureLoginAllowed(messageEntityId);
        verify(errorLogInfoService).getAllErrorsOfMessage(messageEntityId);
    }

    @Test
    void getErrorsForMessages_emptyInput_returnsEmptyWithoutAuthorizationChecks() {
        Map<Long, List<ErrorResultDTO>> result = errorLogServiceDelegate.getErrorsForMessages(Collections.emptyList());

        Assertions.assertTrue(result.isEmpty());
        verify(authUtils).checkHasAdminRoleOrUserRoleWithOriginalUser();
        verify(userMessageSecurityService, never()).checkMessageAuthorizationWithUnsecureLoginAllowed(anyLong());
        verify(errorLogInfoService, never()).getErrorsForMessages(Collections.emptyList());
    }

    @Test
    void getErrorsForMessages_enforcesAuthorizationForEachMessageBeforeQuery() {
        Long first = 101L;
        Long second = 202L;

        when(errorLogInfoService.getErrorsForMessages(List.of(first, second))).thenReturn(Map.of(first, Collections.emptyList(), second, Collections.emptyList()));

        Map<Long, List<ErrorResultDTO>> result = errorLogServiceDelegate.getErrorsForMessages(List.of(first, second));

        Assertions.assertEquals(2, result.size());
        verify(authUtils).checkHasAdminRoleOrUserRoleWithOriginalUser();
        verify(userMessageSecurityService).checkMessageAuthorizationWithUnsecureLoginAllowed(first);
        verify(userMessageSecurityService).checkMessageAuthorizationWithUnsecureLoginAllowed(second);
        verify(errorLogInfoService).getErrorsForMessages(List.of(first, second));
    }
}
