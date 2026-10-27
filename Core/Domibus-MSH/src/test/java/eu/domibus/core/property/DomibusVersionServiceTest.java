package eu.domibus.core.property;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Locale;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Federico Martini
 */
@ExtendWith(MockitoExtension.class)
public class DomibusVersionServiceTest {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusVersionServiceTest.class);

    @InjectMocks
    DomibusVersionService service;

    @Test
    public void testDisplayVersion() {
        DomibusVersionService service = Mockito.spy(new DomibusVersionService());
        ReflectionTestUtils.setField(service, "versionProps", getTestVersionProps());
        assertEquals("domibus-MSH", service.getArtifactName());
        assertNotEquals("", service.getBuiltTime());
        assertNotEquals("", service.getArtifactVersion());
        LOG.info(service.getDisplayVersion());
    }

    @Test
    public void testVersionNumber() {
        DomibusVersionService service = Mockito.spy(new DomibusVersionService());
        Properties versionProps = new Properties();
        versionProps.put("Artifact-Version", "4.1-RC1");
        ReflectionTestUtils.setField(service, "versionProps", versionProps);
        String version = service.getVersionNumber();
        assertEquals("4.1", version);

        versionProps.put("Artifact-Version", "4.0.2");
        String version2 = service.getVersionNumber();
        assertEquals("4.0.2", version2);
    }

    @Test
    public void testGetBuildDetails() {
        DomibusVersionService service = Mockito.spy(new DomibusVersionService());
        Mockito.doReturn("domibus-MSH").when(service).getArtifactName();
        String buildDetails = service.getBuildDetails();
        assertTrue(buildDetails.contains("domibus-MSH"));
    }

    @Test
    public void getBuiltTime() {
        DomibusVersionService service = Mockito.spy(new DomibusVersionService());
        Properties versionProps = new Properties();
        versionProps.put("Build-Time", "2021-02-18 09:47");
        ReflectionTestUtils.setField(service, "versionProps", versionProps);
        Locale.setDefault(Locale.ENGLISH);
        String time = service.getBuiltTime();
        assertEquals("2021-02-18 09:47|Coordinated Universal Time", time);
    }

    private Properties getTestVersionProps() {
        Properties props = new Properties();
        props.put("Artifact-Name", "domibus-MSH");
        props.put("Artifact-Version", "5.2.2");
        props.put("Build-Time", "2021-02-18 09:47");
        return props;
    }
}
