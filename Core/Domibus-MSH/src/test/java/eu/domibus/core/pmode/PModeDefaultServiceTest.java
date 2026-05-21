package eu.domibus.core.pmode;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.pmode.PModeValidationException;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.MessageExchangeService;
import eu.domibus.core.message.pull.MpcService;
import eu.domibus.core.message.pull.PullMessageService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryLookupService;
import eu.domibus.core.pmode.validation.PModeValidationHelper;
import eu.domibus.messaging.XmlProcessingException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PModeDefaultServiceTest {

    @InjectMocks
    PModeDefaultService pModeDefaultService;

    @Mock
    private MpcService mpcService;
    @Mock
    private UserMessageService userMessageService;
    @Mock
    private PullMessageService pullMessageService;
    @Mock
    private PModeProvider pModeProvider;
    @Mock
    private PModeValidationHelper pModeValidationHelper;
    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    private DynamicDiscoveryLookupService dynamicDiscoveryLookupService;
    @Mock
    private MessageExchangeService messageExchangeService;


    @Test
    @Disabled("EDELIVERY-16641")
    public void testGetLegConfiguration(@Mock final UserMessage userMessage,
            @Mock final eu.domibus.common.model.configuration.LegConfiguration legConfigurationEntity) throws Exception {
        final String legName = "leg1";
        when(pModeProvider.getLegConfigurationByName(legName)).thenReturn(legConfigurationEntity);

        pModeDefaultService.getLegConfiguration(legName);
        verify(pModeDefaultService).convert(legConfigurationEntity);
    }

    @Test
    public void testUploadPModesXmlProcessingWithErrorException() throws XmlProcessingException {
        // Given
        byte[] file = new byte[]{1, 0, 1};
        XmlProcessingException xmlProcessingException = new XmlProcessingException("UnitTest1");
        xmlProcessingException.getErrors().add("error1");
        when(pModeProvider.updatePModes(any(byte[].class), anyString())).thenThrow(xmlProcessingException);
        when(pModeValidationHelper.getPModeValidationException(xmlProcessingException, "Failed to upload the PMode file due to: ")).thenThrow(new PModeValidationException("Failed to upload the PMode file due to: ", null));

        // When
        try {
            pModeDefaultService.updatePModeFile(file, "description");
            Assertions.fail();
        } catch (PModeValidationException ex) {
            Assertions.assertEquals("[DOM_003]:Failed to upload the PMode file due to: ", ex.getMessage());
        }

    }
}
