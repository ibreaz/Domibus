package eu.domibus.core.message.validation;

import eu.domibus.api.message.validation.PayloadValidationMode;
import eu.domibus.api.message.validation.UserMessageValidatorServiceDelegate;
import eu.domibus.api.message.validation.UserMessageValidatorSpiService;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.UserMessage;
import org.springframework.stereotype.Service;

import jakarta.activation.DataHandler;
import jakarta.xml.soap.SOAPMessage;
import java.util.HashSet;
import java.util.List;

@Service
public class UserMessageValidatorSpiServiceImpl implements UserMessageValidatorSpiService {

    protected UserMessageValidatorServiceDelegate userMessageValidatorServiceDelegate;

    public UserMessageValidatorSpiServiceImpl(UserMessageValidatorServiceDelegate userMessageValidatorServiceDelegate) {
        this.userMessageValidatorServiceDelegate = userMessageValidatorServiceDelegate;
    }

    @Override
    public void validate(SOAPMessage request, UserMessage userMessage, List<PartInfo> partInfoList) {
        userMessageValidatorServiceDelegate.validateIncomingMessage(request, userMessage, partInfoList);
    }

    @Override
    public void validate(UserMessage userMessage, List<PartInfo> partInfoList) {
        validate(userMessage, partInfoList, PayloadValidationMode.COMPLETE);
    }

    @Override
    public void validate(UserMessage userMessage, List<PartInfo> partInfoList, PayloadValidationMode validationMode) {
        userMessageValidatorServiceDelegate.validate(userMessage, partInfoList, validationMode);
    }
}
