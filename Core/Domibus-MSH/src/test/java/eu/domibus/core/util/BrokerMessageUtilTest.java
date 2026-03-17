package eu.domibus.core.util;

import eu.domibus.api.jms.BrokerMessage;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.messaging.MessageConstants;
import mockit.FullVerifications;
import mockit.Injectable;
import mockit.Tested;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.UUID;

/**
 * @author François Gautier
 * @since 5.0
 */
public class BrokerMessageUtilTest {

    public static final String DEFAULT = "default";

    @Tested
    protected BrokerMessageUtil brokerMessageUtil;

    @Injectable
    protected DomainContextProvider domainContextProvider;

    private BrokerMessage message;
    private String valueString;
    private Long valueLong;

    @BeforeEach
    public void setUp() {
        valueString = UUID.randomUUID().toString();
        valueLong = new Random().nextLong();
        message = new BrokerMessage();
        message.setProperty("Long", "" + valueLong);
        message.setProperty("NotALong", "");
        message.setProperty("String", valueString);
        message.setProperty(MessageConstants.DOMAIN, DEFAULT);
    }

    @Test
    public void getStringProperty() {
        String result = brokerMessageUtil.getStringPropertySafely(message, "String");
        Assertions.assertEquals(valueString, result);
    }

    @Test
    public void getStringProperty_notFound() {
        String result = brokerMessageUtil.getStringPropertySafely(message, "NotFound");
        Assertions.assertNull(result);
    }

    @Test
    public void getLongProperty() {
        Long result = brokerMessageUtil.getLongPropertySafely(message, "Long");
        Assertions.assertEquals(valueLong, result);
    }

    @Test
    public void getLongProperty_notFound() {
        Long result = brokerMessageUtil.getLongPropertySafely(message, "NotFound");
        Assertions.assertNull(result);
    }

    @Test
    public void getLongProperty_notALong() {
        Long result = brokerMessageUtil.getLongPropertySafely(message, "NotALong");
        Assertions.assertNull(result);
    }

    @Test
    public void setDomain() {
        brokerMessageUtil.setCurrentDomainFromMessage(message);

        new FullVerifications() {{
            domainContextProvider.setCurrentDomain(DEFAULT);
        }};
    }

    @Test
    public void setDomain_noDomain() {
        brokerMessageUtil.setCurrentDomainFromMessage(new BrokerMessage());

        new FullVerifications() {{
            domainContextProvider.clearCurrentDomain();
        }};
    }
}
