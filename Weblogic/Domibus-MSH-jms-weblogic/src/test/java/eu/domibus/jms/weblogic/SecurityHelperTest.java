package eu.domibus.jms.weblogic;

import org.junit.jupiter.api.BeforeEach;
import org.mockito.InjectMocks;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Created by Cosmin Baciu on 30-Sep-16.
 */
@ExtendWith(MockitoExtension.class)
public class SecurityHelperTest {

    @Spy
    SecurityHelper securityHelperMock;

    @BeforeEach
    public void clearSystemProperties() {
        System.clearProperty("weblogic.management.username");
        System.clearProperty("weblogic.management.password");
        System.clearProperty("weblogic.system.BootIdentityFile");
    }

    @Test
    public void testGetBootIdentityWithUserAndPasswordProvidedAsSystemVariables() {
        System.setProperty("weblogic.management.username", "myusername");
        System.setProperty("weblogic.management.password", "mypwd");
        final Map<String, String> bootIdentity = securityHelperMock.getBootIdentity();
        assertEquals("myusername", bootIdentity.get("username"));
        assertEquals("mypwd", bootIdentity.get("password"));
    }

    @Test
    public void testGetBootIdentityWithUserAndPasswordFromTheBootFile() throws Exception {
        java.net.URL resource = getClass().getClassLoader().getResource("jms/boot.properties");
        if (resource == null) {
            throw new IllegalStateException("Resource jms/boot.properties not found");
        }
        File bootPropertiesFile = new File(resource.toURI());
        final String bootPropertiesPath = bootPropertiesFile.getAbsolutePath();
        System.setProperty("weblogic.system.BootIdentityFile", bootPropertiesPath);
        Mockito.doReturn("{AES}myuser").when(securityHelperMock).decrypt("{AES}myuser");
        Mockito.doReturn("{AES}mypwd").when(securityHelperMock).decrypt("{AES}mypwd");
        // Use the mock for decrypt, but call real getBootIdentity
        Map<String, String> bootIdentity = securityHelperMock.getBootIdentity();
        assertEquals("{AES}myuser", bootIdentity.get("username"));
        assertEquals("{AES}mypwd", bootIdentity.get("password"));
    }
}
