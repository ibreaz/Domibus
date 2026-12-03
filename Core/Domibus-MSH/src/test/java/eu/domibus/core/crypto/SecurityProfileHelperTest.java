package eu.domibus.core.crypto;

import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.security.SecurityProfileConfiguration;
import org.apache.wss4j.common.ConfigurationConstants;
import org.apache.wss4j.dom.handler.WSHandlerConstants;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class SecurityProfileHelperTest {

    @InjectMocks
    SecurityProfileHelper securityProfileHelper;

    @Test
    void returnsTrue_whenEncryptionPartsContainsSoap12BodyQName() {
        boolean enabled = securityProfileHelper.isSoapBodyEncryptionEnabled("x;y;{http://www.w3.org/2003/05/soap-envelope}Body;z");

        Assertions.assertTrue(enabled);
    }

    @Test
    void returnsFalse_whenEncryptionPartsDoesNotContainSoap12BodyQName() {
        boolean enabled = securityProfileHelper.isSoapBodyEncryptionEnabled("x;y;{urn:other}Body;{http://www.w3.org/2003/05/soap-envelope}Header");

        assertFalse(enabled);
    }

    @Test
    void returnsFalse_whenEncryptionPartsIsNull() {
        boolean enabled = securityProfileHelper.isSoapBodyEncryptionEnabled(null);

        assertFalse(enabled);
    }

    /**
     * WSS4J fails on a part it must sign and does not find. The SOAP body, the ebMS header and the attachments are parts
     * of every message, so they are given to WSS4J as parts it must sign. Any other configured SOAP header, such as the
     * Split and Join MessageFragment header, is given to WSS4J as a part to sign when the message carries it.
     */
    @Test
    void outgoingConfiguration_mustSignThePartsOfEveryMessageAndSignsTheOtherHeadersWhenTheMessageCarriesThem() {
        String body = "{Element}{http://www.w3.org/2003/05/soap-envelope}Body;";
        String messaging = "{Element}{http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/}Messaging;";
        String messageFragment = "{Element}{http://docs.oasis-open.org/ebxml-msg/ns/v3.0/mf/2010/04/}MessageFragment;";
        SecurityProfileHelper helper = new SecurityProfileHelper(null, Mockito.mock(MultiDomainCryptoService.class), null, null, new MessageSecurityPartsParser());
        SecurityProfileConfiguration configuration = new SecurityProfileConfiguration()
                .signatureEnabled(true)
                .signatureOutSignedParts("{}cid:Attachments;" + body + messaging + messageFragment);

        Map<String, Object> outgoingConfiguration = helper.getOutgoingSecurityConfigurationAsMap(configuration, false);

        Assertions.assertEquals("{}cid:Attachments;" + body + messaging, outgoingConfiguration.get(ConfigurationConstants.SIGNATURE_PARTS));
        Assertions.assertEquals(messageFragment, outgoingConfiguration.get(ConfigurationConstants.OPTIONAL_SIGNATURE_PARTS));
    }

    /**
     * A message accepted without WS-Security, such as an unsigned ebMS error, gets a configuration that makes WSS4J
     * require no security action, and nothing else.
     */
    @Test
    void incomingConfigurationForUnsecuredMessage_requiresNoSecurityAction() {
        Map<String, Object> configuration = securityProfileHelper.getIncomingSecurityConfigurationForUnsecuredMessageAsMap();

        Assertions.assertEquals(Collections.singletonMap(ConfigurationConstants.ACTION, WSHandlerConstants.NO_SECURITY), configuration);
    }
}
