package eu.domibus.core.ebms3.sender.interceptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.apache.cxf.message.Message;
import org.apache.cxf.message.MessageImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * @author Catalin Enache
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class HttpHeaderOutInterceptorTest {

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    private ObjectMapper domibusJsonMapper;

    @InjectMocks
    HttpHeaderInInterceptor httpHeaderInInterceptor;

    @Test
    public void test_handleMessage_UserAgentPresentApache() {

        Map<String, List<String>> headers = new HashMap<>();
        headers.put("user-agent", Collections.singletonList("Apache-CXF/3.2"));
        headers.put("cache-control", Collections.singletonList("no-cache"));
        headers.put("connection", Collections.singletonList("keep-alive"));
        headers.put("content-type", Collections.singletonList("multipart/related; type=\"application/soap+xml\"; boundary=\"uuid:4f015876-24a6-48fe-88c7-23dc84886eca\"; start=\"<root.message@cxf.apache.org>\"; start-info=\"application/soap+xml\""));

        Message message = new MessageImpl();
        message.put(Message.PROTOCOL_HEADERS, headers);

        //tested method
        httpHeaderInInterceptor.handleMessage(message);

        Assertions.assertNull(headers.get("user-agent"));
        Assertions.assertNotNull(headers.get("cache-control"));
    }

    @Test
    public void test_handleMessage_UserAgentNotPresent() {
        Map<String, List<String>> headers = new HashMap<>();
        headers.put("accept", Collections.singletonList("*/*"));
        headers.put("connection", Collections.singletonList("keep-alive"));

        Message message = new MessageImpl();
        message.put(Message.PROTOCOL_HEADERS, headers);

        //tested method
        httpHeaderInInterceptor.handleMessage(message);

        Assertions.assertTrue(headers != null && headers.size() == 2);
        Assertions.assertNotNull(headers.get("connection"));

    }
}
