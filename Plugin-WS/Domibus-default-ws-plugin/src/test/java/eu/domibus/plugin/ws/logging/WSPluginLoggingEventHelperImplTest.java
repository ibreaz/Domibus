package eu.domibus.plugin.ws.logging;

import eu.domibus.plugin.ws.webservice.WebServiceOperation;
import org.apache.commons.lang3.StringUtils;
import org.apache.cxf.ext.logging.AbstractLoggingInterceptor;
import org.apache.cxf.ext.logging.event.EventType;
import org.apache.cxf.ext.logging.event.LogEvent;
import org.apache.cxf.helpers.IOUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class WSPluginLoggingEventHelperImplTest {
    private static final Logger LOG = LoggerFactory.getLogger(WSPluginLoggingEventHelperImplTest.class);


    private static void logInfo(String test, String methodName, long before) {
        LOG.info("Test {}, method {} has spent {} milliseconds",
                test, methodName, System.currentTimeMillis() - before);
    }

    @InjectMocks
    WSPluginLoggingEventHelperImpl wsPluginLoggingEventHelper;

    @Test
    public void test_stripPayload_SubmitMessage(final @Mock LogEvent logEvent) throws Exception {

        final String payload = readPayload("payload_SubmitMessage.xml");

        when(logEvent.getType()).thenReturn(EventType.REQ_IN);

        when(logEvent.getOperationName()).thenReturn(WebServiceOperation.SUBMIT_MESSAGE);

        when(logEvent.getPayload()).thenReturn(payload);

        //tested method
        long before = System.currentTimeMillis();
        wsPluginLoggingEventHelper.stripPayload(logEvent);
        logInfo("test_stripPayload_SubmitMessage", "stripPayload", before);
        final String actualPayload;
//        Assertions.assertNotNull(actualPayload);
//        Assertions.assertTrue(actualPayload.contains(AbstractLoggingInterceptor.CONTENT_SUPPRESSED));
//        verify(logEvent).setPayload(actualPayload = any());
    }

    @Test
    public void test_stripPayload_SubmitMessage_MultipleValues(final @Mock LogEvent logEvent) throws Exception {

        final String payload = readPayload("payload_SubmitMessage_MultiplePayloads.xml");

        when(logEvent.getType()).thenReturn(EventType.REQ_IN);

        when(logEvent.getOperationName()).thenReturn(WebServiceOperation.SUBMIT_MESSAGE);

        when(logEvent.isMultipartContent()).thenReturn(false);

        when(logEvent.getPayload()).thenReturn(payload);

        //tested method
        long before = System.currentTimeMillis();
        wsPluginLoggingEventHelper.stripPayload(logEvent);
        logInfo("test_stripPayload_SubmitMessage_MultipleValues", "stripPayload", before);
        final String actualPayload;
//        Assertions.assertNotNull(actualPayload);
//        Assertions.assertEquals(3, StringUtils.countMatches(actualPayload, AbstractLoggingInterceptor.CONTENT_SUPPRESSED));
//        verify(logEvent).setPayload(actualPayload = any());
    }

    @Test
    public void test_stripPayload_SubmitMessage_MTOM(final @Mock LogEvent logEvent) throws Exception {

        final String payload = readPayload("payload_SubmitMessage_MTOM_Attachments.xml");

        when(logEvent.getType()).thenReturn(EventType.REQ_IN);

        when(logEvent.getOperationName()).thenReturn(WebServiceOperation.SUBMIT_MESSAGE);

        when(logEvent.isMultipartContent()).thenReturn(true);

        when(logEvent.getPayload()).thenReturn(payload);

        when(logEvent.getContentType()).thenReturn("multipart/related; type=\"application/xop+xml\"; start=\"<rootpart@soapui.org>\"; start-info=\"application/soap+xml\"; action=\"\"; boundary=\"----=_Part_6_567004613.1582023394958\"");

        //tested method
        long before = System.currentTimeMillis();
        wsPluginLoggingEventHelper.stripPayload(logEvent);
        logInfo("test_stripPayload_SubmitMessage_MTOM", "stripPayload", before);
        final String actualPayload;
//        Assertions.assertNotNull(actualPayload);
//        Assertions.assertEquals(3, StringUtils.countMatches(actualPayload, AbstractLoggingInterceptor.CONTENT_SUPPRESSED));
//        verify(logEvent).setPayload(actualPayload = any());
    }

    @Test
    public void test_stripPayload_RetrieveMessage(final @Mock LogEvent logEvent) throws Exception {

        final String payload = readPayload("payload_RetrieveMessage.xml");

        when(logEvent.getType()).thenReturn(EventType.RESP_OUT);

        when(logEvent.getOperationName()).thenReturn(WebServiceOperation.RETRIEVE_MESSAGE);

        when(logEvent.getPayload()).thenReturn(payload);

        //tested method
        long before = System.currentTimeMillis();
        wsPluginLoggingEventHelper.stripPayload(logEvent);
        logInfo("test_stripPayload_RetrieveMessage", "stripPayload", before);
        final String actualPayload;
//        Assertions.assertNotNull(actualPayload);
//        Assertions.assertTrue(actualPayload.contains(AbstractLoggingInterceptor.CONTENT_SUPPRESSED));
//        verify(logEvent).setPayload(actualPayload = any());
    }

    @Test
    public void test_stripPayload_RetrieveMessage_2Attachments(final @Mock LogEvent logEvent) throws Exception {

        final String payload = readPayload("payload_RetrieveMessage_2Attachments.xml");

        when(logEvent.getType()).thenReturn(EventType.RESP_OUT);

        when(logEvent.getOperationName()).thenReturn(WebServiceOperation.RETRIEVE_MESSAGE);

        when(logEvent.isMultipartContent()).thenReturn(false);

        when(logEvent.getPayload()).thenReturn(payload);

        //tested method
        long before = System.currentTimeMillis();
        wsPluginLoggingEventHelper.stripPayload(logEvent);
        logInfo("test_stripPayload_RetrieveMessage_2Attachments", "stripPayload", before);
        final String actualPayload;
//        Assertions.assertNotNull(actualPayload);
//        Assertions.assertTrue(actualPayload.contains(AbstractLoggingInterceptor.CONTENT_SUPPRESSED));
//        verify(logEvent).setPayload(actualPayload = any());
    }

    @Test
    public void test_stripPayload_SubmitMessage_NoContent(final @Mock LogEvent logEvent) throws Exception {

        final String payload = readPayload("payload_SubmitMessage_no_content.xml");

        when(logEvent.getType()).thenReturn(EventType.REQ_IN);

        when(logEvent.getOperationName()).thenReturn(WebServiceOperation.SUBMIT_MESSAGE);

        when(logEvent.isMultipartContent()).thenReturn(false);

        when(logEvent.getPayload()).thenReturn(payload);

        //tested method
        long before = System.currentTimeMillis();
        wsPluginLoggingEventHelper.stripPayload(logEvent);
        logInfo("test_stripPayload_SubmitMessage_NoContent",
                "stripPayload", before);
        String actualPayload;
//        Assertions.assertEquals(payload, actualPayload);
//        verify(logEvent).setPayload(actualPayload = any());
    }

    @Test
    public void test_checkIfOperationIsAllowed_Submit(final @Mock LogEvent logEvent) {

        when(logEvent.getOperationName()).thenReturn(WebServiceOperation.SUBMIT_MESSAGE);

        when(logEvent.getType()).thenReturn(EventType.REQ_IN);

        Assertions.assertEquals(WSPluginLoggingEventHelperImpl.SUBMIT_REQUEST,
                wsPluginLoggingEventHelper.checkIfOperationIsAllowed(logEvent));
        ;
    }

    @Test
    public void test_checkIfOperationIsAllowed_Retrieve(final @Mock LogEvent logEvent) {

        when(logEvent.getOperationName()).thenReturn(WebServiceOperation.RETRIEVE_MESSAGE);

        when(logEvent.getType()).thenReturn(EventType.RESP_OUT);

        Assertions.assertEquals(WSPluginLoggingEventHelperImpl.RETRIEVE_MESSAGE_RESPONSE,
                wsPluginLoggingEventHelper.checkIfOperationIsAllowed(logEvent));
    }

    @Test
    public void test_stripHeaders(final @Mock LogEvent event) {
        Map<String, String> headers = new HashMap<>();
        headers.put(WSPluginLoggingEventHelperImpl.HEADERS_AUTHORIZATION, "Basic test 123");
        String HOST_KEY = "host";
        headers.put(HOST_KEY, "localhost:8080");
        String CONTENT_TYPE_KEY = "content-type";
        headers.put(CONTENT_TYPE_KEY, "application/soap+xml;charset=UTF-8");
        when(event.getHeaders()).thenReturn(headers);

        //tested method
        wsPluginLoggingEventHelper.stripHeaders(event);
        Assertions.assertNotNull(event.getHeaders());
        Assertions.assertNull(event.getHeaders().get(WSPluginLoggingEventHelperImpl.HEADERS_AUTHORIZATION));
        Assertions.assertNotNull(event.getHeaders().get(HOST_KEY));
        Assertions.assertNotNull(event.getHeaders().get(CONTENT_TYPE_KEY));
    }

    private String readPayload(final String payloadName) throws Exception {
        return IOUtils.toString(getClass().getClassLoader().getResourceAsStream(payloadName), "UTF-8");
    }

}
