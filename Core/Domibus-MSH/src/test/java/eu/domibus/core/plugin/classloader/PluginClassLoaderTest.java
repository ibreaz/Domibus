package eu.domibus.core.plugin.classloader;

import com.google.common.collect.Sets;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.File;
import java.io.FilenameFilter;
import java.net.URL;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Created by Cosmin Baciu on 6/15/2016.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PluginClassLoaderTest {

    @Mock
    File pluginsDir;

    @Test
    @Disabled("EDELIVERY-6896")
    public void testDiscoverPlugins() throws Exception {
        final File plugin1JarFile = new File("c:/plugin1.jar");
        final File plugin2JarFile = new File("c:/plugin2.jar");


        PluginClassLoader pluginClassLoader = new PluginClassLoader(Sets.newHashSet(pluginsDir), PluginClassLoaderTest.class.getClassLoader());
        URL[] urls = pluginClassLoader.getURLs();
        assertNotNull(urls);
        assertEquals(urls.length, 2);

        List<URL> discoveredPluginsURL = Arrays.asList(urls);
        discoveredPluginsURL.contains(plugin1JarFile.toURI().toURL());
        discoveredPluginsURL.contains(plugin2JarFile.toURI().toURL());
    }
}
