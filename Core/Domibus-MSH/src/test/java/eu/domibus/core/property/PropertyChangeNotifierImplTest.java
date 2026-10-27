package eu.domibus.core.property;

import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.property.DomibusPropertyChangeListener;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.core.property.listeners.BlacklistChangeListener;
import eu.domibus.core.property.listeners.ConcurrencyChangeListener;
import eu.domibus.core.property.listeners.CronExpressionChangeListener;
import eu.domibus.plugin.property.PluginPropertyChangeListener;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-6896")
public class PropertyChangeNotifierImplTest {

    PropertyChangeNotifierImpl domibusPropertyChangeNotifier;

    @Mock
    SignalService signalService;

    @Mock
    BlacklistChangeListener blacklistChangeListener;

    @Mock
    ConcurrencyChangeListener concurrencyChangeListener;

    @Mock
    CronExpressionChangeListener cronExpressionChangeListener;

    @BeforeEach
    public void setUp() {
        // built explicitly: the constructor copies both lists with addAll, which mocked Lists cannot satisfy
        domibusPropertyChangeNotifier = new PropertyChangeNotifierImpl(new ArrayList<>(), new ArrayList<>(), signalService);
    }

    @Test
    public void signalPropertyValueChanged() {
        String domainCode = "domain1";
        String propertyName = "prop1";
        String propertyValue = "val";
        boolean broadcast = true;

        domibusPropertyChangeNotifier.allPropertyChangeListeners = Arrays.asList(
                blacklistChangeListener,
                concurrencyChangeListener,
                cronExpressionChangeListener
        );

        when(blacklistChangeListener.handlesProperty(propertyName)).thenReturn(false);

        when(concurrencyChangeListener.handlesProperty(propertyName)).thenReturn(true);

        when(cronExpressionChangeListener.handlesProperty(propertyName)).thenReturn(false);

        domibusPropertyChangeNotifier.signalPropertyValueChanged(domainCode, propertyName, propertyValue, broadcast);
        verify(concurrencyChangeListener).propertyValueChanged(domainCode, propertyName, propertyValue);
        verify(signalService).signalDomibusPropertyChange(domainCode, propertyName, propertyValue);
    }

    @Test
    void signalPropertyValueChanged_error() {
        String domainCode = "domain1";
        String propertyName = "prop1";
        String propertyValue = "val";
        boolean broadcast = true;

        domibusPropertyChangeNotifier.allPropertyChangeListeners = Arrays.asList(blacklistChangeListener);

        when(blacklistChangeListener.handlesProperty(propertyName)).thenReturn(true);
        // a failing listener aborts the notification before the cluster is signalled
        doThrow(new IllegalStateException("listener failed"))
                .when(blacklistChangeListener).propertyValueChanged(domainCode, propertyName, propertyValue);

        Assertions.assertThrows(DomibusPropertyException.class,
                () -> domibusPropertyChangeNotifier.signalPropertyValueChanged(domainCode, propertyName, propertyValue, broadcast));

        verify(signalService, never()).signalDomibusPropertyChange(domainCode, propertyName, propertyValue);
    }

    @Test
    void signalPropertyValueChanged_error2() {
        String domainCode = "domain1";
        String propertyName = "prop1";
        String propertyValue = "val";
        boolean broadcast = true;

        domibusPropertyChangeNotifier.allPropertyChangeListeners = Arrays.asList(blacklistChangeListener);

        when(blacklistChangeListener.handlesProperty(propertyName)).thenReturn(true);
        // a failing cluster broadcast is wrapped into a DomibusPropertyException
        doThrow(new IllegalStateException("broadcast failed"))
                .when(signalService).signalDomibusPropertyChange(domainCode, propertyName, propertyValue);

        Assertions.assertThrows(DomibusPropertyException.class,
                () -> domibusPropertyChangeNotifier.signalPropertyValueChanged(domainCode, propertyName, propertyValue, broadcast));

        verify(blacklistChangeListener).handlesProperty(propertyName);
    }
}
