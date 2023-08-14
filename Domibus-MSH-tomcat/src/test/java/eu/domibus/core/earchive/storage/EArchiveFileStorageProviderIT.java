package eu.domibus.core.earchive.storage;

import eu.domibus.AbstractIT;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.multitenancy.DomainContextProvider;
import org.hamcrest.CoreMatchers;
import org.junit.Assert;
import org.junit.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static eu.domibus.api.multitenancy.DomainService.DEFAULT_DOMAIN;
import static org.hamcrest.MatcherAssert.assertThat;

/**
 * @author François Gautier
 * @since 5.0
 */
public class EArchiveFileStorageProviderIT extends AbstractIT {

    @Autowired
    EArchiveFileStorageProvider eArchiveFileStorageProvider;

    @Autowired
    DomainContextProvider domainContextProvider;

    @Test
    public void storageNotAccessible() {
        eArchiveFileStorageProvider.onDomainRemoved(DEFAULT_DOMAIN);
        try {
            eArchiveFileStorageProvider.getCurrentStorage();
            Assert.fail();
        } catch (DomibusCoreException e) {
            assertThat(e.getMessage(), CoreMatchers.containsString(DomibusCoreErrorCode.DOM_001.getErrorCode()));
        }
    }
}
