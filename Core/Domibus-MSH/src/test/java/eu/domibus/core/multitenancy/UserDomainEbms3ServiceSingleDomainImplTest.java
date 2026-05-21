package eu.domibus.core.multitenancy;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class UserDomainEbms3ServiceSingleDomainImplTest {

    @InjectMocks
    UserDomainServiceSingleDomainImpl userDomainServiceSingleDomainImpl;

    @Test
    public void getDomainForUser() {
        String domainCode = userDomainServiceSingleDomainImpl.getDomainForUser("user1");
        Assertions.assertEquals("default", domainCode);
    }

    @Test
    public void getPreferredDomainForUser() {
        String domainCode = userDomainServiceSingleDomainImpl.getPreferredDomainForUser("user1");
        Assertions.assertEquals("default", domainCode);
    }

}
