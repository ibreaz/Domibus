package eu.domibus.weblogic.jpa;

import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.Test;
import org.springframework.jndi.JndiObjectFactoryBean;

import javax.sql.DataSource;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
public class WebLogicDatasourceConfigurationTest {

    @InjectMocks
    WebLogicDatasourceConfiguration webLogicDatasourceConfiguration;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @BeforeEach
    public void setUp() {
        // No-op, for future setup if needed
    }

    @Test
    public void quartzDatasource() {
        String jndiName = "jndi/datasource";
        Mockito.when(domibusPropertyProvider.getProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_JDBC_DATASOURCE_QUARTZ_JNDI_NAME)).thenReturn(jndiName);

        JndiObjectFactoryBean result = webLogicDatasourceConfiguration.quartzDatasource(domibusPropertyProvider);

        Assertions.assertEquals(DataSource.class, result.getExpectedType());
        Assertions.assertEquals(jndiName, result.getJndiName());
    }
}
