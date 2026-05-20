package eu.domibus.core.pmode.multitenancy;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.core.crypto.SecurityProfileHelper;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.message.pull.MpcService;
import eu.domibus.core.pmode.ConfigurationDAO;
import eu.domibus.core.pmode.ConfigurationRawDAO;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.pmode.provider.PModeProviderFactoryImpl;
import eu.domibus.core.pmode.validation.PModeValidationHelper;
import eu.domibus.core.pmode.validation.PModeValidationService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.persistence.EntityManager;
import jakarta.xml.bind.JAXBContext;
import java.util.HashMap;
import java.util.Map;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;


@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MultiDomainPModeProviderTest {

    protected volatile Map<Domain, PModeProvider> providerMap = new HashMap<>();

    @Mock
    protected DomainContextProvider domainContextProvider;

    @Mock
    protected PModeProviderFactoryImpl pModeProviderFactory;

    @Mock
    protected ConfigurationDAO configurationDAO;

    @Mock
    protected ConfigurationRawDAO configurationRawDAO;

    @Mock
    protected EntityManager entityManager;

    @Mock
    SecurityProfileHelper securityProfileHelper;


    @Mock
    private JAXBContext jaxbContextConfig;

    @Mock
    XMLUtil xmlUtil;

    @Mock
    PModeValidationService pModeValidationService;


    @Mock
    protected SignalService signalService;

    @Mock
    protected MpcService mpcService;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private DomibusLocalCacheService domibusLocalCacheService;

    @Mock
    DomainContextProvider domainProvider;

    @Mock
    PModeValidationHelper pModeValidationHelper;

    @Mock
    SecurityProfileProviderImpl securityProfileProvider;

    @InjectMocks
    MultiDomainPModeProvider multiDomainPModeProvider;

    @Test
    public void testGetCurrentPModeProvider(@Mock Domain currentDomain, @Mock PModeProvider pModeProvider) {
        multiDomainPModeProvider.providerMap = providerMap;
        when(domainContextProvider.getCurrentDomain()).thenReturn(currentDomain);
        when(pModeProviderFactory.createDomainPModeProvider(currentDomain)).thenReturn(pModeProvider);

        multiDomainPModeProvider.getCurrentPModeProvider();
        Assertions.assertTrue(providerMap.containsKey(currentDomain));

        multiDomainPModeProvider.getCurrentPModeProvider();
        verify(pModeProviderFactory).createDomainPModeProvider(currentDomain);


    }
}
