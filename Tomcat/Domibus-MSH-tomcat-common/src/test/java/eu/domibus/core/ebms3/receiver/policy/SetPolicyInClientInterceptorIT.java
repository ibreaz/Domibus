package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.test.common.SoapSampleUtil;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.cxf.binding.soap.SoapMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.w3c.dom.Element;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * @since 5.2.2
 * @author Cosmin Baciu
 */
public class SetPolicyInClientInterceptorIT extends AbstractTomcatTestIT {

    private static final String PULL_RESPONSE = "PullrequestResponse_1_message.xml";
    private static final String PUSH_RESPONSE = "validAS4Response.xml";

    @Autowired
    private SetPolicyInClientInterceptor interceptor;

    @Autowired
    private SoapSampleUtil soapSampleUtil;

    @AfterEach
    void clearRawMessageContext() {
        SetPolicyInClientInterceptor.RAW_MESSAGE_XML.remove();
    }

    @Test
    void saveRawMessageMessageContextIfPull_savesRawEnvelope_forPullResponse() throws Exception {
        String messageId = UUID.randomUUID() + "@domibus.eu";
        SoapMessage message = soapSampleUtil.createSoapMessage(PULL_RESPONSE, messageId);
        byte[] soapEnvelopeBytes = getSoapEnvelopeBytes(PULL_RESPONSE, messageId);

        Element soapEnvelope = interceptor.parseSoapEnvelope(message, soapEnvelopeBytes);

        interceptor.saveRawMessageMessageContextIfPull(soapEnvelope, soapEnvelopeBytes);

        assertEquals(new String(soapEnvelopeBytes, StandardCharsets.UTF_8),
                SetPolicyInClientInterceptor.RAW_MESSAGE_XML.get());
    }

    @Test
    void saveRawMessageMessageContextIfPull_doesNotSaveRawEnvelope_forPushResponse() throws Exception {
        String messageId = UUID.randomUUID() + "@domibus.eu";
        SoapMessage message = soapSampleUtil.createSoapMessage(PUSH_RESPONSE, messageId);
        byte[] soapEnvelopeBytes = getSoapEnvelopeBytes(PUSH_RESPONSE, messageId);
        SetPolicyInClientInterceptor.RAW_MESSAGE_XML.set("stale raw message");

        Element soapEnvelope = interceptor.parseSoapEnvelope(message, soapEnvelopeBytes);

        interceptor.saveRawMessageMessageContextIfPull(soapEnvelope, soapEnvelopeBytes);

        assertNull(SetPolicyInClientInterceptor.RAW_MESSAGE_XML.get());
    }

    private byte[] getSoapEnvelopeBytes(String filename, String messageId) throws IOException {
        ClassPathResource resource = new ClassPathResource("dataset/as4/" + filename);
        String soapEnvelope = IOUtils.toString(resource.getInputStream(), StandardCharsets.UTF_8);
        return StringUtils.replace(soapEnvelope, "MESSAGE_ID", messageId)
                .getBytes(StandardCharsets.UTF_8);
    }
}
