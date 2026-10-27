package eu.domibus.core.pmode.provider;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.crypto.SecurityProfileHelper;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.pull.MpcService;
import eu.domibus.core.pmode.ConfigurationDAO;
import eu.domibus.core.pmode.ConfigurationRawDAO;
import eu.domibus.core.pmode.multitenancy.MultiDomainPModeProvider;
import eu.domibus.core.pmode.validation.PModeValidationHelper;
import eu.domibus.core.pmode.validation.PModeValidationService;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import jakarta.persistence.EntityManager;
import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.Unmarshaller;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import static org.mockito.Mockito.*;

/**
 * @author François Gautier
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
public class PModeProviderTest {
    private static final String VALID_PMODE_CONFIG_URI = "samplePModes/domibus-configuration-valid.xml";
    private static final String RED = "red_gw";
    private static final String BLUE = "blue_gw";
    private static final MessageExchangeConfiguration exchangeConfig = new MessageExchangeConfiguration("OAE", BLUE, RED, "testService1", "tc1Action", "pushTestcase1tc1Action");

    // PModeProvider is abstract: a CALLS_REAL_METHODS mock gives the partial-mock semantics
    // these tests need, with the one collaborator checkSelfSending uses wired in by hand.
    private PModeProvider pModeProvider;

    @Mock
    protected ConfigurationDAO configurationDAO;

    @Mock
    protected ConfigurationRawDAO configurationRawDAO;

    @Mock
    protected EntityManager entityManager;

    @Mock
    protected SignalService signalService;

    @Mock
    protected DomainContextProvider domainContextProvider;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    XMLUtil xmlUtil;

    @Mock
    PModeValidationService pModeValidationService;

    @Mock
    private JAXBContext jaxbContextConfig;

    @Mock
    private MpcService mpcService;

    @Mock
    private DomibusLocalCacheService domibusLocalCacheService;

    @Mock
    PModeValidationHelper pModeValidationHelper;

    @Mock
    SecurityProfileProviderImpl securityProfileProvider;

    @Mock
    SecurityProfileHelper securityProfileHelper;

    @Mock
    protected PModeProviderFactoryImpl pModeProviderFactory;

    @InjectMocks
    MultiDomainPModeProvider multiDomainPModeProvider;

    @BeforeEach
    public void setUpPModeProvider() {
        pModeProvider = mock(PModeProvider.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(pModeProvider, "domibusPropertyProvider", domibusPropertyProvider);
    }

    @Test
    public void test_checkSelfSending_DifferentAPs_False() throws Exception {
        final Configuration configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        final Party senderParty = getPartyFromConfiguration(configuration, BLUE);
        final Party receiverParty = getPartyFromConfiguration(configuration, RED);

        doReturn(receiverParty).when(pModeProvider).getPartyByName(BLUE);
        doReturn(senderParty).when(pModeProvider).getPartyByName(RED);
        when(domibusPropertyProvider.getBooleanProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_RECEIVER_SELF_SENDING_VALIDATION_ACTIVE)).thenReturn(true);

        //tested method
        boolean selfSendingFlag = pModeProvider.checkSelfSending(exchangeConfig);
        Assertions.assertFalse(selfSendingFlag, "expected result should be false");
        verify(pModeProvider, times(1)).getPartyByName(BLUE);
        verify(pModeProvider, times(1)).getPartyByName(RED);
        verify(domibusPropertyProvider, times(1)).getBooleanProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_RECEIVER_SELF_SENDING_VALIDATION_ACTIVE);
        verify(pModeProvider).checkSelfSending(exchangeConfig);
        verifyNoMoreInteractions(pModeProvider, domibusPropertyProvider);
    }

    @Test
    public void test_checkSelfSending_SameAPs_True() throws Exception {
        final MessageExchangeConfiguration exchangeConfig = new MessageExchangeConfiguration("OAE", BLUE, BLUE, "testService1", "tc1Action", "pushTestcase1tc1Action");

        final Configuration configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        final Party senderParty = getPartyFromConfiguration(configuration, BLUE);
        final Party receiverParty = getPartyFromConfiguration(configuration, BLUE);

        doReturn(receiverParty, senderParty).when(pModeProvider).getPartyByName(BLUE);
        when(domibusPropertyProvider.getBooleanProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_RECEIVER_SELF_SENDING_VALIDATION_ACTIVE)).thenReturn(true);

        //tested method
        boolean selfSendingFlag = pModeProvider.checkSelfSending(exchangeConfig);
        Assertions.assertTrue(selfSendingFlag, "expected result should be true");
        verify(pModeProvider, times(2)).getPartyByName(BLUE);
        verify(domibusPropertyProvider, times(1)).getBooleanProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_RECEIVER_SELF_SENDING_VALIDATION_ACTIVE);
        verify(pModeProvider).checkSelfSending(exchangeConfig);
        verifyNoMoreInteractions(pModeProvider, domibusPropertyProvider);
    }

    @Test
    public void test_checkSelfSending_DifferentAPsSameEndpoint_True() throws Exception {
        final Configuration configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        final Party senderParty = getPartyFromConfiguration(configuration, BLUE);
        final Party receiverParty = getPartyFromConfiguration(configuration, RED);
        receiverParty.setEndpoint(senderParty.getEndpoint().toLowerCase());

        doReturn(receiverParty).when(pModeProvider).getPartyByName(BLUE);
        doReturn(senderParty).when(pModeProvider).getPartyByName(RED);
        when(domibusPropertyProvider.getBooleanProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_RECEIVER_SELF_SENDING_VALIDATION_ACTIVE)).thenReturn(true);

        //tested method
        boolean selfSendingFlag = pModeProvider.checkSelfSending(exchangeConfig);
        Assertions.assertTrue(selfSendingFlag, "expected result should be true");
        verify(pModeProvider, times(1)).getPartyByName(BLUE);
        verify(pModeProvider, times(1)).getPartyByName(RED);
        verify(domibusPropertyProvider, times(1)).getBooleanProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_RECEIVER_SELF_SENDING_VALIDATION_ACTIVE);
        verify(pModeProvider).checkSelfSending(exchangeConfig);
        verifyNoMoreInteractions(pModeProvider, domibusPropertyProvider);
    }


    public Configuration loadSamplePModeConfiguration(String samplePModeFileRelativeURI) throws JAXBException, NoSuchMethodException, InvocationTargetException, IllegalAccessException {
        InputStream xmlStream = getClass().getClassLoader().getResourceAsStream(samplePModeFileRelativeURI);
        JAXBContext jaxbContext = JAXBContext.newInstance(Configuration.class);

        Unmarshaller unmarshaller = jaxbContext.createUnmarshaller();
        Configuration configuration = (Configuration) unmarshaller.unmarshal(xmlStream);
        Method m = configuration.getClass().getDeclaredMethod("preparePersist");
        m.setAccessible(true);
        m.invoke(configuration);

        return configuration;
    }

    public LegConfiguration getLegFromConfiguration(Configuration configuration, String legName) {
        LegConfiguration result = null;
        for (LegConfiguration legConfiguration1 : configuration.getBusinessProcesses().getLegConfigurations()) {
            if (StringUtils.equalsIgnoreCase(legName, legConfiguration1.getName())) {
                result = legConfiguration1;
            }
        }
        return result;
    }


    public Party getPartyFromConfiguration(Configuration configuration, String partyName) {
        Party result = null;
        for (Party party : configuration.getBusinessProcesses().getParties()) {
            if (StringUtils.equalsIgnoreCase(partyName, party.getName())) {
                result = party;
            }
        }
        return result;
    }

}
