package eu.domibus.ext.rest.error;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.multitenancy.lock.DomibusSynchronizationException;
import eu.domibus.api.pki.DomibusCertificateException;
import eu.domibus.api.pmode.PModeValidationException;
import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.core.crypto.spi.CryptoSpiException;
import eu.domibus.ext.domain.ErrorDTO;
import eu.domibus.ext.exceptions.CryptoExtException;
import eu.domibus.ext.exceptions.DomibusErrorCode;
import eu.domibus.ext.exceptions.DomibusServiceExtException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.mockito.Mockito.*;

/**
 * @since 4.2
 * @author Catalin Enache
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ExtExceptionHelperTest {

    @InjectMocks
    ExtExceptionHelper extExceptionHelper;

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_handleExtException() {
        final DomibusCoreException domibusCoreException = new DomibusCoreException("core test exception");
        final DomibusServiceExtException extException = new DomibusServiceExtException(DomibusErrorCode.DOM_003, "ext core exception", domibusCoreException);

        //tested method
        extExceptionHelper.handleExtException(extException);
        HttpStatus httpStatusActual;
//        Assertions.assertEquals(HttpStatus.BAD_REQUEST, httpStatusActual);
        verify(extExceptionHelper).createResponseFromCoreException(any(Throwable.class), eq(httpStatusActual = any()));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_createResponse() {

        //tested method
        Throwable throwable = new Throwable();
        ResponseEntity<ErrorDTO> result = extExceptionHelper.createResponse(throwable);
        Assertions.assertNotNull(result.getBody());
        Assertions.assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, result.getStatusCode());
        boolean showErrorDetailsActual;
        verify(extExceptionHelper).createResponse(eq(throwable), eq(HttpStatus.INTERNAL_SERVER_ERROR), anyBoolean());
    }

    @Test
    public void test_getPModeValidationMessage() {
        ValidationIssue validationIssue = new ValidationIssue("test 123");
        List<ValidationIssue> validationIssueList = Collections.singletonList(validationIssue);
        PModeValidationException e = new PModeValidationException(validationIssueList);

        //tested method
        String errorMessage = extExceptionHelper.getPModeValidationMessage(e);
        Assertions.assertTrue(errorMessage.contains("test 123"));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_createResponseFromPModeValidationException() {
        final String errorMessage = "[DOM_003]:PMode validation failed. Validation issues: Initiator party [blue_gw2] of process [tc1Process] not found in business process parties";
        PModeValidationException e = new PModeValidationException(new ArrayList<>());
        when(extExceptionHelper.getPModeValidationMessage(e)).thenReturn(errorMessage);

        extExceptionHelper.createResponseFromPModeValidationException(e);
        String errorMessageActual;
//        Assertions.assertEquals(errorMessage, errorMessageActual);
        verify(extExceptionHelper).createResponse(errorMessageActual = any(), ExtExceptionHelper.HTTP_STATUS_INVALID_REQUEST);
    }

    @Test
    public void identifyExtErrorCodeFromCoreErrorCode() {
        Assertions.assertEquals(DomibusErrorCode.DOM_009, extExceptionHelper.identifyExtErrorCodeFromCoreErrorCode(DomibusCoreErrorCode.DOM_009));
        Assertions.assertEquals(DomibusErrorCode.DOM_002, extExceptionHelper.identifyExtErrorCodeFromCoreErrorCode(DomibusCoreErrorCode.DOM_002));
    }

    @Test
    public void test_HandlingDomibusCertificateException1Level(){
        final String errorMessage = "Duplicate Issuer and Serial Number found for certificates: dupissuersn2_new, dupissuersn2.";
        DomibusCertificateException domibusCertificateException = new DomibusCertificateException(errorMessage);
        CryptoExtException cryptoExtException = new CryptoExtException(domibusCertificateException);

        ResponseEntity<ErrorDTO> errorDTOResponseEntity = extExceptionHelper.handleExtException(cryptoExtException);
        Assertions.assertEquals(HttpStatus.BAD_REQUEST, errorDTOResponseEntity.getStatusCode());
        Assertions.assertNotNull(errorDTOResponseEntity.getBody());
        Assertions.assertEquals("[DOM_005]:" + errorMessage, errorDTOResponseEntity.getBody().getMessage());
    }

    @Test
    public void test_HandlingDomibusCertificateExceptionNested(){
        final String errorMessage = "Duplicate Issuer and Serial Number found for certificates: dupissuersn2_new, dupissuersn2.";
        DomibusCertificateException domibusCertificateException = new DomibusCertificateException(errorMessage);
        DomibusSynchronizationException domibusSynchronizationException = new DomibusSynchronizationException(domibusCertificateException);
        CryptoSpiException cryptoSpiException = new CryptoSpiException(domibusSynchronizationException);
        CryptoExtException cryptoExtException = new CryptoExtException(cryptoSpiException);

        ResponseEntity<ErrorDTO> errorDTOResponseEntity = extExceptionHelper.handleExtException(cryptoExtException);
        Assertions.assertEquals(HttpStatus.BAD_REQUEST, errorDTOResponseEntity.getStatusCode());
        Assertions.assertNotNull(errorDTOResponseEntity.getBody());
        Assertions.assertEquals("[DOM_005]:" + errorMessage, errorDTOResponseEntity.getBody().getMessage());
    }
}
