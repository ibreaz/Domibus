package eu.domibus.core.property.listeners;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.web.multipart.commons.CommonsMultipartResolver;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_FILE_UPLOAD_MAX_SIZE;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * @author Ion Perpegel
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class FileUploadMaxSizeChangeListenerTest {

    @Mock
    protected CommonsMultipartResolver multipartResolver;

    protected FileUploadMaxSizeChangeListener listener ;

    @BeforeEach
    public void setUp() {
        listener = new FileUploadMaxSizeChangeListener(multipartResolver);
    }

    @Test
    public void handlesProperty_true() {
        Assertions.assertTrue(listener.handlesProperty(DOMIBUS_FILE_UPLOAD_MAX_SIZE));
    }

    @Test
    public void handlesProperty_false() {
        Assertions.assertFalse(listener.handlesProperty("OTHER"));
    }

    @Test
    public void testPropertyValueChanged_domain() {
        listener.propertyValueChanged("default", DOMIBUS_FILE_UPLOAD_MAX_SIZE, "100");
        verify(multipartResolver, never()).setMaxUploadSize(100);
    }

    @Test
    public void testPropertyValueChanged_domainInvalid() {
        listener.propertyValueChanged("default", DOMIBUS_FILE_UPLOAD_MAX_SIZE, "invalid");
        verify(multipartResolver, never()).setMaxUploadSize(100);
    }

    @Test
    public void testPropertyValueChanged() {
        listener.propertyValueChanged(null, DOMIBUS_FILE_UPLOAD_MAX_SIZE, "100");
        verify(multipartResolver).setMaxUploadSize(100);
    }

    @Test
    void testInvalidPropertyValueChanged() {
        Assertions.assertThrows(IllegalArgumentException. class,
        () -> listener.propertyValueChanged(null, DOMIBUS_FILE_UPLOAD_MAX_SIZE, "invalid"));
    }
}
