package eu.domibus.core.property;

import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.ext.exceptions.DomibusPropertyExtException;
import eu.domibus.plugin.property.PluginPropertyChangeListener;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class PluginPropertyChangeListenerAdapterTest {

    @InjectMocks
    PluginPropertyChangeListenerAdapter pluginPropertyChangeListenerAdapter;

    @Mock
    PluginPropertyChangeListener pluginPropertyChangeListener;

    @Test
    public void handlesProperty(@Mock String propertyName) {
        Boolean handles = true;
        when(pluginPropertyChangeListener.handlesProperty(propertyName)).thenReturn(handles);

        boolean res = pluginPropertyChangeListenerAdapter.handlesProperty(propertyName);

        Assertions.assertEquals(handles, res);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void propertyValueChanged_error(@Mock String domainCode, @Mock String propertyName,
            @Mock String propertyValue) {
        String errorMessage = "errorMessage";
        DomibusCoreException cause = new DomibusCoreException("test");
        DomibusPropertyException exception = new DomibusPropertyException(errorMessage, cause);
//        when(pluginPropertyChangeListener.propertyValueChanged(domainCode, propertyName, propertyValue)).thenThrow(exception);

        try {
            pluginPropertyChangeListenerAdapter.propertyValueChanged(domainCode, propertyName, propertyValue);
            Assertions.fail();
        } catch (DomibusPropertyException ex) {
            Assertions.assertEquals(ex.getCause(), cause);
            Assertions.assertTrue(ex.getMessage().contains(errorMessage));
        }
    }

    @Test
    public void propertyValueChanged_ok(@Mock String domainCode, @Mock String propertyName, @Mock String propertyValue) {
        pluginPropertyChangeListenerAdapter.propertyValueChanged(domainCode, propertyName, propertyValue);
        verify(pluginPropertyChangeListener).propertyValueChanged(domainCode, propertyName, propertyValue);

    }
}
