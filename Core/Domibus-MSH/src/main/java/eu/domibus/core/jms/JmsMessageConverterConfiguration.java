package eu.domibus.core.jms;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import eu.domibus.common.DomibusJMSConstants;
import eu.domibus.core.alerts.configuration.common.TrustedMappingJackson2MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jms.support.converter.MappingJackson2MessageConverter;

import static org.springframework.jms.support.converter.MessageType.TEXT;

/**
 * Class responsible for configuring the JMS message converter
 *
 * @author François Gautier
 * @since 5.2.2
 */
@Configuration
public class JmsMessageConverterConfiguration {

    @Bean(DomibusJMSConstants.JACKSON_2_MESSAGE_CONVERTER)
    public MappingJackson2MessageConverter jackson2MessageConverter() {
        final TrustedMappingJackson2MessageConverter mappingJackson2MessageConverter = new TrustedMappingJackson2MessageConverter();
        mappingJackson2MessageConverter.setTargetType(TEXT);
        mappingJackson2MessageConverter.setTypeIdPropertyName("_type");
        // Workaround for CVE-2026-41855: restrict deserialization from the _type header to the Domibus packages,
        // preventing the resolution of arbitrary classes from the classpath.
        mappingJackson2MessageConverter.setTrustedPackages("eu.domibus");
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        mappingJackson2MessageConverter.setObjectMapper(objectMapper);
        return mappingJackson2MessageConverter;
    }
}
