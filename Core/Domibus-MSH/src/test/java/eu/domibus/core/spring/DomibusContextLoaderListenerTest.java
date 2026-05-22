package eu.domibus.core.spring;

import ch.qos.logback.classic.LoggerContext;
import eu.domibus.core.plugin.classloader.PluginClassLoader;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.ILoggerFactory;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.ContextLoaderListener;
import org.springframework.web.context.WebApplicationContext;

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.util.HashSet;
import java.util.Set;

import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;

/**
 * @author François Gautier
 * @since 4.2
 * <p>
 * Methods
 * {@link DomibusContextLoaderListener#shutdownPluginClassLoader}
 * {@link DomibusContextLoaderListener#shutdownLogger}
 * are NOT tested separately because it's hard to partially mocked local method
 * AND super method {@link ContextLoaderListener#contextDestroyed}
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class DomibusContextLoaderListenerTest {

    DomibusContextLoaderListener domibusContextLoaderListener;

    MockedPluginClassLoader pluginClassLoader;

    @Mock
    WebApplicationContext context;

    @Mock
    LoggerContext loggerContext;

    @BeforeEach
    public void setUp() throws MalformedURLException {
//        try (MockedStatic mockStaticLoggerFactory = mockStatic(LoggerFactory.class)) {
//            mockStaticLoggerFactory.when(() -> LoggerFactory.getILoggerFactory()).thenAnswer(invocation -> loggerContext);
//            mockStaticLoggerFactory.when(() -> LoggerFactory.getProvider()).thenCallRealMethod();
//            mockStaticLoggerFactory.when(() -> LoggerFactory.getLogger(nullable(java.lang.Class.class))).thenCallRealMethod();
//            mockStaticLoggerFactory.when(() -> LoggerFactory.getLogger(nullable(java.lang.String.class))).thenCallRealMethod();
//            mockStaticLoggerFactory.when(() -> LoggerFactory.failedBinding(nullable(java.lang.Throwable.class))).thenCallRealMethod();
//            mockStaticLoggerFactory.when(() -> LoggerFactory.findPossibleStaticLoggerBinderPathSet()).thenCallRealMethod();
//            mockStaticLoggerFactory.when(() -> LoggerFactory.loadExplicitlySpecified(nullable(ClassLoader.class))).thenCallRealMethod();
//            mockStaticLoggerFactory.when(() -> LoggerFactory.reset()).thenCallRealMethod();
//            mockStaticLoggerFactory.when(() -> LoggerFactory.findServiceProviders()).thenCallRealMethod();
//            pluginClassLoader = new MockedPluginClassLoader(new HashSet<>(), null);
//            domibusContextLoaderListener = new DomibusContextLoaderListener(context, pluginClassLoader);
//        }
    }

    @Test
    public void contextDestroyed_ok(@Mock ServletContextEvent servletContextEvent,
            @Mock ContextLoaderListener contextLoaderListener,
            @Mock ServletContext servletContext) {

        when(servletContextEvent.getServletContext()).thenReturn(servletContext);

        domibusContextLoaderListener.contextDestroyed(servletContextEvent);

        Assertions.assertTrue(pluginClassLoader.isCloseBeingCalled());
        verify(loggerContext).stop();
    }

    @Test
    public void contextDestroyed_pluginClassLoaderNull() throws IOException {
        ReflectionTestUtils.setField(domibusContextLoaderListener, "pluginClassLoader", null);

        domibusContextLoaderListener.shutdownPluginClassLoader();

        Assertions.assertFalse(pluginClassLoader.isCloseBeingCalled());
        pluginClassLoader.close();
    }

    @Test
    @Disabled("EDELIVERY-6896 fails when run test class")
    public void contextDestroyed_exception(@Mock ServletContextEvent servletContextEvent,
            @Mock ContextLoaderListener contextLoaderListener,
            @Mock ServletContext servletContext) {
        pluginClassLoader.throwExceptionOnClose();
        when(servletContextEvent.getServletContext()).thenReturn(servletContext);

        domibusContextLoaderListener.contextDestroyed(servletContextEvent);

        Assertions.assertTrue(pluginClassLoader.isCloseBeingCalled());
        verify(loggerContext).stop();
    }

    /**
     * As JMockit cannot mock the class {@link ClassLoader}
     * see https://github.com/jmockit/jmockit1/blob/master/main/test/mockit/JREMockingTest.java
     * for unmockable classes from the JRE
     */
    static class MockedPluginClassLoader extends PluginClassLoader {
        boolean closeBeingCalled = false;
        boolean throwExceptionOnClose = false;

        public MockedPluginClassLoader(Set<File> files, ClassLoader parent) throws MalformedURLException {
            super(files, parent);
        }

        /**
         * And that, my little children, is how you are doing mocking back in the days
         */
        public void close() throws IOException {
            closeBeingCalled = true;
            if (throwExceptionOnClose) {
                throw new IOException("Test");
            }
        }

        public boolean isCloseBeingCalled() {
            return closeBeingCalled;
        }

        public void throwExceptionOnClose() {
            throwExceptionOnClose = true;
        }
    }
}
