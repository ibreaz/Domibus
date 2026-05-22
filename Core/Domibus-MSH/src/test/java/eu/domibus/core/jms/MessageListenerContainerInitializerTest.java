package eu.domibus.core.jms;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.plugin.BackendConnectorService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.jms.multitenancy.DomainMessageListenerContainerFactory;
import eu.domibus.core.message.UserMessagePriorityConfiguration;
import eu.domibus.core.message.UserMessagePriorityService;
import eu.domibus.core.plugin.BackendConnectorProvider;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationContext;

import java.util.ArrayList;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_CONCURENCY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageListenerContainerInitializerTest {

    @Mock
    ApplicationContext applicationContext;

    @Mock
    protected DomainMessageListenerContainerFactory messageListenerContainerFactory;

    @Mock
    protected DomainService domainService;

    @Mock
    protected DomibusCoreMapper coreMapper;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected UserMessagePriorityService userMessagePriorityService;

    @Mock
    BackendConnectorService backendConnectorService;

    @Mock
    BackendConnectorProvider backendConnectorProvider;

    @InjectMocks
    MessageListenerContainerInitializer messageListenerContainerInitializer;

    @Test
    @Disabled("EDELIVERY-16641")
    public void createSendMessageListenerContainers(@Mock Domain domain,
            @Mock UserMessagePriorityConfiguration userMessagePriorityConfiguration) {
        List<UserMessagePriorityConfiguration> configuredPrioritiesWithConcurrency = new ArrayList<>();
        configuredPrioritiesWithConcurrency.add(userMessagePriorityConfiguration);

        Integer priority = 4;
        String selector = "my selector";
        String defaultSelector = "my default selector";
        String ruleName = "rule1";
        String concurrencyProperty = "dispatcher.rule";
        List<Integer> configuredPriorities = new ArrayList<>();
        configuredPriorities.add(priority);
        when(userMessagePriorityService.getConfiguredRulesWithConcurrency(domain)).thenReturn(configuredPrioritiesWithConcurrency);
        when(userMessagePriorityConfiguration.getPriority()).thenReturn(4);
        when(messageListenerContainerInitializer.getSelectorForPriority(priority)).thenReturn(selector);
        when(userMessagePriorityConfiguration.getRuleName()).thenReturn(ruleName);
        when(userMessagePriorityConfiguration.getConcurrencyPropertyName()).thenReturn(concurrencyProperty);
        when(messageListenerContainerInitializer.getPriorities(configuredPrioritiesWithConcurrency)).thenReturn(configuredPriorities);
        when(messageListenerContainerInitializer.getSelectorForDefaultDispatcher(configuredPriorities)).thenReturn(defaultSelector);

        messageListenerContainerInitializer.createSendMessageListenerContainers(domain);
        verify(messageListenerContainerInitializer).createMessageListenersWithPriority(domain, ruleName + "dispatcher", selector, concurrencyProperty);
        verify(messageListenerContainerInitializer).createMessageListenersWithPriority(domain, "dispatchContainer", defaultSelector, DOMIBUS_DISPATCHER_CONCURENCY);

        verify(messageListenerContainerInitializer).createMessageListenersWithPriority(any(Domain.class), anyString(), anyString(), anyString());
    }

    @Test
    public void getSelectorForPriority() {
        String selectorForPriority = messageListenerContainerInitializer.getSelectorForPriority(5);
        assertEquals("JMSPriority=5", selectorForPriority);
    }

    @Test
    public void getSelectorForDefaultDispatcher() {
        List<Integer> priorities = new ArrayList<>();
        priorities.add(1);
        priorities.add(3);

        String selectorForDefaultDispatcher = messageListenerContainerInitializer.getSelectorForDefaultDispatcher(priorities);
        assertEquals("(JMSPriority is null or (JMSPriority<>1 and JMSPriority<>3) )", selectorForDefaultDispatcher);
    }
}
