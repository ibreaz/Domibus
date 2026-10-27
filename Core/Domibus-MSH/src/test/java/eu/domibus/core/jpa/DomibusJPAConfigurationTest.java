package eu.domibus.core.jpa;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.net.URL;

import static eu.domibus.core.jpa.DomibusJPAConfiguration.CONFIG_DOMIBUS_ORM;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;

/**
 * @author François Gautier
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusJPAConfigurationTest {

    private DomibusJPAConfiguration domibusJPAConfiguration;

    @BeforeEach
    public void setUp() throws Exception {
        domibusJPAConfiguration = new DomibusJPAConfiguration();
    }

    @Test
    public void getRelativePath_null() {
        String relativePath = domibusJPAConfiguration.getRelativePath(null);
        assertNull(relativePath);
    }

    @Test
    public void getRelativePath_PathNull(@Mock Resource resource) throws IOException {
        when(resource.getURL()).thenReturn(new URL("file:///"));
        String relativePath = domibusJPAConfiguration.getRelativePath(resource);
        assertEquals("", relativePath);
    }

    @Test
    public void getRelativePath_Exception(@Mock Resource resource) throws IOException {
        when(resource.getURL()).thenThrow(new IOException("test"));
        String relativePath = domibusJPAConfiguration.getRelativePath(resource);
        assertNull(relativePath);
    }

    @Test
    public void getRelativePath_noJar(@Mock Resource resource) throws IOException {
        when(resource.getURL()).thenReturn(new URL("file:///some/file.xml"));
        String relativePath = domibusJPAConfiguration.getRelativePath(resource);
        assertEquals("", relativePath);
    }

    @Test
    public void getRelativePath_jar(@Mock Resource resource) throws IOException {
        String expected = CONFIG_DOMIBUS_ORM + "ehcache-default.xml";
        when(resource.getURL()).thenReturn(new URL("file:///path/" + CONFIG_DOMIBUS_ORM + "ehcache-default.xml"));
        String relativePath = domibusJPAConfiguration.getRelativePath(resource);
        assertEquals(expected, relativePath);
    }
}
