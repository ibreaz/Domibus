package eu.domibus.core.multitenancy.dao;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.property.PropertyProviderHelper;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.env.ConfigurableEnvironment;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.util.*;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMAIN_TITLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomainDaoImplTest {

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected DomibusConfigurationService domibusConfigurationService;

    @Mock
    ConfigurableEnvironment configurableEnvironment;

    @Mock
    PropertyProviderHelper propertyProviderHelper;

    @InjectMocks
    DomainDaoImpl domainDao;

    @Test
    @Disabled("EDELIVERY-16641")
    public void findAll() {

        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(true);

        when(domainDao.findAllDomainCodes()).thenReturn(Arrays.asList("zdomain", "adomain"));

        when(domainDao.getDomainTitle(any())).thenReturn("adomain");

        when(domainDao.getDomainTitle(any())).thenReturn("zdomain");

        List<Domain> domains = domainDao.findAll();

        assertEquals(2, domains.size());
        assertEquals("zdomain", domains.get(0).getCode());
        assertEquals("adomain", domains.get(1).getCode());
        verify(domainDao).checkValidDomain(anyList(), anyString());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void findAllDomainCodes() throws IOException {
        try (MockedStatic mockStaticSystem = mockStatic(System.class)) {
//            mockStaticSystem.when(() -> System.getProperty(nullable(String.class))).thenAnswer(invocation -> {
//                String value = invocation.getArgument(0);
//                if (value.contains("domibus.config.location")) {
//                    return absolutePath + "/config";
//                }
//                ;
//                return null;
//            });
            mockStaticSystem.when(() -> System.mapLibraryName(nullable(String.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.loadLibrary(nullable(String.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.load(nullable(String.class))).thenCallRealMethod();
//            mockStaticSystem.when(() -> System.runFinalization()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.gc()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.exit(anyInt())).thenCallRealMethod();
            mockStaticSystem.when(() -> System.getLogger(nullable(String.class), nullable(ResourceBundle.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.getLogger(nullable(String.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.getenv()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.getenv(nullable(String.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.clearProperty(nullable(String.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.setProperty(nullable(String.class), nullable(String.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.getProperty(nullable(String.class), nullable(String.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.setProperties(nullable(Properties.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.lineSeparator()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.getProperties()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.identityHashCode(nullable(java.lang.Object.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.arraycopy(nullable(java.lang.Object.class), anyInt(), nullable(java.lang.Object.class), anyInt(), anyInt())).thenCallRealMethod();
            mockStaticSystem.when(() -> System.nanoTime()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.currentTimeMillis()).thenCallRealMethod();
//            mockStaticSystem.when(() -> System.getSecurityManager()).thenCallRealMethod();
//            mockStaticSystem.when(() -> System.setSecurityManager(nullable(java.lang.SecurityManager.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.inheritedChannel()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.console()).thenCallRealMethod();
            mockStaticSystem.when(() -> System.setErr(nullable(PrintStream.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.setOut(nullable(PrintStream.class))).thenCallRealMethod();
            mockStaticSystem.when(() -> System.setIn(nullable(InputStream.class))).thenCallRealMethod();
            final File domibusConfigLocation = new File("target/test-classes");
            String absolutePath = domibusConfigLocation.getAbsolutePath();

            List<String> domainCodes = domainDao.findAllDomainCodes();

//        Files.deleteIfExists(emptyDomainDir);

            assertEquals(2, domainCodes.size());
            assertEquals("default", domainCodes.get(0));
            assertEquals("domain_name", domainCodes.get(1));
        }
    }

    @Test
    public void testValidateDomain_InvalidDomain(@Mock Domain domain) {

        final String domainCode = "Domain&7";
        List<Domain> domains = new ArrayList<>();

        try {
            domainDao.checkValidDomain(domains, domainCode);
            Assertions.fail();
        } catch (DomibusCoreException ex) {
            assertEquals(ex.getError(), DomibusCoreErrorCode.DOM_001);
            assertEquals(ex.getMessage(), "[DOM_001]:Forbidden characters like capital letters or special characters, except underscore found in domain name. Invalid domain name:Domain&7");
        }
    }

    @Test
    public void testValidateDomain_DuplicateDomain(@Mock Domain domain) {

        final String domainCode1 = "domaina";
        final String domainCode = "domaina";
        List<Domain> domains = new ArrayList<>();
        Domain domain1 = new Domain(domainCode1, null);
        domains.add(domain1);
        try {
            domainDao.checkValidDomain(domains, domainCode);
            Assertions.fail();
        } catch (DomibusCoreException ex) {
            assertEquals(ex.getError(), DomibusCoreErrorCode.DOM_001);
            assertEquals(ex.getMessage(), "[DOM_001]:Found duplicate domain name :domaina");
        }
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testValidateDomain_ValidDomain() {

        final String domainCode = "domain1";
        List<Domain> domains = new ArrayList<>();

        domainDao.checkValidDomain(domains, domainCode);
        verify(domainDao).checkConfigFile(domainCode);
    }


    @Test
    public void testValidateDomainStartsWithNumber() {

        final String domainCode = "1domain22";
        List<Domain> domains = new ArrayList<>();

        try {
            domainDao.checkValidDomain(domains, domainCode);
            Assertions.fail();
        } catch (DomibusCoreException ex) {
            assertEquals(ex.getError(), DomibusCoreErrorCode.DOM_001);
            assertEquals(ex.getMessage(), "[DOM_001]:Domain name should not start with a number. Invalid domain name:1domain22");
        }
    }

    @Test
    public void getDomainTitle() {
        Domain domain = new Domain("myDomain", "My Domain");

        String domainTitle = StringUtils.repeat("X", 52);

        when(propertyProviderHelper.isMultiTenantAware()).thenReturn(true);

        when(configurableEnvironment.getProperty(domain.getCode() + "." + DOMAIN_TITLE)).thenReturn(domainTitle);

        when(propertyProviderHelper.getPropertyKeyForDomain(domain, DOMAIN_TITLE)).thenReturn(domain.getCode() + "." + DOMAIN_TITLE);
        String newDomainTitle = domainDao.getDomainTitle(domain);
        Assertions.assertEquals(newDomainTitle.length(), 50);
    }
}
