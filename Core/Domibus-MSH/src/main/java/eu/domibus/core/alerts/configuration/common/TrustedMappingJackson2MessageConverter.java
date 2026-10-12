package eu.domibus.core.alerts.configuration.common;

import com.fasterxml.jackson.databind.JavaType;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.jms.support.converter.MappingJackson2MessageConverter;
import org.springframework.jms.support.converter.MessageConversionException;
import org.springframework.util.StringUtils;

import jakarta.jms.JMSException;
import jakarta.jms.Message;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * {@link MappingJackson2MessageConverter} extension that restricts the classes that can be resolved from the
 * {@code _type} JMS header to a configurable list of trusted packages.
 *
 * @author François Gautier
 * @since 5.1.11
 */
public class TrustedMappingJackson2MessageConverter extends MappingJackson2MessageConverter {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(TrustedMappingJackson2MessageConverter.class);

    private final Set<String> trustedPackages = new LinkedHashSet<>();

    private String typeIdFieldName = "_type";

    @Override
    public void setTypeIdPropertyName(String typeIdPropertyName) {
        super.setTypeIdPropertyName(typeIdPropertyName);
        this.typeIdFieldName = typeIdPropertyName;
    }

    public void setTrustedPackages(String... packages) {
        if (packages != null) {
            for (String aPackage : packages) {
                if (StringUtils.hasText(aPackage)) {
                    this.trustedPackages.add(aPackage.trim());
                }
            }
        }
    }

    @Override
    protected JavaType getJavaTypeForMessage(Message message) throws JMSException {
        if (!trustedPackages.isEmpty()) {
            final String typeId = message.getStringProperty(this.typeIdFieldName);
            assertTrusted(typeId);
        }
        return super.getJavaTypeForMessage(message);
    }

    private void assertTrusted(String typeId) {
        if (typeId == null) {
            // let the parent class raise the proper "missing type id" conversion error
            return;
        }
        for (String trustedPackage : trustedPackages) {
            if (typeId.equals(trustedPackage) || typeId.startsWith(trustedPackage + ".")) {
                LOG.trace("Type id [{}] is in the trusted package [{}]", typeId, trustedPackage);
                return;
            }
        }
        LOG.error("Refusing to deserialize JMS message: type id [{}] is not in the trusted packages {}", typeId, trustedPackages);
        throw new MessageConversionException("Cannot deserialize message: the type id [" + typeId + "] is not in the trusted packages " + trustedPackages);
    }
}
