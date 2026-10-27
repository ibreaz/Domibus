package eu.domibus.core.property;

import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.ext.exceptions.DomibusPropertyExtException;
import eu.domibus.plugin.property.PluginPropertyChangeListener;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PluginPropertyChangeListenerAdapterTest {

    @InjectMocks
    PluginPropertyChangeListenerAdapter pluginPropertyChangeListenerAdapter;

    @Mock
    PluginPropertyChangeListener pluginPropertyChangeListener;

    @Test
    public void handlesProperty() {
        String propertyName = "domibus.property.name";
        Boolean handles = true;
        when(pluginPropertyChangeListener.handlesProperty(propertyName)).thenReturn(handles);

        boolean res = pluginPropertyChangeListenerAdapter.handlesProperty(propertyName);

        Assertions.assertEquals(handles, res);
    }

    @Test
    public void propertyValueChanged_error() {
        String domainCode = "domain1";
        String propertyName = "domibus.property.name";
        String propertyValue = "value";
        String errorMessage = "errorMessage";
        // the adapter wraps the plugin exception into a core DomibusPropertyException
        DomibusPropertyExtException cause = new DomibusPropertyExtException(errorMessage);
        doThrow(cause).when(pluginPropertyChangeListener).propertyValueChanged(domainCode, propertyName, propertyValue);

        DomibusPropertyException ex = Assertions.assertThrows(DomibusPropertyException.class,
                () -> pluginPropertyChangeListenerAdapter.propertyValueChanged(domainCode, propertyName, propertyValue));

        Assertions.assertEquals(cause, ex.getCause());
        Assertions.assertTrue(ex.getMessage().contains(errorMessage));
    }

    @Test
    public void propertyValueChanged_ok() {
        String domainCode = "domain1";
        String propertyName = "domibus.property.name";
        String propertyValue = "value";
        pluginPropertyChangeListenerAdapter.propertyValueChanged(domainCode, propertyName, propertyValue);
        verify(pluginPropertyChangeListener).propertyValueChanged(domainCode, propertyName, propertyValue);

    }
}
