package eu.domibus.core.jpa;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.property.PrefixedProperties;
import org.hibernate.cfg.Environment;
import org.junit.jupiter.api.Assertions;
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
import java.util.Collections;

import static eu.domibus.core.jpa.DomibusJPAConfiguration.CONFIG_DOMIBUS_ORM;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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

    @Test
    public void testJpaPropertiesLogsWarningForLegacyOracle10gDialect() {
        String propName = "domibus.entityManagerFactory.jpaProperty.hibernate.dialect";
        when(domibusPropertyProvider.filterPropertyNames(any())).thenReturn(Collections.singleton(propName));
        when(domibusPropertyProvider.getProperty(propName)).thenReturn("org.hibernate.dialect.Oracle10gDialect");

        PrefixedProperties jpaProps = domibusJPAConfiguration.jpaProperties(domibusPropertyProvider);

        Assertions.assertEquals("org.hibernate.dialect.Oracle10gDialect", jpaProps.getProperty(Environment.DIALECT));
        Assertions.assertEquals(DomibusJPAConfiguration.JPA_PROPERTY_TIMEZONE_UTC, jpaProps.getProperty(Environment.JDBC_TIME_ZONE));
    }

    @Test
    public void testJpaPropertiesPreservesDomibusOracle10gDialect() {
        String propName = "domibus.entityManagerFactory.jpaProperty.hibernate.dialect";
        when(domibusPropertyProvider.filterPropertyNames(any())).thenReturn(Collections.singleton(propName));
        when(domibusPropertyProvider.getProperty(propName)).thenReturn(DomibusOracle10gDialect.class.getName());

        PrefixedProperties jpaProps = domibusJPAConfiguration.jpaProperties(domibusPropertyProvider);

        Assertions.assertEquals(DomibusOracle10gDialect.class.getName(), jpaProps.getProperty(Environment.DIALECT));
    }

    @Test
    public void testJpaPropertiesPreservesMySQLDialect() {
        String propName = "domibus.entityManagerFactory.jpaProperty.hibernate.dialect";
        when(domibusPropertyProvider.filterPropertyNames(any())).thenReturn(Collections.singleton(propName));
        when(domibusPropertyProvider.getProperty(propName)).thenReturn("org.hibernate.dialect.MySQL8Dialect");

        PrefixedProperties jpaProps = domibusJPAConfiguration.jpaProperties(domibusPropertyProvider);

        Assertions.assertEquals("org.hibernate.dialect.MySQL8Dialect", jpaProps.getProperty(Environment.DIALECT));
    }

    @Test
    public void testJpaPropertiesPreservesH2Dialect() {
        String propName = "domibus.entityManagerFactory.jpaProperty.hibernate.dialect";
        when(domibusPropertyProvider.filterPropertyNames(any())).thenReturn(Collections.singleton(propName));
        when(domibusPropertyProvider.getProperty(propName)).thenReturn("org.hibernate.dialect.H2Dialect");

        PrefixedProperties jpaProps = domibusJPAConfiguration.jpaProperties(domibusPropertyProvider);

        Assertions.assertEquals("org.hibernate.dialect.H2Dialect", jpaProps.getProperty(Environment.DIALECT));
    }
}
