package eu.domibus.core.csv;

import com.fasterxml.jackson.core.JsonProcessingException;
import eu.domibus.api.csv.CsvException;
import eu.domibus.api.exceptions.RequestValidationException;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.routing.RoutingCriteria;
import eu.domibus.api.util.DomibusStringUtil;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.csv.serializer.*;
import eu.domibus.api.message.MessageLogInfo;
import eu.domibus.web.rest.ro.ErrorLogRO;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.hamcrest.CoreMatchers;
import org.hamcrest.core.Is;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.LongSupplier;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_UI_CSV_MAX_ROWS;
import static org.hamcrest.MatcherAssert.assertThat;

/**
 * @author Tiago Miguel
 * @since 4.0
 */

@ExtendWith(MockitoExtension.class)
public class CsvServiceImplTest {

    public static final LocalDateTime LOCAL_DATE_TIME = LocalDateTime.of(2020, 1, 1, 12, 59);

    private static final String MESSAGE_FILTER_HEADER = "Plugin,From,To,Action,Service,Persisted";


    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private DomibusStringUtil domibusStringUtil;

    @Mock
    private Field field;

    @InjectMocks
    private CsvServiceImpl csvServiceImpl;

    private void setCsvSerializer() {
        ReflectionTestUtils.setField(csvServiceImpl, "csvSerializers", Arrays.asList(
                new CsvSerializerDate(),
                new CsvSerializerErrorCode(),
                new CsvSerializerRoutingCriteria(),
                new CsvSerializerLocalDateTime(),
                new CsvSerializerMap(),
                new CsvSerializerNull()));
    }

