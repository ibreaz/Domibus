package eu.domibus.core.message.validation;

import eu.domibus.api.message.validation.PayloadValidationMode;
import eu.domibus.api.message.validation.UserMessageValidatorServiceDelegate;
import eu.domibus.api.message.validation.UserMessageValidatorSpiService;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.UserMessage;
import org.springframework.stereotype.Service;

import jakarta.xml.soap.SOAPMessage;
import java.util.List;

import eu.domibus.core.spi.DomibusMshSpiVersionProvider;
import eu.domibus.plugin.PluginApiVersionReader;

@Service
public class UserMessageValidatorSpiServiceImpl implements UserMessageValidatorSpiService, DomibusMshSpiVersionProvider {

    private final PluginApiVersionReader pluginApiVersionReader;
    protected UserMessageValidatorServiceDelegate userMessageValidatorServiceDelegate;

    public UserMessageValidatorSpiServiceImpl(UserMessageValidatorServiceDelegate userMessageValidatorServiceDelegate,
                                               PluginApiVersionReader pluginApiVersionReader) {
        this.userMessageValidatorServiceDelegate = userMessageValidatorServiceDelegate;
        this.pluginApiVersionReader = pluginApiVersionReader;
    }

    @Override
    public String getDomibusMshSpiVersion() {
        return pluginApiVersionReader.readVersion("domibus/versions/domibus-msh-spi-version.properties", "domibus.msh.spi.version");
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
