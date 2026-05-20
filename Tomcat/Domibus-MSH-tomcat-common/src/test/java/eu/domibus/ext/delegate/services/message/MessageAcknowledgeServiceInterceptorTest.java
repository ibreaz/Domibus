package eu.domibus.ext.delegate.services.message;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.util.AOPUtil;
import eu.domibus.ext.domain.MessageAcknowledgementDTO;
import eu.domibus.ext.exceptions.DomibusErrorCode;
import eu.domibus.ext.exceptions.MessageAcknowledgeExtException;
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

/**
 * @author Cosmin Baciu
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageAcknowledgeServiceInterceptorTest {

    @InjectMocks
    MessageAcknowledgeServiceInterceptor messageAcknowledgeServiceInterceptor;

    @Mock
    AOPUtil aopUtil;

    @Test
    public void testIntercept(@Mock final ProceedingJoinPoint joinPoint) throws Throwable {
        final MessageAcknowledgementDTO messageAcknowledgementDTO = new MessageAcknowledgementDTO();
        when(joinPoint.proceed()).thenReturn(messageAcknowledgementDTO);

        final Object targetResult = messageAcknowledgeServiceInterceptor.intercept(joinPoint);
        Assertions.assertEquals(messageAcknowledgementDTO, targetResult);
    }

    @Test
    public void testInterceptWhenExtExceptionIsRaised(@Mock final ProceedingJoinPoint joinPoint) throws Throwable {
        final MessageAcknowledgeExtException messageAcknowledgeException = new MessageAcknowledgeExtException(DomibusErrorCode.DOM_001, "test");
        when(joinPoint.proceed()).thenThrow(messageAcknowledgeException);

        try {
            messageAcknowledgeServiceInterceptor.intercept(joinPoint);
        } catch (MessageAcknowledgeExtException e) {
            //the thrown exception object must be the same as the original exception raised(no mapping is needed)
            Assertions.assertTrue(messageAcknowledgeException == e);
        }
    }

    @Test
    public void testInterceptWhenCoreExceptionIsRaised(@Mock final ProceedingJoinPoint joinPoint) throws Throwable {
        final eu.domibus.api.message.acknowledge.MessageAcknowledgeException messageAcknowledgeException = new eu.domibus.api.message.acknowledge.MessageAcknowledgeException(DomibusCoreErrorCode.DOM_001, "test");
        when(joinPoint.proceed()).thenThrow(messageAcknowledgeException);

        try {
            messageAcknowledgeServiceInterceptor.intercept(joinPoint);
        } catch (MessageAcknowledgeExtException e) {
            //the thrown exception object must be the same as the original exception raised(no mapping is needed)
            Assertions.assertTrue(e.getCause() == messageAcknowledgeException);
        }
    }
}