    @BeforeEach
    void setUp() {
        // csvServiceImpl is injected by @InjectMocks
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getPageSizeForExport() {
        Mockito.when(csvServiceImpl.getMaxNumberRowsToExport()).thenReturn(1);
        int pageSizeForExport = csvServiceImpl.getPageSizeForExport();
        assertThat(pageSizeForExport, Is.is(2));
        Mockito.verify(csvServiceImpl).getMaxNumberRowsToExport();
    }

    @Test
    public void testExportToCsv_EmptyList() throws CsvException {
        // Given
        // When
        final String exportToCSV = csvServiceImpl.exportToCSV(new ArrayList<>(), null, null, null);

        // Then
        Assertions.assertTrue(exportToCSV.trim().isEmpty());
    }

    @Test
    public void testExportToCsv_NullList() throws CsvException {
        // Given
        // When
        final String exportToCSV = csvServiceImpl.exportToCSV(null, null, null, null);

        // Then
        Assertions.assertTrue(exportToCSV.trim().isEmpty());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testExportToCsv() throws CsvException {
        testExportCsvBySubtype(null);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testExportToCsvTest() throws CsvException {
        testExportCsvBySubtype(true);
    }

    private void testExportCsvBySubtype(Boolean testMessage) {
        Date date = new Date();
        List<MessageLogInfo> messageLogInfoList = getMessageList(date, testMessage);
        setCsvSerializer();
        List<Field> activeFields = new ArrayList<>();
        activeFields.add(field);
        Mockito.when(field.getName()).thenReturn("messageId");
        Mockito.when(csvServiceImpl.getExportedFields(messageLogInfoList, MessageLogInfo.class, null)).thenReturn(activeFields);
        Mockito.when(domibusStringUtil.unCamelCase("messageId")).thenReturn("Message Id");
        final String exportToCSV = csvServiceImpl.exportToCSV(messageLogInfoList, MessageLogInfo.class, null, null);
        Assertions.assertTrue(exportToCSV.contains("Message Id"));
        Assertions.assertFalse(exportToCSV.contains("messageId"));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testExportCsvWitTwoActiveFields() throws CsvException, NoSuchFieldException {
        Date date = new Date();
        List<MessageLogInfo> messageLogInfoList = getMessageList(date, true);
        setCsvSerializer();
        Field field1 = Mockito.mock(Field.class);
        Field field2 = Mockito.mock(Field.class);
        List<Field> activeFields = new ArrayList<>();
        activeFields.add(field1);
        activeFields.add(field2);
        Mockito.when(field1.getName()).thenReturn("messageId");
        Mockito.when(field2.getName()).thenReturn("conversationId");
        Mockito.when(csvServiceImpl.getExportedFields(messageLogInfoList, MessageLogInfo.class, null)).thenReturn(activeFields);
        Mockito.when(domibusStringUtil.unCamelCase("messageId")).thenReturn("Message Id");
        Mockito.when(domibusStringUtil.unCamelCase("conversationId")).thenReturn("Conversation Id");
        final String exportToCSV = csvServiceImpl.exportToCSV(messageLogInfoList, MessageLogInfo.class, null, null);
        Assertions.assertTrue(exportToCSV.contains("Message Id"));
        Assertions.assertTrue(exportToCSV.contains("Conversation Id"));
    }

    @Test
    public void testExportCsvWithMoreActiveFields() {
        Date date = new Date();
        List<MessageLogInfo> messageLogInfoList = getMessageList(date, true);
        setCsvSerializer();
        final String exportToCSV = csvServiceImpl.exportToCSV(messageLogInfoList, MessageLogInfo.class, null, null);
        Assertions.assertTrue(exportToCSV.contains("messageId"));
        Assertions.assertTrue(exportToCSV.contains("conversationId"));
        Assertions.assertTrue(exportToCSV.contains("USER_MESSAGE"));
    }

    private List<MessageLogInfo> getMessageList(Date date, Boolean testMessage) {
        List<MessageLogInfo> result = new ArrayList<>();
        MessageLogInfo messageLog = new MessageLogInfo(1L, "messageId", 1L, 1L, 1L,
                date, date, 1, 5, date, 1L,
                "conversationId", 1L, 1L, 1L, 1L, "originalSender", "finalRecipient",
            "refToMessageId", date, date, testMessage, false, false, true, 1L, 1L,
                "pluginType", 1L, date, date, date, date, ProcessingType.PUSH, "rsa", date);
        result.add(messageLog);
        return result;
    }


    @Test
    @Disabled("EDELIVERY-16641")
    void validateMaxRows() {
        Mockito.when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_UI_CSV_MAX_ROWS)).thenReturn(1000);
        Assertions.assertThrows(RequestValidationException.class, () -> csvServiceImpl.validateMaxRows(5000));
        Mockito.verify(domibusPropertyProvider).getIntegerProperty(DOMIBUS_UI_CSV_MAX_ROWS);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void validateMaxRows_ok() {
        Mockito.doNothing().when(csvServiceImpl).validateMaxRows(5000, null);
        csvServiceImpl.validateMaxRows(5000);
        Mockito.verify(csvServiceImpl).validateMaxRows(5000, null);
    }

    @Test
    public void testValidateMaxRowsWithCount() {
        long actualCount = 8000L;
        LongSupplier actualCountSupplier = () -> actualCount;
        Mockito.when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_UI_CSV_MAX_ROWS)).thenReturn(1000);
        csvServiceImpl.validateMaxRows(1000, actualCountSupplier);
        try {
            csvServiceImpl.validateMaxRows(5000, actualCountSupplier);
            Assertions.fail("RequestValidationException not thrown");
        } catch (RequestValidationException ex) {
            Assertions.assertTrue(ex.getMessage().contains(actualCount + ""), "Row count present in message");
        }
        Mockito.verify(domibusPropertyProvider, Mockito.atLeastOnce()).getIntegerProperty(DOMIBUS_UI_CSV_MAX_ROWS);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void serializeFieldValue_null() throws NoSuchFieldException, IllegalAccessException, JsonProcessingException {
        TestCsvFields o = new TestCsvFields();

        Field declaredField = TestCsvFields.class.getDeclaredField("nullField");

        String s = csvServiceImpl.serializeFieldValue(declaredField, o);

        Assertions.assertEquals("", s);
    }

    @Test
    public void serializeFieldValue_Map() throws NoSuchFieldException, IllegalAccessException, JsonProcessingException {
        TestCsvFields o = new TestCsvFields();
        HashMap<String, String> map = new HashMap<>();
        map.put("key1", "value1");
        map.put("key2", "value2");
        o.setMapField(map);
        Field declaredField = TestCsvFields.class.getDeclaredField("mapField");
        setCsvSerializer();
        String s = csvServiceImpl.serializeFieldValue(declaredField, o);
        Assertions.assertEquals("{\"key1\":\"value1\",\"key2\":\"value2\"}", s);
    }

    @Test
    public void serializeFieldValue_Date() throws NoSuchFieldException, IllegalAccessException, JsonProcessingException {
        TestCsvFields o = new TestCsvFields();
        o.setDateField(Date.from(LOCAL_DATE_TIME.atZone(ZoneOffset.UTC).toInstant()));
        Field declaredField = TestCsvFields.class.getDeclaredField("dateField");
        setCsvSerializer();
        String s = csvServiceImpl.serializeFieldValue(declaredField, o);
        Assertions.assertEquals("2020-01-01 12:59:00GMT+0000", s);
    }

    @Test
    public void serializeFieldValue_LocalDateTime() throws IllegalAccessException, NoSuchFieldException, JsonProcessingException {
        TestCsvFields o = new TestCsvFields();
        o.setLocalDateTimeField(LOCAL_DATE_TIME);
        Field declaredField = TestCsvFields.class.getDeclaredField("localDateTimeField");
        setCsvSerializer();
        String s = csvServiceImpl.serializeFieldValue(declaredField, o);
        Assertions.assertEquals("2020-01-01 12:59:00GMT+0000", s);
    }

    @Test
    public void serializeFieldValue_Objects() throws IllegalAccessException, NoSuchFieldException, JsonProcessingException {
        TestCsvFields o = new TestCsvFields();
        o.setStringField("TEST");
        Field declaredField = TestCsvFields.class.getDeclaredField("stringField");
        setCsvSerializer();
        String s = csvServiceImpl.serializeFieldValue(declaredField, o);
        Assertions.assertEquals("TEST", s);
    }

    @Test
    void createCSVContents() throws IllegalAccessException, NoSuchFieldException, JsonProcessingException {
        Object o = new Object();
        Field declaredField = TestCsvFields.class.getDeclaredField("stringField");
        CsvServiceImpl spyService = Mockito.spy(csvServiceImpl);
        Mockito.doThrow(new IllegalAccessException("TEST")).when(spyService).serializeFieldValue(declaredField, o);
        Assertions.assertThrows(CsvException.class,
                () -> ReflectionTestUtils.invokeMethod(spyService, "createCSVContents", Collections.singletonList(o), null, Collections.singletonList(declaredField)));
    }

    @Test
    public void getCsvFilename() {
        String test = csvServiceImpl.getCsvFilename("test", "");
        assertThat(test, CoreMatchers.containsString("test_datatable_"));
        assertThat(test, CoreMatchers.containsString(".csv"));
    }

    @Test
    public void getCsvFilename_domain() {
        String test = csvServiceImpl.getCsvFilename("test", "default");
        assertThat(test, CoreMatchers.containsString("default"));
        assertThat(test, CoreMatchers.containsString("test_datatable_"));
        assertThat(test, CoreMatchers.containsString(".csv"));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testExportToCsv_ErrorLog() throws CsvException {
        Date date = new Date();
        List<ErrorLogRO> errorLogROList = getErrorLogList(date);
        setCsvSerializer();
        Field mockField = Mockito.mock(Field.class);
        List<Field> activeFields = new ArrayList<>();
        activeFields.add(mockField);
        Mockito.when(mockField.getName()).thenReturn("errorSignalMessageId");
        Mockito.when(csvServiceImpl.getExportedFields(errorLogROList, ErrorLogRO.class, null)).thenReturn(activeFields);
        Mockito.when(domibusStringUtil.unCamelCase("errorSignalMessageId")).thenReturn("Error Signal Message Id");
        final String exportToCSV = csvServiceImpl.exportToCSV(errorLogROList, ErrorLogRO.class, null, null);
        Assertions.assertTrue(exportToCSV.contains("Error Signal Message Id"));
    }

    @Test
    public void testExportToCsv_messageFilterROL() throws CsvException {
        // Given
        List<MessageFilterCSV> messageFilterROList = new ArrayList<>();
        MessageFilterCSV messageFilterRO = new MessageFilterCSV();
        messageFilterRO.setPlugin("backendName");
        RoutingCriteria fromRoutingCriteria = new RoutingCriteria();
        fromRoutingCriteria.setName("from");
        fromRoutingCriteria.setExpression("from:from");
        fromRoutingCriteria.setEntityId("1");
        messageFilterRO.setPersisted(true);
        messageFilterRO.setFrom(fromRoutingCriteria);
        messageFilterROList.add(messageFilterRO);

        setCsvSerializer();

        // When
        final String exportToCSV = csvServiceImpl.exportToCSV(messageFilterROList, MessageFilterCSV.class, null, null);

        // Then
        assertThat(exportToCSV, CoreMatchers.containsString("backendName,from:from,,,,true"));
    }

    private List<ErrorLogRO> getErrorLogList(Date date) {
        List<ErrorLogRO> result = new ArrayList<>();
        ErrorLogRO errorLogRO = new ErrorLogRO();
        errorLogRO.setErrorCode(ErrorCode.EBMS_0001.getErrorCodeName());
        errorLogRO.setErrorDetail("errorDetail");
        errorLogRO.setErrorSignalMessageId("signalMessageId");
        errorLogRO.setMessageInErrorId("messageInErrorId");
        errorLogRO.setMshRole(MSHRole.RECEIVING);
        errorLogRO.setNotified(date);
        errorLogRO.setTimestamp(date);
        result.add(errorLogRO);
        return result;
    }

    static class TestCsvFields {
        public Object nullField = null;
        public String stringField = null;
        public Map<String, String> mapField = null;
        public Date dateField = null;
        public LocalDateTime localDateTimeField = null;

        public void setStringField(String stringField) {
            this.stringField = stringField;
        }

        public void setMapField(Map<String, String> mapField) {
            this.mapField = mapField;
        }

        public void setDateField(Date dateField) {
            this.dateField = dateField;
        }

        public void setLocalDateTimeField(LocalDateTime localDateTimeField) {
            this.localDateTimeField = localDateTimeField;
        }
    }
}
