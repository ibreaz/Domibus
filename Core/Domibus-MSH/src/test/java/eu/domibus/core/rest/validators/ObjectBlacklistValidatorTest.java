package eu.domibus.core.rest.validators;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.routing.RoutingCriteria;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.web.rest.ro.MessageFilterRO;
import eu.domibus.web.rest.ro.UserResponseRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Arrays;
import java.util.List;

import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ObjectBlacklistValidatorTest {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(ObjectBlacklistValidatorTest.class);

    @InjectMocks
    ObjectBlacklistValidator blacklistValidator;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Test
    public void testValid() {
        RoutingCriteria rt = new RoutingCriteria();
        rt.setName("name");
        rt.setExpression("expression");
        rt.setEntityId("2");

        MessageFilterRO ro = new MessageFilterRO();
        ro.setPersisted(false);
        ro.setEntityId("1");
        ro.setBackendName("jms");
        ro.setIndex(2);
        ro.setRoutingCriterias(Arrays.asList(rt, rt));
        when(domibusPropertyProvider.getProperty(FieldBlacklistValidator.BLACKLIST_PROPERTY)).thenReturn(";%'\\/");

        blacklistValidator.init();

        ValidationResult actualValid = blacklistValidator.validate(ro);

        Assertions.assertTrue(actualValid.isValid());
    }

    @Test()
    public void testInvalid() {
        RoutingCriteria rt = new RoutingCriteria();
        rt.setName("name");
        rt.setExpression("expression;");
        rt.setEntityId("2");

        MessageFilterRO ro = new MessageFilterRO();
        ro.setPersisted(false);
        ro.setEntityId("1");
        ro.setBackendName("jms");
        ro.setIndex(2);
        ro.setRoutingCriterias(Arrays.asList(rt, rt));
        when(domibusPropertyProvider.getProperty(FieldBlacklistValidator.BLACKLIST_PROPERTY)).thenReturn(";%'\\/");

        blacklistValidator.init();

        ValidationResult actualValid = blacklistValidator.validate(ro);

        Assertions.assertFalse(actualValid.isValid());
    }

    @Test()
    public void testInvalidMessageMultiple() throws InterruptedException {
        RoutingCriteria rt1 = new RoutingCriteria();
        rt1.setName("name1");
        rt1.setExpression("expression;");
        MessageFilterRO ro1 = new MessageFilterRO();
        ro1.setEntityId("1");
        ro1.setRoutingCriterias(Arrays.asList(rt1));

        RoutingCriteria rt2 = new RoutingCriteria();
        rt2.setName("name2%");
        rt2.setExpression("expression2");
        MessageFilterRO ro2 = new MessageFilterRO();
        ro2.setEntityId("2");
        ro2.setRoutingCriterias(Arrays.asList(rt2));
        when(domibusPropertyProvider.getProperty(FieldBlacklistValidator.BLACKLIST_PROPERTY)).thenReturn(";%'\\/");
        blacklistValidator.init();

        Thread t2 = new Thread(() -> {
            ValidationResult actualValid2 = blacklistValidator.validate(ro2);
            String mess2 = blacklistValidator.getErrorMessage();
            Assertions.assertEquals("Forbidden character detected in property routingCriterias[1]->name", mess2);
        });


        ValidationResult actualValid1 = blacklistValidator.validate(ro1);
        t2.start();
        try {
            Thread.currentThread().sleep(100);
        } catch (InterruptedException e) {
            LOG.debug("Interrupted exception in test", e);
        }

        String mess1 = blacklistValidator.getErrorMessage();
        Assertions.assertEquals("Forbidden character detected in property routingCriterias[1]->expression", mess1);
        t2.join();
    }

    @Test
    public void testUserDomainNameIsNotValidated() {
        UserResponseRO user1 = new UserResponseRO();
        user1.setDomainName("Default");
        UserResponseRO user2 = new UserResponseRO();
        user2.setDomainName("Red (test) & co");
        when(domibusPropertyProvider.getProperty(FieldBlacklistValidator.BLACKLIST_PROPERTY)).thenReturn("'\"(){}[];,+=%&*#<>/\\");
        blacklistValidator.init();

        Assertions.assertDoesNotThrow(() -> blacklistValidator.validateWithEmptyWhitelist(List.of(user1, user2)));
    }
}
