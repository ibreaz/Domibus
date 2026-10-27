package eu.domibus.core;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.core.crypto.spi.DomainCryptoServiceSpi;
import eu.domibus.core.crypto.spi.DomainSpi;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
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
class DomainCryptoServiceSpiSecurityProfileIT extends AbstractTomcatTestIT {

    @Autowired
    private DomainCryptoServiceSpi domainCryptoServiceSpi;

    @Test
    void invalidSecurityProfileAliasDoesNotLeaveKeyStoreNull() throws KeyStoreException {
        domainCryptoServiceSpi.setDomain(new DomainSpi("default", "default"));

        // init loads the store through DomibusTaskExecutor.submit(Runnable, Domain), which waits for the
        // submitted task, so the store is already published (or the initialization failed) when init returns.
        domainCryptoServiceSpi.init();

        // init must publish the loaded store even when profile-alias validation fails.
        Assertions.assertNotNull(domainCryptoServiceSpi.getKeyStore(),
                "The keystore was not published; see the 'Exception while trying to initialize the domibus keystore' error logged by init()");
        Assertions.assertNotNull(domainCryptoServiceSpi.getCertificateFromKeyStore("nl17770844"));
    }
}
