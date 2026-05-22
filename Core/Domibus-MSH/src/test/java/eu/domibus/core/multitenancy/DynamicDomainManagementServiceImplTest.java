package eu.domibus.core.multitenancy;

import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.DomainsAware;
import eu.domibus.api.pki.DomibusCertificateException;
import eu.domibus.api.plugin.BackendConnectorService;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.DbSchemaUtil;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.multitenancy.dao.DomainDao;
import eu.domibus.ext.domain.DomainDTO;
import eu.domibus.ext.services.DomainsAwareExt;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @since 5.0
 */
@SuppressWarnings("DataFlowIssue")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DynamicDomainManagementServiceImplTest {

    DynamicDomainManagementServiceImpl dynamicDomainManagementService;

    @Mock
    private DomainService domainService;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private DomainDao domainDao;

    @Mock
    private SignalService signalService;

    private final List<DomainsAware> domainsAwareList = new ArrayList<>();

    private final List<DomainsAwareExt> externalDomainsAwareList = new ArrayList<>();

    @Mock
    private DomibusCoreMapper coreMapper;

    @Mock
    DomibusConfigurationService domibusConfigurationService;

    @Mock
    DbSchemaUtil dbSchemaUtil;

    @Mock
    BackendConnectorService backendConnectorService;

    List<Domain> domains, allDomains;
    Domain domain1, domain2;

    {
        domain1 = new Domain("domain1", "domain1");
        domain2 = new Domain("domain2", "domain2");
        domains = new ArrayList<>();
        domains.add(domain1);
        allDomains = Arrays.asList(domain1, domain2);


        externalDomainsAwareList.add(new DomainsAwareExt() {
            @Override
            public void onDomainAdded(DomainDTO domain) {

            }

            @Override
            public void onDomainRemoved(DomainDTO domain) {

            }
        });
    }

    @BeforeEach
    void setUp() {
        dynamicDomainManagementService = new DynamicDomainManagementServiceImpl(domainService, domibusPropertyProvider, domainDao, signalService, domainsAwareList, externalDomainsAwareList, coreMapper, backendConnectorService);
    }

    @Test
    void validateAdditionInvalidName() {

        when(domainService.getDomains()).thenReturn(domains);

        when(domainDao.findAll()).thenReturn(allDomains);

        Assertions.assertThrows(DomibusDomainException. class, () -> dynamicDomainManagementService.validateAddition("domain3"));
    }

    @Test
    void validateAdditionAlreadyAdded() {

        when(domainService.getDomains()).thenReturn(domains);

        Assertions.assertThrows(DomibusDomainException.class, () -> dynamicDomainManagementService.validateAddition("domain1"));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void internalAddDomain() throws Exception {

        dynamicDomainManagementService.internalAddDomain(domain2);
        dynamicDomainManagementService.notifyInternalBeansOfAddition(domain2);
        verify(domainService).addDomain(domain2);
        verify(domibusPropertyProvider).loadProperties(any(Domain.class));
    }

    @SuppressWarnings("unchecked")
    @Test
    @Disabled("EDELIVERY-16641")
    void internalAddDomainError() throws Exception {
        domainsAwareList.add(new DomainsAware() {
            @Override
            public void onDomainAdded(Domain domain) {
                throw new DomibusCertificateException("Certificate error on domain add");
            }

            @Override
            public void onDomainRemoved(Domain domain) {

            }
        });

        Assertions.assertThrows(DomibusDomainException. class, () -> dynamicDomainManagementService.internalAddDomain(domain2));

        Assertions.assertFalse(domainService.getDomains().contains(domain2));
        dynamicDomainManagementService.handleAddDomainException(domain2, (List<DomainsAware>) any(), (DomainsAware) any(), (Exception) any());
        verify(domibusPropertyProvider).loadProperties(any(Domain.class));
    }

    @Test
    public void notifyExternalModules() {
        DomainDTO domain1Dto = new DomainDTO(domain1.getCode(), domain1.getName());
        when(coreMapper.domainToDomainDTO(domain1)).thenReturn(domain1Dto);

        dynamicDomainManagementService.notifyExternalModulesOfAddition(domain1);
        externalDomainsAwareList.get(0).onDomainAdded(domain1Dto);
    }

}
