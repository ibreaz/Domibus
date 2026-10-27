package eu.domibus.core.earchive.storage;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.spi.earchive.DomibusEArchiveManagerSpi;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_EARCHIVE_ACTIVE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author François Gautier
 * @since 5.2
 */
@ExtendWith(MockitoExtension.class)
class EArchiveFileStorageTest {

    private static final String BASE_LOCATION = "bucket##export/domain1/";

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private DomibusEArchiveManagerSpiProviderImpl domibusEArchiveManagerSpiProvider;

    @Mock
    private DomibusEArchiveManagerSpi domibusEArchiveManagerSpi;

    private final Domain domain = new Domain("domain1", "domain1");

    private EArchiveFileStorage createInitializedStorage() {
        when(domibusPropertyProvider.getProperty(domain, DOMIBUS_EARCHIVE_ACTIVE)).thenReturn("true");
        when(domibusEArchiveManagerSpiProvider.getDomibusEArchiveManagerSpi(domain)).thenReturn(domibusEArchiveManagerSpi);
        when(domibusEArchiveManagerSpi.getAbsoluteEArchiveLocation(domain.getCode(), "")).thenReturn(BASE_LOCATION);

        EArchiveFileStorage storage = new EArchiveFileStorage(domain, domibusPropertyProvider, domibusEArchiveManagerSpiProvider);
        storage.init();
        return storage;
    }

    @Test
    void getEArchiveLocation() {
        EArchiveFileStorage storage = createInitializedStorage();

        assertEquals(BASE_LOCATION, storage.getEArchiveLocation());
    }

    @Test
    void getStreamForStoringPayloadFromBase_providesTheDomainToTheSpi() {
        EArchiveFileStorage storage = createInitializedStorage();

        storage.getStreamForStoringPayloadFromBase("batchId/METS.xml");

        verify(domibusEArchiveManagerSpi).getStreamForStoringFromBase(domain.getCode(), "batchId/METS.xml");
    }

    @Test
    void deleteFolder_providesTheDomainToTheSpi() {
        EArchiveFileStorage storage = createInitializedStorage();

        storage.deleteFolder("batchId");

        verify(domibusEArchiveManagerSpi).deleteFolder(domain.getCode(), "batchId");
    }
}
