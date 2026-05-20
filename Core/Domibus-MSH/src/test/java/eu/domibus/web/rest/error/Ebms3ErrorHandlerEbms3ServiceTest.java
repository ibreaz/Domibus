package eu.domibus.web.rest.error;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.web.rest.ro.ErrorRO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import jakarta.validation.Path;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

/**
 * @author Ion Perpegel
 * @since 4.1
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class Ebms3ErrorHandlerEbms3ServiceTest {

    @InjectMocks
    ErrorHandlerService errorHandlerService;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Test
    public void testCreateResponseWithStatus() {
        HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
        String errorMessage = "Mock error occurred";
        Exception ex = new Exception(errorMessage);
        when(domibusPropertyProvider.getBooleanProperty("domibus.exceptions.rest.enable")).thenReturn(true);

        ResponseEntity<ErrorRO> result = errorHandlerService.createResponse(ex, status);

        assertEquals(status, result.getStatusCode());
        assertEquals("close", Objects.requireNonNull(result.getHeaders().get(HttpHeaders.CONNECTION)).get(0));
        assertEquals(errorMessage, Objects.requireNonNull(result.getBody()).getMessage());
    }

    @Test
    public void testCreateResponse() {
        String errorMessage = "Mock error occurred";
        Exception ex = new Exception(errorMessage);
        when(domibusPropertyProvider.getBooleanProperty("domibus.exceptions.rest.enable")).thenReturn(true);

        ResponseEntity<ErrorRO> result = errorHandlerService.createResponse(ex);

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, result.getStatusCode());
        assertEquals("close", Objects.requireNonNull(result.getHeaders().get(HttpHeaders.CONNECTION)).get(0));
        assertEquals(errorMessage, Objects.requireNonNull(result.getBody()).getMessage());
    }

    @Test
    public void getLast(@Mock Path propertyPath, @Mock Path.Node pn1, @Mock Path.Node pn2) {
        Iterator<Path.Node> it = Arrays.asList(pn1, pn2).iterator();
        when(propertyPath.iterator()).thenReturn(it);
        when(pn2.toString()).thenReturn("pn2_value");
        String res = errorHandlerService.getLast(propertyPath);
        assertEquals("pn2_value", res);
    }
}
