package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.security.CertificatePurpose;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.ws.policy.PolicyService;
import eu.domibus.test.common.PKIUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigInteger;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies how a FINAL_RECIPIENT result is compared with a static receiver: the required certificates must
 * be identical, while the URL published in SMP may differ from the static URL because the destination is
 * discovered from SMP.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DynamicDiscoveryEndpointValidatorTest {

    private static final String LOCAL_ACCESS_POINT_NAME = "blue_gw";

    private static final String TENANT_A_URL = "https://ap.example.org/domibus/services/msh?domain=tenant-a";

    private static final String TENANT_B_URL = "https://ap.example.org/domibus/services/msh?domain=tenant-b";

    private static final String MESSAGE_ID = "message-1@domibus.eu";

    private static final String CERTIFICATE_SUBJECT = "CN=" + LOCAL_ACCESS_POINT_NAME + ",OU=Domibus,O=eDelivery,C=EU";

    @Mock
    private PolicyService policyService;

    @Mock
    private SecurityProfileService securityProfileService;

    @Mock
    private DynamicDiscoveryCertificateResolver dynamicDiscoveryCertificateResolver;

    @Mock
    private DynamicPartyCertificateAliases dynamicPartyCertificateAliases;

    private final PKIUtil pkiUtil = new PKIUtil();

    private final X509Certificate accessPointCertificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(1774101), CERTIFICATE_SUBJECT);

    private final X509Certificate otherCertificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(1774102), CERTIFICATE_SUBJECT);

    private final SecurityProfileConfiguration securityProfileConfiguration = new SecurityProfileConfiguration()
            .legacyConfiguration(true)
            .signatureEnabled(true)
            .encryptionEnabled(true);

    private DynamicDiscoveryEndpointValidator dynamicDiscoveryEndpointValidator;

    private Party localAccessPoint;

    /** Configures a legacy signing and encryption profile whose single alias holds the access point certificate. */
    @BeforeEach
    void setUp() throws EbMS3Exception {
        dynamicDiscoveryEndpointValidator = new DynamicDiscoveryEndpointValidator(policyService, securityProfileService,
                dynamicDiscoveryCertificateResolver, dynamicPartyCertificateAliases);
        localAccessPoint = new Party();
        localAccessPoint.setName(LOCAL_ACCESS_POINT_NAME);
        localAccessPoint.setEndpoint(TENANT_A_URL);

        when(policyService.isNoSecurityPolicy(securityProfileConfiguration)).thenReturn(false);
        when(securityProfileService.getCertificateAliasForPurpose(LOCAL_ACCESS_POINT_NAME, securityProfileConfiguration, CertificatePurpose.SIGN))
                .thenReturn(LOCAL_ACCESS_POINT_NAME);
        when(dynamicDiscoveryCertificateResolver.getCertificateFromTruststore(LOCAL_ACCESS_POINT_NAME, MESSAGE_ID))
                .thenReturn(accessPointCertificate);
    }

    /** SMP publishes a URL other than the static one, for example another tenant's URL; the certificate is identical. */
    @Test
    void staticReceiverAcceptsDifferentUrl() {
        final EndpointInfo endpointInfo = buildEndpointInfo(TENANT_B_URL, accessPointCertificate);
        final PartyEndpointInfo partyEndpointInfo = buildPartyEndpointInfo(TENANT_B_URL, accessPointCertificate);

        assertDoesNotThrow(() -> dynamicDiscoveryEndpointValidator.validateStaticReceiver(localAccessPoint, endpointInfo,
                partyEndpointInfo, securityProfileConfiguration, MESSAGE_ID));
    }

    /** Not comparing the URL must not relax the certificate comparison, and the URL must not be reported. */
    @Test
    void staticReceiverRejectsDifferentCertificate() {
        final EndpointInfo endpointInfo = buildEndpointInfo(TENANT_B_URL, otherCertificate);
        final PartyEndpointInfo partyEndpointInfo = buildPartyEndpointInfo(TENANT_B_URL, otherCertificate);

        final EbMS3Exception error = assertThrows(EbMS3Exception.class,
                () -> dynamicDiscoveryEndpointValidator.validateStaticReceiver(localAccessPoint, endpointInfo,
                        partyEndpointInfo, securityProfileConfiguration, MESSAGE_ID));

        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0010, error.getEbMS3ErrorCode());
        assertEquals(MESSAGE_ID, error.getRefToMessageId());
        assertTrue(error.getMessage().contains("SIGN certificate differs or is missing (static alias: " + LOCAL_ACCESS_POINT_NAME + ")"));
        assertFalse(error.getMessage().contains("URL"));
    }

    /** The mismatch carries the alias and both certificates so that the renewal decision needs no second read. */
    @Test
    void certificateMismatchReportsAliasAndBothCertificates() throws EbMS3Exception {
        final EndpointInfo endpointInfo = buildEndpointInfo(TENANT_B_URL, otherCertificate);
        final PartyEndpointInfo partyEndpointInfo = buildPartyEndpointInfo(TENANT_B_URL, otherCertificate);

        final List<StaticCertificateMismatch> mismatches = dynamicDiscoveryEndpointValidator.findStaticCertificateMismatches(localAccessPoint,
                endpointInfo, partyEndpointInfo, securityProfileConfiguration, MESSAGE_ID);

        assertEquals(1, mismatches.size(), "Legacy SIGN and ENCRYPT share one alias and are compared once");
        final StaticCertificateMismatch mismatch = mismatches.get(0);
        assertEquals(CertificatePurpose.SIGN, mismatch.getPurpose());
        assertEquals(LOCAL_ACCESS_POINT_NAME, mismatch.getAlias());
        assertSame(accessPointCertificate, mismatch.getTruststoreCertificate());
        assertSame(otherCertificate, mismatch.getDiscoveredCertificate());
    }

    /** Identical certificates produce no mismatch, whatever URL is published. */
    @Test
    void identicalCertificatesProduceNoMismatch() throws EbMS3Exception {
        final EndpointInfo endpointInfo = buildEndpointInfo(TENANT_B_URL, accessPointCertificate);
        final PartyEndpointInfo partyEndpointInfo = buildPartyEndpointInfo(TENANT_B_URL, accessPointCertificate);

        final List<StaticCertificateMismatch> mismatches = dynamicDiscoveryEndpointValidator.findStaticCertificateMismatches(localAccessPoint,
                endpointInfo, partyEndpointInfo, securityProfileConfiguration, MESSAGE_ID);

        assertTrue(mismatches.isEmpty());
    }

    /** After a renewal the keystore holds another certificate than the truststore entry of the local access point. */
    @Test
    void truststoreIsOutdatedWhenLocalKeyPairHoldsAnotherCertificate() throws EbMS3Exception {
        when(dynamicDiscoveryCertificateResolver.getLocalKeyPairCertificate(securityProfileConfiguration, CertificatePurpose.SIGN, MESSAGE_ID))
                .thenReturn(otherCertificate);

        final boolean truststoreOutdated = dynamicDiscoveryEndpointValidator.isTruststoreOutdatedForLocalKeyPair(localAccessPoint,
                securityProfileConfiguration, MESSAGE_ID);

        assertTrue(truststoreOutdated);
    }

    /**
     * In the normal state the truststore entry is the certificate of the local key pair. A legacy configuration
     * uses one alias and one private key for signing and encryption, so the pair is compared once, not per purpose.
     */
    @Test
    void legacyTruststoreIsComparedOnceWithTheLocalKeyPairCertificate() throws EbMS3Exception {
        when(dynamicDiscoveryCertificateResolver.getLocalKeyPairCertificate(securityProfileConfiguration, CertificatePurpose.SIGN, MESSAGE_ID))
                .thenReturn(accessPointCertificate);

        final boolean truststoreOutdated = dynamicDiscoveryEndpointValidator.isTruststoreOutdatedForLocalKeyPair(localAccessPoint,
                securityProfileConfiguration, MESSAGE_ID);

        assertFalse(truststoreOutdated);
        verify(dynamicDiscoveryCertificateResolver).getLocalKeyPairCertificate(securityProfileConfiguration, CertificatePurpose.SIGN, MESSAGE_ID);
        verify(dynamicDiscoveryCertificateResolver, never()).getLocalKeyPairCertificate(securityProfileConfiguration, CertificatePurpose.ENCRYPT, MESSAGE_ID);
    }

    /** A legacy configuration that only encrypts compares the shared entry with the certificate of the decryption key pair. */
    @Test
    void legacyEncryptionOnlyTruststoreIsComparedWithTheDecryptionKeyPairCertificate() throws EbMS3Exception {
        final SecurityProfileConfiguration encryptionOnlyConfiguration = new SecurityProfileConfiguration()
                .legacyConfiguration(true)
                .signatureEnabled(false)
                .encryptionEnabled(true);
        when(policyService.isNoSecurityPolicy(encryptionOnlyConfiguration)).thenReturn(false);
        when(securityProfileService.getCertificateAliasForPurpose(LOCAL_ACCESS_POINT_NAME, encryptionOnlyConfiguration, CertificatePurpose.ENCRYPT))
                .thenReturn(LOCAL_ACCESS_POINT_NAME);
        when(dynamicDiscoveryCertificateResolver.getLocalKeyPairCertificate(encryptionOnlyConfiguration, CertificatePurpose.ENCRYPT, MESSAGE_ID))
                .thenReturn(otherCertificate);

        final boolean truststoreOutdated = dynamicDiscoveryEndpointValidator.isTruststoreOutdatedForLocalKeyPair(localAccessPoint,
                encryptionOnlyConfiguration, MESSAGE_ID);

        assertTrue(truststoreOutdated);
        verify(dynamicDiscoveryCertificateResolver, never()).getLocalKeyPairCertificate(encryptionOnlyConfiguration, CertificatePurpose.SIGN, MESSAGE_ID);
    }

    /**
     * A configured security profile keeps separate aliases and private keys per purpose. Only the decryption key
     * pair was renewed here, so the ENCRYPT purpose alone reports the outdated truststore.
     */
    @Test
    void profileTruststoreIsOutdatedWhenOnlyTheDecryptionKeyPairHoldsAnotherCertificate() throws EbMS3Exception {
        final SecurityProfileConfiguration profileConfiguration = new SecurityProfileConfiguration()
                .legacyConfiguration(false)
                .signatureEnabled(true)
                .encryptionEnabled(true);
        final String signAlias = LOCAL_ACCESS_POINT_NAME + "_sign";
        final String encryptAlias = LOCAL_ACCESS_POINT_NAME + "_encrypt";
        when(policyService.isNoSecurityPolicy(profileConfiguration)).thenReturn(false);
        when(securityProfileService.getCertificateAliasForPurpose(LOCAL_ACCESS_POINT_NAME, profileConfiguration, CertificatePurpose.SIGN))
                .thenReturn(signAlias);
        when(securityProfileService.getCertificateAliasForPurpose(LOCAL_ACCESS_POINT_NAME, profileConfiguration, CertificatePurpose.ENCRYPT))
                .thenReturn(encryptAlias);
        when(dynamicDiscoveryCertificateResolver.getCertificateFromTruststore(signAlias, MESSAGE_ID)).thenReturn(accessPointCertificate);
        when(dynamicDiscoveryCertificateResolver.getCertificateFromTruststore(encryptAlias, MESSAGE_ID)).thenReturn(accessPointCertificate);
        when(dynamicDiscoveryCertificateResolver.getLocalKeyPairCertificate(profileConfiguration, CertificatePurpose.SIGN, MESSAGE_ID))
                .thenReturn(accessPointCertificate);
        when(dynamicDiscoveryCertificateResolver.getLocalKeyPairCertificate(profileConfiguration, CertificatePurpose.ENCRYPT, MESSAGE_ID))
                .thenReturn(otherCertificate);

        final boolean truststoreOutdated = dynamicDiscoveryEndpointValidator.isTruststoreOutdatedForLocalKeyPair(localAccessPoint,
                profileConfiguration, MESSAGE_ID);

        assertTrue(truststoreOutdated);
    }

    /** Without a local key pair certificate there is nothing to compare, so no renewal is assumed. */
    @Test
    void truststoreIsNotOutdatedWithoutLocalKeyPairCertificate() throws EbMS3Exception {
        when(dynamicDiscoveryCertificateResolver.getLocalKeyPairCertificate(securityProfileConfiguration, CertificatePurpose.SIGN, MESSAGE_ID))
                .thenReturn(null);
        when(dynamicDiscoveryCertificateResolver.getLocalKeyPairCertificate(securityProfileConfiguration, CertificatePurpose.ENCRYPT, MESSAGE_ID))
                .thenReturn(null);

        final boolean truststoreOutdated = dynamicDiscoveryEndpointValidator.isTruststoreOutdatedForLocalKeyPair(localAccessPoint,
                securityProfileConfiguration, MESSAGE_ID);

        assertFalse(truststoreOutdated);
    }

    /** A security policy without signing and encryption uses no certificate, so the keystore is not read. */
    @Test
    void truststoreIsNotComparedWithLocalKeyPairForNoSecurityPolicy() throws EbMS3Exception {
        when(policyService.isNoSecurityPolicy(securityProfileConfiguration)).thenReturn(true);

        final boolean truststoreOutdated = dynamicDiscoveryEndpointValidator.isTruststoreOutdatedForLocalKeyPair(localAccessPoint,
                securityProfileConfiguration, MESSAGE_ID);

        assertFalse(truststoreOutdated);
        verify(dynamicDiscoveryCertificateResolver, never()).getLocalKeyPairCertificate(any(), any(), anyString());
    }

    private EndpointInfo buildEndpointInfo(String url, X509Certificate certificate) {
        return new EndpointInfo("peppol-transport-as4-v2_0", url, Map.of("signature", certificate));
    }

    private PartyEndpointInfo buildPartyEndpointInfo(String url, X509Certificate certificate) {
        return new PartyEndpointInfo(LOCAL_ACCESS_POINT_NAME, certificate, url, null);
    }

}
