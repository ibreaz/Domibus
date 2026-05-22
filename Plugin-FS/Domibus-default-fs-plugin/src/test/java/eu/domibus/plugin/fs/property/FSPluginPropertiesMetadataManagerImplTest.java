package eu.domibus.plugin.fs.property;

import eu.domibus.ext.domain.DomibusPropertyMetadataDTO;
import eu.domibus.ext.services.DomibusConfigurationExtService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static eu.domibus.plugin.fs.property.FSPluginPropertiesMetadataManagerImpl.SEND_WORKER_INTERVAL;
import static eu.domibus.plugin.fs.property.FSPluginPropertiesMetadataManagerImpl.SENT_PURGE_WORKER_CRONEXPRESSION;

@ExtendWith(MockitoExtension.class) @MockitoSettings(strictness = Strictness.WARN)
public class FSPluginPropertiesMetadataManagerImplTest {

    @Mock
    protected DomibusConfigurationExtService domibusConfigurationExtService;

    @InjectMocks
    FSPluginPropertiesMetadataManagerImpl propertyMetadataManager;

    @Test
    public void getKnownProperties_nonExisting() {
        Map<String, DomibusPropertyMetadataDTO> props = propertyMetadataManager.getKnownProperties();
        DomibusPropertyMetadataDTO actual = props.get("non_existing");

        Assertions.assertNull(actual);
    }

    @Test
    public void getKnownProperties() {
        Map<String, DomibusPropertyMetadataDTO> props = propertyMetadataManager.getKnownProperties();
        DomibusPropertyMetadataDTO actual = props.get(SEND_WORKER_INTERVAL);

        Assertions.assertEquals(SEND_WORKER_INTERVAL, actual.getName());
        Assertions.assertTrue(actual.isDomain());
        Assertions.assertTrue(actual.isWithFallback());
    }

    @Test
    public void hasKnownProperty_nonExisting() {
        boolean actual = propertyMetadataManager.hasKnownProperty("non_existing");

        Assertions.assertFalse(actual);
    }

    @Test
    public void hasKnownProperty() {
        boolean actual = propertyMetadataManager.hasKnownProperty(SENT_PURGE_WORKER_CRONEXPRESSION);

        Assertions.assertTrue(actual);
    }

}
