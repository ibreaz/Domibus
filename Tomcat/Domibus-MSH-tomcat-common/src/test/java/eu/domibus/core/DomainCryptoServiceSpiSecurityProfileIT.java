package eu.domibus.core;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.core.crypto.spi.DomainCryptoServiceSpi;
import eu.domibus.core.crypto.spi.DomainSpi;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import java.security.KeyStoreException;

@TestPropertySource(properties = {
        "domibus.security.keystore.location=${domibus.config.location}/domains/default/keystores/legacy_security_profile_alias.p12",
        "domibus.security.keystore.type=PKCS12",
        "domibus.security.keystore.password=test123",
        "domibus.security.profiles.active=true",
        "domibus.security.profile.rsa.enabled=true",
        "domibus.security.profile.rsa.signature.enabled=true",
        "domibus.security.profile.rsa.key.private.sign.alias=nl17770844",
        "domibus.security.profile.rsa.key.private.sign.password=test123",
        "domibus.security.profile.rsa.key.private.sign.type=RSA",
        "domibus.security.profile.rsa.encryption.enabled=false",
        "default.domibus.security.keystore.location=${domibus.config.location}/domains/default/keystores/legacy_security_profile_alias.p12",
        "default.domibus.security.keystore.type=PKCS12",
        "default.domibus.security.keystore.password=test123",
        "default.domibus.security.profiles.active=true",
        "default.domibus.security.profile.rsa.enabled=true",
        "default.domibus.security.profile.rsa.signature.enabled=true",
        "default.domibus.security.profile.rsa.key.private.sign.alias=nl17770844",
        "default.domibus.security.profile.rsa.key.private.sign.password=test123",
        "default.domibus.security.profile.rsa.key.private.sign.type=RSA",
        "default.domibus.security.profile.rsa.encryption.enabled=false"
})
    @DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DomainCryptoServiceSpiSecurityProfileIT extends AbstractTomcatTestIT {

    @Autowired
    private DomainCryptoServiceSpi domainCryptoServiceSpi;

    @Test
    void legacySecurityProfileAliasKeepsKeyStoreAvailable() throws KeyStoreException {
        domainCryptoServiceSpi.setDomain(new DomainSpi("default", "default"));
        domainCryptoServiceSpi.init();

        Assertions.assertNotNull(domainCryptoServiceSpi.getKeyStore());
        Assertions.assertNotNull(domainCryptoServiceSpi.getCertificateFromKeyStore("nl17770844"));
    }
}