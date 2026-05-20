package eu.domibus.web.rest;

import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.logging.LoggingEntry;
import eu.domibus.core.logging.LoggingException;
import eu.domibus.core.logging.LoggingService;
import eu.domibus.web.rest.error.ErrorHandlerService;
import eu.domibus.web.rest.ro.ErrorRO;
import eu.domibus.web.rest.ro.LoggingFilterRequestRO;
import eu.domibus.web.rest.ro.LoggingLevelRO;
import eu.domibus.web.rest.ro.LoggingLevelResultRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * JUnit for {@link LoggingResource}
 *
 * @author Catalin Enache
 * @since 4.1
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class LoggingResourceTest {

    @InjectMocks
    LoggingResource loggingResource;

    @Mock
    private DomibusCoreMapper coreMapper;

    @Mock
    private LoggingService loggingService;

    @Mock
    protected ErrorHandlerService errorHandlerService;

    @BeforeEach
    public void setUp() {
        loggingResource = new LoggingResource(coreMapper, loggingService, errorHandlerService);
    }


    @Test
    public void testGetLogLevel() {
        final String name = "eu.domibus";
        final boolean showClasses = false;
        List<LoggingEntry> loggingEntryList = new ArrayList<>();

        final List<LoggingLevelRO> loggingLevelROList = new ArrayList<>();
        LoggingLevelRO loggingLevelRO1 = new LoggingLevelRO();
        loggingLevelRO1.setLevel("INFO");
        loggingLevelRO1.setName("eu.domibus");
        loggingLevelROList.add(loggingLevelRO1);
        LoggingLevelRO loggingLevelRO2 = new LoggingLevelRO();
        loggingLevelRO2.setLevel("INFO");
        loggingLevelRO2.setName("eu.domibus.common");
        loggingLevelROList.add(loggingLevelRO2);
        LoggingLevelRO loggingLevelRO3 = new LoggingLevelRO();
        loggingLevelRO3.setLevel("INFO");
        loggingLevelRO3.setName("eu.domibus.common.model");
        loggingLevelROList.add(loggingLevelRO3);
        when(loggingService.getLoggingLevel(name, showClasses)).thenReturn(loggingEntryList);
        when(coreMapper.loggingEntryListToLoggingLevelROList(loggingEntryList)).thenReturn(loggingLevelROList);

        final ResponseEntity<LoggingLevelResultRO> result =
                loggingResource.getLogLevel(new LoggingFilterRequestRO() {
                    {
                        setLoggerName(name);
                        setShowClasses(showClasses);
                        setPageSize(2);
                        setAsc(false);
                    }
                });

        Assertions.assertNotNull(result.getBody());
        Assertions.assertNotNull(result.getBody().getLoggingEntries());
        List<LoggingLevelRO> loggingEntries = result.getBody().getLoggingEntries();
        Assertions.assertFalse(loggingEntries.isEmpty());
        Assertions.assertEquals(2, loggingEntries.size());
    }

    @Test
    public void testResetLogging() {

        //tested method
        loggingResource.resetLogging();
        verify(loggingService).resetLogging();

    }

    @Test
    public void testHandleLoggingException() {

        final LoggingException loggingException = new LoggingException("error while setting log level");

        when(errorHandlerService.createResponse(loggingException, HttpStatus.BAD_REQUEST)).thenReturn(new ResponseEntity<>(new ErrorRO("[DOM_001]:error while setting log level"), null, HttpStatus.BAD_REQUEST));

        //tested method
        final ResponseEntity<ErrorRO> result = loggingResource.handleLoggingException(loggingException);
        Assertions.assertNotNull(result);
        Assertions.assertNotNull(result.getBody());
        Assertions.assertEquals(loggingException.getMessage(), result.getBody().getMessage());
    }
}
