package eu.domibus.ext.delegate.services.property;


import eu.domibus.api.cluster.SignalService;
import eu.domibus.plugin.property.PluginPropertyChangeListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Arrays;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PluginPropertyChangeNotifierImplTest {

    @Mock
    private SignalService signalService;

    @InjectMocks
    PluginPropertyChangeNotifierImpl propertyChangeNotifier;

    @Mock
    PluginPropertyChangeListener changeListener;

    @Test
    public void signalPropertyValueChanged() {
        String domainCode = "domain1";
        String propertyName = "prop1";
        String propertyValue = "val";
        boolean broadcast = true;

        propertyChangeNotifier.pluginPropertyChangeListeners = Arrays.asList(
                changeListener
        );

        when(changeListener.handlesProperty(propertyName)).thenReturn(true);

        propertyChangeNotifier.signalPropertyValueChanged(domainCode, propertyName, propertyValue, broadcast);
        verify(changeListener).propertyValueChanged(domainCode, propertyName, propertyValue);
        verify(signalService).signalDomibusPropertyChange(domainCode, propertyName, propertyValue);
    }
}
