package eu.domibus.core.message;

import eu.domibus.api.message.UserMessageException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class UserMessagePriorityEbms3ServiceImplTest {

    @InjectMocks
    UserMessagePriorityServiceImpl userMessagePriorityService;

    @Mock
    protected DomainContextProvider domainContextProvider;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    private static final String USER_MESSAGE_SERVICE = "my service";
    private static final String USER_MESSAGE_ACTION = "my action";

    @Test
    @Disabled("EDELIVERY-16641")
    public void getPriority() {
        String rule1 = "rule1";
        String rule2 = "rule2";
        String priorityValueString = "3";
        Integer priorityValue = Integer.valueOf(priorityValueString);

        List<String> priorityRuleNames = Arrays.asList(rule1, rule2);

        when(domibusPropertyProvider.getNestedProperties(DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_PRIORITY)).thenReturn(priorityRuleNames);

        when(userMessagePriorityService.getPriorityValue(priorityRuleNames, USER_MESSAGE_SERVICE, USER_MESSAGE_ACTION)).thenReturn(priorityValueString);

        when(userMessagePriorityService.convertPriorityToInteger(priorityValueString)).thenReturn(priorityValue);

        userMessagePriorityService.getPriority(USER_MESSAGE_SERVICE, USER_MESSAGE_ACTION);
        verify(userMessagePriorityService).validatePriority(priorityValue);
    }

    @Test
    public void convertPriorityToInteger() {
        String priorityValueString = "3";
        Integer priorityValue = Integer.valueOf(priorityValueString);

        assertEquals(priorityValue, userMessagePriorityService.convertPriorityToInteger(priorityValueString));
    }

    @Test
    void validatePriorityWithHigherUnacceptedValue() {
        Assertions.assertThrows(UserMessageException.class,
                () -> userMessagePriorityService.validatePriority(10));
    }

    @Test
    void validatePriorityWithLowerUnacceptedValue() {
        Assertions.assertThrows(UserMessageException.class,
                () -> userMessagePriorityService.validatePriority(-1));
    }

    @Test
    public void validatePriority() {
        userMessagePriorityService.validatePriority(3);

        //no exception thrown
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getPriorityValue() {
        String rule1 = "rule1";
        String rule2 = "rule2";
        String priorityValueString = "3";

        List<String> priorityRuleNames = Arrays.asList(rule1, rule2);

        when(userMessagePriorityService.getMatchingPriority(rule2, USER_MESSAGE_SERVICE, USER_MESSAGE_SERVICE)).thenReturn(priorityValueString);

        assertEquals(priorityValueString, userMessagePriorityService.getPriorityValue(priorityRuleNames, USER_MESSAGE_SERVICE, USER_MESSAGE_SERVICE));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getMatchingPriority() {
        String rule1 = "rule1";
        String servicePropertyName = DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_PRIORITY + "." + DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_PRIORITY_SERVICE;
        String actionPropertyName = DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_PRIORITY + "." + DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_PRIORITY_ACTION;
        String priorityPropertyName = DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_PRIORITY + "." + DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_PRIORITY_VALUE;

        String priorityValue = "3";

        when(userMessagePriorityService.getConfiguredServiceForRule(rule1)).thenReturn(USER_MESSAGE_SERVICE);

        when(userMessagePriorityService.getConfiguredActionForRule(rule1)).thenReturn(USER_MESSAGE_ACTION);

        when(userMessagePriorityService.matchesServiceAndAction(USER_MESSAGE_SERVICE, USER_MESSAGE_ACTION, USER_MESSAGE_SERVICE, USER_MESSAGE_ACTION)).thenReturn(true);

        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(DomainService.DEFAULT_DOMAIN);

        when(userMessagePriorityService.getConfiguredPriorityForRule(DomainService.DEFAULT_DOMAIN, rule1)).thenReturn(priorityValue);

        assertEquals(priorityValue, userMessagePriorityService.getMatchingPriority(rule1, USER_MESSAGE_SERVICE, USER_MESSAGE_ACTION));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void matchesServiceAndActionWithBothValues() {
        String userMessageService = "message service";
        String userMessageAction = "message action";
        String servicePropertyValue = "service property value";
        String actionPropertyValue = "action property value";
        when(userMessagePriorityService.matchesService(userMessageService, servicePropertyValue)).thenReturn(true);
        when(userMessagePriorityService.matchesActionList(userMessageAction, actionPropertyValue)).thenReturn(true);

        assertEquals(true, userMessagePriorityService.matchesServiceAndAction(userMessageService, userMessageAction, servicePropertyValue, actionPropertyValue));
        verify(userMessagePriorityService).matchesService(userMessageService, servicePropertyValue);

        verify(userMessagePriorityService).matchesActionList(userMessageAction, actionPropertyValue);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void matchesServiceAndActionWithOnlyService() {
        String userMessageService = "message service";
        String userMessageAction = "message action";
        String servicePropertyValue = "service property value";
        when(userMessagePriorityService.matchesService(userMessageService, servicePropertyValue)).thenReturn(true);

        assertEquals(true, userMessagePriorityService.matchesServiceAndAction(userMessageService, userMessageAction, servicePropertyValue, null));
        verify(userMessagePriorityService).matchesService(userMessageService, servicePropertyValue);

        verify(userMessagePriorityService, never()).matchesActionList(userMessageAction, null);
    }

    @Test
    public void matchesService() {
        String userMessageService = "message service";
        String servicePropertyValue = userMessageService;

        assertTrue(userMessagePriorityService.matchesService(userMessageService, servicePropertyValue));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void matchesActionList() {
        String userMessageAction = "action1";
        String actionPropertyValue = "action1,action2";

        assertTrue(userMessagePriorityService.matchesActionList(userMessageAction, actionPropertyValue));
        verify(userMessagePriorityService).matchesAction(userMessageAction, "action1");
    }

    @Test
    public void matchesAction() {
        String userMessageAction = "action1";
        String actionPropertyValue = userMessageAction;

        assertTrue(userMessagePriorityService.matchesAction(userMessageAction, actionPropertyValue));
    }

    @Test
    public void getPriorityPropertyName() {
        String expected = "dispatcher.priority.medium.value";
        assertEquals(expected, userMessagePriorityService.getPriorityPropertyName("dispatcher.priority", "medium", DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_PRIORITY_VALUE));
    }


    @Test
    @Disabled("EDELIVERY-16641")
    public void getConfiguredRulesWithConcurrency(@Mock Domain domain,
            @Mock UserMessagePriorityConfiguration priorityConfiguration) {
        String rule1 = "rule1";
        List<String> priorityRuleNames = Arrays.asList(rule1);
        when(domibusPropertyProvider.getNestedProperties(domain, DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_PRIORITY)).thenReturn(priorityRuleNames);
        when(userMessagePriorityService.getPriorityConfiguration(domain, rule1)).thenReturn(priorityConfiguration);
        when(priorityConfiguration.getConcurrencyPropertyName()).thenReturn("domibus.dispatcher.priority.rule1.concurrency");
        when(domibusPropertyProvider.getProperty(domain, priorityConfiguration.getConcurrencyPropertyName())).thenReturn("1-6");

        List<UserMessagePriorityConfiguration> configuredRulesWithConcurrency = userMessagePriorityService.getConfiguredRulesWithConcurrency(domain);
        Assertions.assertEquals(1, configuredRulesWithConcurrency.size());
        Assertions.assertEquals(priorityConfiguration, configuredRulesWithConcurrency.iterator().next());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getPriorityConfiguration(@Mock Domain domain) {
        String priorityRuleName = "rule1";
        String priority = "3";
        String concurrency = "dispatcher.rule1";
        when(userMessagePriorityService.getConfiguredPriorityForRule(domain, priorityRuleName)).thenReturn(priority);
        when(userMessagePriorityService.getPriorityAsInteger(priority)).thenReturn(3);
        when(userMessagePriorityService.getConcurrencyPropertyName(priorityRuleName)).thenReturn(concurrency);

        UserMessagePriorityConfiguration priorityConfiguration = userMessagePriorityService.getPriorityConfiguration(domain, priorityRuleName);
        assertEquals(priorityRuleName, priorityConfiguration.getRuleName());
        assertEquals(Integer.valueOf(priority), priorityConfiguration.getPriority());
        assertEquals(concurrency, priorityConfiguration.getConcurrencyPropertyName());
    }

}
