package eu.domibus.api.message.validation;

import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.UserMessage;

import jakarta.xml.soap.SOAPMessage;
import java.io.InputStream;
import java.util.List;

public interface UserMessageValidatorServiceDelegate {

    void validateIncomingMessage(SOAPMessage request, UserMessage userMessage, List<PartInfo> partInfoList);

    void validatePayload(InputStream payload, String mimeType);

    void validate(UserMessage userMessage, List<PartInfo> partInfoList);

    void validate(UserMessage userMessage, List<PartInfo> partInfoList, PayloadValidationMode validationMode);
}
