package eu.domibus.web.rest;

import eu.domibus.api.jms.JmsMessage;


import eu.domibus.core.csv.CsvServiceImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.*;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Catalin Enache
 * @since 4.1.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class BaseResourceTest {

    @InjectMocks
    BaseResource baseResource;

    @Mock
    CsvServiceImpl csvServiceImpl;

    private static Map<String, String> jmsCustomColumns;

    @BeforeAll
    public static void setUp() {
        jmsCustomColumns = new HashMap<>();
        jmsCustomColumns.put("id".toUpperCase(), "ID");
        jmsCustomColumns.put("type".toUpperCase(), "JMS Type");
        jmsCustomColumns.put("Timestamp".toUpperCase(), "Time");
        jmsCustomColumns.put("CustomProperties".toUpperCase(), "Custom prop");
        jmsCustomColumns.put("Properties".toUpperCase(), "JMS prop");
    }


    private final static List<String> jmsExcludedColumns = Arrays.asList("PROPERTY_ORIGINAL_QUEUE", "jmsCorrelationId");

    @Test
    @Disabled("EDELIVERY-16641")
    public void testExportToCSV_JMS() {
        final List<JmsMessage> jmsMessageList = getJmsMessageList();

        final String moduleName = "test";

        when(baseResource.getCsvService()).thenReturn(csvServiceImpl);

        when(csvServiceImpl.getCsvFilename(moduleName, "")).thenReturn(moduleName);

        //tested method
        final ResponseEntity<String> responseEntity = baseResource.exportToCSV(jmsMessageList, JmsMessage.class,
                jmsCustomColumns, jmsExcludedColumns, moduleName);

        Assertions.assertNotNull(responseEntity);
        Assertions.assertEquals(HttpStatus.OK, responseEntity.getStatusCode());
        Assertions.assertEquals(MediaType.parseMediaType(CsvServiceImpl.APPLICATION_EXCEL_STR), responseEntity.getHeaders().getContentType());
        verify(csvServiceImpl).exportToCSV(jmsMessageList, JmsMessage.class,
                jmsCustomColumns, jmsExcludedColumns);
    }


    private List<JmsMessage> getJmsMessageList() {
        List<JmsMessage> result = new ArrayList<>();

        JmsMessage jmsMessage = new JmsMessage();
        jmsMessage.setId("ID:localhost-10762-1561728161168-6:48:4:1:1");
        Map<String, String> customProperties = new HashMap<>();
        customProperties.put("DOMAIN", "default");
        customProperties.put("dlqDeliveryFailureCause", "java.lang.Throwable: Delivery[1] exceeds redelivery policy limit:RedeliveryPolicy {destination = null, collisionAvoidanceFactor = 0.15, maximumRedeliveries = 0, maximumRedeliveryDelay = -1, initialRedeliveryDelay = 1000, useCollisionAvoidance = false, useExponentialBackOff = false, backOffMultiplier = 5.0, redeliveryDelay = 1000, preDispatchCheck = true}, cause:null");
        customProperties.put("originalExpiration","0");
        customProperties.put("originalQueue", "domibus.fsplugin.send.queue");
        customProperties.put("FILE_NAME", "/home/edelivery/domibus/fs_plugin_data/MAIN/OUT/test.txt");

        Map<String, String> jmsProperties = new HashMap<>();
        jmsProperties.put("JMSMessageID", " -> ID:localhost-10762-1561728161168-6:48:4:1:1");
        jmsProperties.put("JMSDestination", "queue://domibus.DLQ");
        jmsProperties.put("JMSDeliveryMode", "PERSISTENT");

        jmsMessage.setCustomProperties(customProperties);
        jmsMessage.setProperties(jmsProperties);

        result.add(jmsMessage);

        return result;
    }


}
