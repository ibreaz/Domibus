package eu.domibus.ext.rest.error;

import eu.domibus.ext.exceptions.DomibusServiceExtException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.verify;

/**
 * @author Catalin Enache
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ExtExceptionHandlerAdviceTest {

    @InjectMocks
    ExtExceptionHandlerAdvice extExceptionHandlerAdvice;

    @Mock
    ExtExceptionHelper extExceptionHelper;


    @Test
    public void test_handleException() {
        //tested method
        Exception e = new Exception();
        extExceptionHandlerAdvice.handleException(e);
        verify(extExceptionHelper).createResponse(e);
    }

    @Test
    public void test_handleDomibusServiceExtException() {

        DomibusServiceExtException e = new DomibusServiceExtException(null, null);
        extExceptionHandlerAdvice.handleDomibusServiceExtException(e);
        verify(extExceptionHelper).handleExtException(e);
    }

    @Test
    public void test_handleException_Generic() {

        Exception e = new Exception();
        extExceptionHandlerAdvice.handleException(e);
        verify(extExceptionHelper).createResponse(e);
    }
}
