package eu.domibus.core.pmode.provider;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.ebms3.Ebms3Constants;
import eu.domibus.api.ebms3.MessageExchangePattern;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pmode.PModeValidationException;
import eu.domibus.api.property.DomibusProperty;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.model.configuration.*;
import eu.domibus.core.property.DomibusPropertyResourceHelperImpl;
import eu.domibus.messaging.XmlProcessingException;
import eu.domibus.web.rest.PModeResource;
import eu.domibus.web.rest.ro.ValidationResponseRO;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY;
import static org.junit.jupiter.api.Assertions.assertEquals;


/**
 * @author Cosmin Baciu
 * @since 5.0.2
 */
public class CachingPmodeProviderTestIT extends AbstractTomcatTestIT {

    @Autowired
    protected PModeProviderFactoryImpl pModeProviderFactory;

    @Autowired
    protected DomainContextProvider domainContextProvider;

    @Autowired
    DomibusPropertyResourceHelperImpl configurationPropertyResourceHelper;

    @Autowired
    DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    PModeResource adminGui;

    @BeforeEach
    public void setUp() throws Exception {
        domibusPropertyProvider.setProperty(domainContextProvider.getCurrentDomain(), DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "true");
    }

    @AfterEach
    public void clean() {
        domibusPropertyProvider.setProperty(domainContextProvider.getCurrentDomain(), DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "false");
    }

    @Test
    public void testFindPartiesByResponderServiceAndAction() throws XmlProcessingException, IOException {
        String selfParty = "domibus-blue";
        uploadPMode();
        final CachingPModeProvider pmodeProvider = (CachingPModeProvider) pModeProviderFactory.createDomainPModeProvider(domainContextProvider.getCurrentDomain());

        List<String> list = pModeProvider.findPartiesByInitiatorServiceAndAction("domibus-blue", Ebms3Constants.TEST_SERVICE, Ebms3Constants.TEST_ACTION, getPushMeps());
        Assertions.assertEquals(1, list.size());
        Assertions.assertTrue(list.contains("domibus-red"));

        List<String> list2 = pModeProvider.findPartiesByResponderServiceAndAction("domibus-red", Ebms3Constants.TEST_SERVICE, Ebms3Constants.TEST_ACTION, getPushMeps());
        Assertions.assertEquals(1, list2.size());
        Assertions.assertTrue(list2.contains("domibus-blue"));
    }

    @Test
    public void savePModeWithPartyConfigurations() throws Exception {
        uploadPMode(null, "samplePModes/domibus-configuration-party-configurations.xml", null);

        final CachingPModeProvider currentPModeProvider = (CachingPModeProvider) pModeProvider.getCurrentPModeProvider();
        final Configuration currentConfiguration = currentPModeProvider.getConfiguration();
        final List<Party> parties = currentConfiguration.getBusinessProcesses().getParties();
        final Party blueParty = parties.stream()
                .filter(party -> party.getName().equalsIgnoreCase("blue_gw"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No blue_gw party found"));
        final List<PartyConfiguration> partyConfigurations = blueParty.getPartyConfigurations();
        Assertions.assertEquals(2, partyConfigurations.size());

        final PartyConfiguration partyConfigurationBlue = partyConfigurations.stream()
                .filter(partyConfiguration -> partyConfiguration.getConfigurationId().equalsIgnoreCase("blue_gw_agreement1"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No blue_gw partyconfiguration found with id blue_gw_agreement1"));
        Assertions.assertEquals("blue_gw_agreement1", partyConfigurationBlue.getConfigurationId());
        Assertions.assertEquals("rsa", partyConfigurationBlue.getSecurityProfile());
        Assertions.assertEquals("blue_gw_rsa_sign", partyConfigurationBlue.getSignatureCertificateAlias());
        Assertions.assertEquals("blue_gw_rsa_encrypt", partyConfigurationBlue.getEncryptionCertificateAlias());
        Assertions.assertTrue(partyConfigurationBlue.getEntityId() != 0);

        final PartyConfiguration partyConfigurationRed = partyConfigurations.stream()
                .filter(partyConfiguration -> partyConfiguration.getConfigurationId().equalsIgnoreCase("blue_gw_agreement2"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No blue_gw partyconfiguration found with id blue_gw_agreement2"));
        Assertions.assertEquals("blue_gw_agreement2", partyConfigurationRed.getConfigurationId());
        Assertions.assertEquals("ecdsa", partyConfigurationRed.getSecurityProfile());
        Assertions.assertEquals("blue_gw_ecdsa_sign", partyConfigurationRed.getSignatureCertificateAlias());
        Assertions.assertEquals("blue_gw_ecdsa_encrypt", partyConfigurationRed.getEncryptionCertificateAlias());
        Assertions.assertTrue(partyConfigurationRed.getEntityId() != 0);
    }

    private List<MessageExchangePattern> getPushMeps() {
        List<MessageExchangePattern> meps = new ArrayList<>();
        meps.add(MessageExchangePattern.ONE_WAY_PUSH);
        meps.add(MessageExchangePattern.TWO_WAY_PUSH_PUSH);
        meps.add(MessageExchangePattern.TWO_WAY_PUSH_PULL);
        meps.add(MessageExchangePattern.TWO_WAY_PULL_PUSH);
        return meps;
    }

    @Test
    public void getMaxRetryTimeout_defaultRetryAwareness() throws Exception {
        // GIVEN
        uploadPMode();
        final CachingPModeProvider pmodeProvider = (CachingPModeProvider) pModeProviderFactory.createDomainPModeProvider(domainContextProvider.getCurrentDomain());

        // WHEN
        int maxRetryTimeout = pModeProvider.getMaxRetryTimeout(ProcessingType.PUSH);

        // THEN
        Assertions.assertEquals(12, maxRetryTimeout);
    }

    @Test
    public void getMaxRetryTimeout_customRetryAwareness() throws Exception {
        // GIVEN
        Map<String, String> replacements = new HashMap<>();
        replacements.put("retry=\".*\"", "retry=\"2;4;CONSTANT\"");
        uploadPMode(null, replacements);
        final CachingPModeProvider pmodeProvider = (CachingPModeProvider) pModeProviderFactory.createDomainPModeProvider(domainContextProvider.getCurrentDomain());

        // WHEN
        int maxRetryTimeout = pModeProvider.getMaxRetryTimeout(ProcessingType.PUSH);

        // THEN
        Assertions.assertEquals(2, maxRetryTimeout);
    }

    @Test
    public void getMaxRetryTimeout_noRetryAwareness() throws Exception {
        // GIVEN
        Map<String, String> replacements = new HashMap<>();
        replacements.put("retry=\".*\"", "");
        uploadPMode(null, replacements);
        final CachingPModeProvider pmodeProvider = (CachingPModeProvider) pModeProviderFactory.createDomainPModeProvider(domainContextProvider.getCurrentDomain());

        // WHEN
        int maxRetryTimeout = pModeProvider.getMaxRetryTimeout(ProcessingType.PUSH);

        // THEN
        Assertions.assertEquals(0, maxRetryTimeout);
    }
}
