package eu.domibus.core.jpa;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.property.PrefixedProperties;
import org.hibernate.cfg.Environment;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.net.URL;
import java.util.Collections;

import static eu.domibus.core.jpa.DomibusJPAConfiguration.CONFIG_DOMIBUS_ORM;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * @author François Gautier
 * @author Ioana Dragusanu
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusJPAConfigurationTest {

    private DomibusJPAConfiguration domibusJPAConfiguration;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    private Logger logger;
    private ListAppender<ILoggingEvent> listAppender;

    @BeforeEach
    public void setUp() throws Exception {
        domibusJPAConfiguration = new DomibusJPAConfiguration();
        logger = (Logger) LoggerFactory.getLogger(DomibusJPAConfiguration.class);
        listAppender = new ListAppender<>();
        listAppender.start();
        logger.addAppender(listAppender);
    }

    @AfterEach
    public void tearDown() {
        if (logger != null && listAppender != null) {
            logger.detachAppender(listAppender);
            listAppender.stop();
        }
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

    @Test
    public void testJpaPropertiesLogsWarningForOracleDialect() {
        String propName = "domibus.entityManagerFactory.jpaProperty.hibernate.dialect";
        when(domibusPropertyProvider.filterPropertyNames(any())).thenReturn(Collections.singleton(propName));
        when(domibusPropertyProvider.getProperty(propName)).thenReturn("org.hibernate.dialect.OracleDialect");

        PrefixedProperties jpaProps = domibusJPAConfiguration.jpaProperties(domibusPropertyProvider);

        Assertions.assertEquals("org.hibernate.dialect.OracleDialect", jpaProps.getProperty(Environment.DIALECT));
        Assertions.assertEquals(DomibusJPAConfiguration.JPA_PROPERTY_TIMEZONE_UTC, jpaProps.getProperty(Environment.JDBC_TIME_ZONE));
        String expectedWarning = "The configured dialect [org.hibernate.dialect.OracleDialect] is prone to Oracle timestamp binding issues (EDELIVERY-17017). Please configure ["
                + DomibusOracleDialect.class.getName() + "] instead.";
        assertTrue(listAppender.list.stream()
                .anyMatch(event -> event.getLevel() == Level.WARN && expectedWarning.equals(event.getFormattedMessage())));
    }

    @Test
    public void testJpaPropertiesLogsWarningForLegacyOracle10gDialect() {
        String propName = "domibus.entityManagerFactory.jpaProperty.hibernate.dialect";
        when(domibusPropertyProvider.filterPropertyNames(any())).thenReturn(Collections.singleton(propName));
        when(domibusPropertyProvider.getProperty(propName)).thenReturn("org.hibernate.dialect.Oracle10gDialect");

        PrefixedProperties jpaProps = domibusJPAConfiguration.jpaProperties(domibusPropertyProvider);

        Assertions.assertEquals("org.hibernate.dialect.Oracle10gDialect", jpaProps.getProperty(Environment.DIALECT));
        Assertions.assertEquals(DomibusJPAConfiguration.JPA_PROPERTY_TIMEZONE_UTC, jpaProps.getProperty(Environment.JDBC_TIME_ZONE));
        String expectedWarning = "The configured dialect [org.hibernate.dialect.Oracle10gDialect] is prone to Oracle timestamp binding issues (EDELIVERY-17017). Please configure ["
                + DomibusOracleDialect.class.getName() + "] instead.";
        assertTrue(listAppender.list.stream()
                .anyMatch(event -> event.getLevel() == Level.WARN && expectedWarning.equals(event.getFormattedMessage())));
    }

    @Test
    public void testJpaPropertiesPreservesDomibusOracleDialect() {
        String propName = "domibus.entityManagerFactory.jpaProperty.hibernate.dialect";
        when(domibusPropertyProvider.filterPropertyNames(any())).thenReturn(Collections.singleton(propName));
        when(domibusPropertyProvider.getProperty(propName)).thenReturn(DomibusOracleDialect.class.getName());

        PrefixedProperties jpaProps = domibusJPAConfiguration.jpaProperties(domibusPropertyProvider);

        Assertions.assertEquals(DomibusOracleDialect.class.getName(), jpaProps.getProperty(Environment.DIALECT));
        assertTrue(listAppender.list.stream().noneMatch(event -> event.getLevel() == Level.WARN));
    }

    @Test
    public void testJpaPropertiesPreservesMySQLDialect() {
        String propName = "domibus.entityManagerFactory.jpaProperty.hibernate.dialect";
        when(domibusPropertyProvider.filterPropertyNames(any())).thenReturn(Collections.singleton(propName));
        when(domibusPropertyProvider.getProperty(propName)).thenReturn("org.hibernate.dialect.MySQLDialect");

        PrefixedProperties jpaProps = domibusJPAConfiguration.jpaProperties(domibusPropertyProvider);

        Assertions.assertEquals("org.hibernate.dialect.MySQLDialect", jpaProps.getProperty(Environment.DIALECT));
        assertTrue(listAppender.list.stream().noneMatch(event -> event.getLevel() == Level.WARN));
    }

    @Test
    public void testJpaPropertiesPreservesH2Dialect() {
        String propName = "domibus.entityManagerFactory.jpaProperty.hibernate.dialect";
        when(domibusPropertyProvider.filterPropertyNames(any())).thenReturn(Collections.singleton(propName));
        when(domibusPropertyProvider.getProperty(propName)).thenReturn("org.hibernate.dialect.H2Dialect");

        PrefixedProperties jpaProps = domibusJPAConfiguration.jpaProperties(domibusPropertyProvider);

        Assertions.assertEquals("org.hibernate.dialect.H2Dialect", jpaProps.getProperty(Environment.DIALECT));
        assertTrue(listAppender.list.stream().noneMatch(event -> event.getLevel() == Level.WARN));
    }
}
