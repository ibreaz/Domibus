package eu.domibus.ext.delegate.services.property;

import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.NotificationType;
import eu.domibus.ext.delegate.mapper.DomibusExtMapper;
import eu.domibus.ext.services.DomainContextExtService;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.util.CollectionUtils;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusPropertyServiceDelegateTest {

    @InjectMocks
    DomibusPropertyServiceDelegate domibusPropertyServiceDelegate;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected DomainService domainService;

    @Mock
    protected DomibusExtMapper domibusExtMapper;

    @Mock
    DomainContextExtService domainContextService;

    @Test
    public void getConfiguredNotifications() {
        String propertyName = "messages.notifications";
        List<NotificationType> expectedTypes = Arrays.asList(NotificationType.MESSAGE_RECEIVED, NotificationType.MESSAGE_SEND_SUCCESS);
        String propertyValue = StringUtils.join(expectedTypes.stream().map(Enum::toString).collect(Collectors.toList()), ",");
        when(domibusPropertyServiceDelegate.getProperty(propertyName)).thenReturn(propertyValue);

        List<NotificationType> configuredNotifications = domibusPropertyServiceDelegate.getConfiguredNotifications(propertyName);
        assertEquals(expectedTypes, configuredNotifications);
    }

    @Test
    public void getConfiguredNotificationsWithInvalidValues() {
        String propertyName = "messages.notifications";
        String propertyValue = "invalid notif type,,";
        when(domibusPropertyServiceDelegate.getProperty(propertyName)).thenReturn(propertyValue);

        List<NotificationType> configuredNotifications = domibusPropertyServiceDelegate.getConfiguredNotifications(propertyName);
        assertTrue(CollectionUtils.isEmpty(configuredNotifications));
    }

    @Test
    public void getNotificationType() {
        NotificationType notificationType = domibusPropertyServiceDelegate.getNotificationType(NotificationType.MESSAGE_RECEIVED.toString());
        assertEquals(NotificationType.MESSAGE_RECEIVED, notificationType);
    }

    @Test
    public void getNotificationTypeWithInvalidValue() {
        assertNull(domibusPropertyServiceDelegate.getNotificationType("invalid value"));
    }

}
