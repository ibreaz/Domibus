package eu.domibus.plugin.ws.property.listeners;

import eu.domibus.plugin.ws.logging.WSPluginLoggingEventSender;
import org.apache.cxf.ext.logging.LoggingFeature;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.verify;

/**
 * @author François Gautier
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class WSPluginLoggingApacheCXFChangeListenerTest {

    @Mock
    private LoggingFeature loggingFeature;

    @Mock
    private WSPluginLoggingEventSender loggingSender;

    protected WSPluginLoggingApacheCXFChangeListener listener;

    @BeforeEach
    public void setUp() {
        listener = new WSPluginLoggingApacheCXFChangeListener(loggingFeature, loggingSender);
    }

    @Test
    public void handlesProperty_true() {
        Assertions.assertTrue(listener.handlesProperty(DOMIBUS_LOGGING_METADATA_PRINT));
    }

    @Test
    public void handlesProperty_false() {
        Assertions.assertFalse(listener.handlesProperty("I hate pickles"));
    }

    @Test
    public void propertyValueChanged() {
        listener.propertyValueChanged("default", DOMIBUS_LOGGING_METADATA_PRINT, "true");
        listener.propertyValueChanged("default", DOMIBUS_LOGGING_CXF_LIMIT, "20000");
        listener.propertyValueChanged("default", DOMIBUS_LOGGING_PAYLOAD_PRINT, "false");
        verify(loggingSender).setPrintMetadata(true);
        verify(loggingFeature).setLimit(anyInt());
        verify(loggingSender).setPrintPayload(false);
    }

    /**
     * Should not happen because of property validation. But default behaviour: set false.
     */
    @Test
    public void propertyValueChanged_invalid() {
        listener.propertyValueChanged("default", DOMIBUS_LOGGING_METADATA_PRINT, "nope");
        verify(loggingSender).setPrintMetadata(false);
    }
}
