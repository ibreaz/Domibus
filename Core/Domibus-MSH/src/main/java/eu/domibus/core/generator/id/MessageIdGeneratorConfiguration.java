package eu.domibus.core.generator.id;

import com.fasterxml.uuid.EthernetAddress;
import com.fasterxml.uuid.Generators;
import com.fasterxml.uuid.NoArgGenerator;
import eu.domibus.api.crypto.SecurityProviderService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.security.SecureRandom;

/**
 * @author Cosmin Baciu
 * @since 4.1.2
 */
@Configuration
public class MessageIdGeneratorConfiguration {

    /** Uses configured randomness only for the multicast-address fallback when no interface is found. */
    @Bean("domibusUUIDGenerator")
    public NoArgGenerator createUUIDGenerator(SecurityProviderService securityProviderService) {
        EthernetAddress ethernetAddress = EthernetAddress.fromInterface();
        if (securityProviderService.isBouncyCastleSelectionForced() && ethernetAddress == null) {
            SecureRandom secureRandom = securityProviderService.newSecureRandom();
            ethernetAddress = EthernetAddress.constructMulticastAddress(secureRandom);
        }
        return Generators.timeBasedGenerator(ethernetAddress);
    }
}
