package eu.domibus.core.spring;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.core.plugin.classloader.PluginClassLoader;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

import java.io.File;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

public class DomibusApplicationInitializerHelperTestIT extends AbstractTomcatTestIT {

    @Test
    public void onStartup() throws IOException {
        //we set the custom directory where the Domibus plugins lib and logback files will be copied from the abstract repository
        String javaTemp = DOMIBUS_CONFIG_LOCATION + "/temp";
        FileUtils.forceMkdir(new File(javaTemp));

        String originalTempDirectory = System.getProperty("java.io.tmpdir");
        ClassLoader originalClassLoader = Thread.currentThread().getContextClassLoader();
        try {
            System.setProperty("java.io.tmpdir", javaTemp);
            DomibusApplicationInitializerHelper helper = new DomibusApplicationInitializerHelper();
            AnnotationConfigWebApplicationContext context = helper.onStartup();
            try (PluginClassLoader plugins = assertInstanceOf(PluginClassLoader.class, context.getClassLoader()); context) {
                assertSame(plugins, Thread.currentThread().getContextClassLoader());
                assertSame(originalClassLoader, plugins.getParent());
            }
        } finally {
            Thread.currentThread().setContextClassLoader(originalClassLoader);
            if (originalTempDirectory == null) {
                System.clearProperty("java.io.tmpdir");
            } else {
                System.setProperty("java.io.tmpdir", originalTempDirectory);
            }
        }
    }
}
