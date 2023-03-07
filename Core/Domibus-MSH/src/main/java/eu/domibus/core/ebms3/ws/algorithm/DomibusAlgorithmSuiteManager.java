package eu.domibus.core.ebms3.ws.algorithm;

import eu.domibus.api.security.SecurityProfile;
import eu.domibus.common.model.configuration.AsymmetricSignatureAlgorithm;
import eu.domibus.core.SecurityProfileDomainService;
import eu.domibus.core.crypto.SecurityProfileAliasConfiguration;
import org.apache.neethi.Policy;
import org.apache.wss4j.common.WSS4JConstants;
import org.apache.wss4j.policy.SPConstants;
import org.apache.wss4j.policy.model.AlgorithmSuite;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static eu.domibus.api.security.SecurityProfile.ECC;
import static eu.domibus.api.security.SecurityProfile.RSA;
import static eu.domibus.core.ebms3.ws.algorithm.DomibusAlgorithmSuite.*;
import static org.apache.wss4j.common.WSS4JConstants.MGF_SHA256;

@Service
public class DomibusAlgorithmSuiteManager {

    protected static final Map<String, AlgorithmSuiteType> ALGORITHM_SUITE_TYPES = new HashMap<>();

    protected DomibusAlgorithmSuite domibusAlgorithmSuite;

    protected final SecurityProfileDomainService securityProfileDomainService;

    public DomibusAlgorithmSuiteManager(SecurityProfileDomainService securityProfileDomainService) {
        this.securityProfileDomainService = securityProfileDomainService;
        createAlgoSuiteTypesBasedOnDomibusConfig();
    }

    public void createDomibusAlgorithmSuite(final SPConstants.SPVersion version, final Policy nestedPolicy) {

        domibusAlgorithmSuite = new DomibusAlgorithmSuite(version, nestedPolicy);
    }

    public DomibusAlgorithmSuite getDomibusAlgorithmSuite() {
        return domibusAlgorithmSuite;
    }

    private void createAlgoSuiteTypesBasedOnDomibusConfig() {
        List<SecurityProfileAliasConfiguration> securityProfileAliasConfigurations =
                securityProfileDomainService.createSecurityProfileAliasConfigurations();

        securityProfileAliasConfigurations.forEach(config -> addAlgoSuiteType(config.getSecurityProfile()));
    }

    private void addAlgoSuiteType(SecurityProfile securityProfile) {
        if (securityProfile == null) {
            domibusAlgorithmSuite.getAdditionalAlgorithmSuiteTypes().put(
                    RSA.getProfile(),
                    new AlgorithmSuite.AlgorithmSuiteType(
                            BASIC_128_GCM_SHA_256_MGF_SHA_256_RSA,
                            SPConstants.SHA256,
                            AES128_GCM_ALGORITHM,
                            SPConstants.KW_AES128,
                            WSS4JConstants.KEYTRANSPORT_RSAOAEP_XENC11,
                            SPConstants.P_SHA1_L128,
                            SPConstants.P_SHA1_L128,
                            null,
                            AsymmetricSignatureAlgorithm.RSA_SHA256.getAlgorithm(),
                            128, 128, 128, 256, 1024, 4096
                    )
            );
            domibusAlgorithmSuite.getAdditionalAlgorithmSuiteTypes().get(RSA.getProfile()).setMGFAlgo(MGF_SHA256);
            domibusAlgorithmSuite.getAdditionalAlgorithmSuiteTypes().get(RSA.getProfile()).setEncryptionDigest(SPConstants.SHA256);

            return;
        }
        switch(securityProfile) {
            case RSA:
                domibusAlgorithmSuite.getAdditionalAlgorithmSuiteTypes().put(
                        RSA.getProfile(),
                        new AlgorithmSuite.AlgorithmSuiteType(
                                BASIC_128_GCM_SHA_256_MGF_SHA_256_RSA,
                                SPConstants.SHA256,
                                AES128_GCM_ALGORITHM,
                                SPConstants.KW_AES128,
                                WSS4JConstants.KEYTRANSPORT_RSAOAEP_XENC11,
                                SPConstants.P_SHA1_L128,
                                SPConstants.P_SHA1_L128,
                                null,
                                AsymmetricSignatureAlgorithm.RSA_SHA256.getAlgorithm(),
                                128, 128, 128, 256, 1024, 4096
                        )
                );
                domibusAlgorithmSuite.getAdditionalAlgorithmSuiteTypes().get(RSA.getProfile()).setMGFAlgo(MGF_SHA256);
                domibusAlgorithmSuite.getAdditionalAlgorithmSuiteTypes().get(RSA.getProfile()).setEncryptionDigest(SPConstants.SHA256);
                break;
            case ECC:
                domibusAlgorithmSuite.getAdditionalAlgorithmSuiteTypes().put(
                        ECC.getProfile(),
                        new AlgorithmSuite.AlgorithmSuiteType(
                                BASIC_128_GCM_SHA_256_MGF_SHA_256_ECC,
                                SPConstants.SHA256,
                                AES128_GCM_ALGORITHM,
                                SPConstants.KW_AES128,
                                BASIC_128_GCM_SHA_256_MGF_SHA_256_ECC, //TODO: replace with WSS4JConstants.ECC_???,
                                SPConstants.P_SHA1_L128,
                                SPConstants.P_SHA1_L128,
                                null,
                                AsymmetricSignatureAlgorithm.ECC_SHA256.getAlgorithm(),
                                128, 128, 128, 256, 1024, 4096
                        )
                );
                domibusAlgorithmSuite.getAdditionalAlgorithmSuiteTypes().get(ECC.getProfile()).setMGFAlgo(MGF_SHA256);
                domibusAlgorithmSuite.getAdditionalAlgorithmSuiteTypes().get(ECC.getProfile()).setEncryptionDigest(SPConstants.SHA256);
                break;
            default:
                //Throw exception
        }
    }
}
