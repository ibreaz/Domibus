package eu.domibus.core.jms;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import eu.domibus.common.DomibusJMSConstants;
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
        final MappingJackson2MessageConverter mappingJackson2MessageConverter = new MappingJackson2MessageConverter();
        mappingJackson2MessageConverter.setTargetType(TEXT);
        mappingJackson2MessageConverter.setTypeIdPropertyName("_type");
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        mappingJackson2MessageConverter.setObjectMapper(objectMapper);
        return mappingJackson2MessageConverter;
    }
}
