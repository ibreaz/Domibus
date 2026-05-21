package eu.domibus.ext.delegate.services.usermessage;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.api.util.AOPUtil;
import eu.domibus.ext.domain.UserMessageDTO;
import eu.domibus.ext.exceptions.DomibusErrorCode;
import eu.domibus.ext.exceptions.UserMessageExtException;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class UserMessageServiceInterceptorTest {

    @InjectMocks
    UserMessageServiceInterceptor userMessageServiceInterceptor;

    @Mock
    UserMessageService userMessageService;

    @Mock
    AOPUtil aopUtil;

    @Test
    public void testIntercept(@Mock final ProceedingJoinPoint joinPoint) throws Throwable {
        // Given
        final UserMessageDTO userMessageDTO = new UserMessageDTO();
        when(joinPoint.proceed()).thenReturn(userMessageDTO);

        // When
        final Object interceptedResult = userMessageServiceInterceptor.intercept(joinPoint);

        // Then
        Assertions.assertEquals(userMessageDTO, interceptedResult);
    }

    @Test
    public void testInterceptWhenExtExceptionIsRaised(@Mock final ProceedingJoinPoint joinPoint) throws Throwable {
        // Given
        final UserMessageExtException userMessageExtException = new UserMessageExtException(DomibusErrorCode.DOM_001, "test");
        when(joinPoint.proceed()).thenThrow(userMessageExtException);

        // When
        try {
            userMessageServiceInterceptor.intercept(joinPoint);
        } catch (UserMessageExtException e) {
            // Then
            Assertions.assertTrue(userMessageExtException == e);
            return;
        }
        Assertions.fail();
    }

    @Test
    public void testInterceptWhenCoreExceptionIsRaised(@Mock final ProceedingJoinPoint joinPoint) throws Throwable {
        // Given
        final eu.domibus.api.message.UserMessageException userMessageException = new eu.domibus.api.message.UserMessageException(DomibusCoreErrorCode.DOM_001, "test");
        when(joinPoint.proceed()).thenThrow(userMessageException);

        // When
        try {
            userMessageServiceInterceptor.intercept(joinPoint);
        } catch (UserMessageExtException e) {
            Assertions.assertTrue(e.getCause() == userMessageException);
            return;
        }
        Assertions.fail();
    }
}
