package eu.domibus.core.earchive.storage;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.util.file.FileSystemUtil;
import mockit.Expectations;
import mockit.Injectable;
import mockit.Tested;
import mockit.integration.junit5.JMockitExtension;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.io.File;
import java.nio.file.Path;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_EARCHIVE_ACTIVE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_EARCHIVE_STORAGE_LOCATION;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * @author François Gautier
 * @since 5.0
 */
@ExtendWith(JMockitExtension.class)
public class EArchiveFileStorageTest {

    public static final String LOCATION = "D:\\domibus_tomcat\\domibus_blue\\domibus\\payload_storage";
    @Injectable
    DomibusPropertyProvider domibusPropertyProvider;
    @Injectable
    FileSystemUtil fileSystemUtil;

    @Tested
    EArchiveFileStorage eArchiveFileStorage;

    @Test
    void init(@Injectable Domain domain, @Injectable Path path) {

        new Expectations() {{
            domibusPropertyProvider.getProperty(domain, DOMIBUS_EARCHIVE_ACTIVE);
            result = true;

            domibusPropertyProvider.getProperty(domain, DOMIBUS_EARCHIVE_STORAGE_LOCATION);
            result = LOCATION;

            fileSystemUtil.createLocation(LOCATION);
            result = path;

            path.toFile();
            result = new File("");
        }};

        eArchiveFileStorage.init();
    }

    @Test
    void init_error(@Injectable Domain domain) {

        new Expectations() {{
            domibusPropertyProvider.getProperty(domain, DOMIBUS_EARCHIVE_ACTIVE);
            result = true;

            domibusPropertyProvider.getProperty(domain, DOMIBUS_EARCHIVE_STORAGE_LOCATION);
            result = null;

        }};

        try {
            eArchiveFileStorage.init();
            fail();
        } catch (Exception e) {
            //OK
        }
    }

    @Test
    void init_error2(@Injectable Domain domain) {


        new Expectations() {{
            domibusPropertyProvider.getProperty(domain, DOMIBUS_EARCHIVE_ACTIVE);
            result = true;

            domibusPropertyProvider.getProperty(domain, DOMIBUS_EARCHIVE_STORAGE_LOCATION);
            result = LOCATION;

            fileSystemUtil.createLocation(LOCATION);
            result = null;

        }};

        try {
            eArchiveFileStorage.init();
            fail();
        } catch (Exception e) {
            //OK
        }
    }

    @Test
    void getStorageDirectory(@Injectable Domain domain) {
        Assertions.assertNull(eArchiveFileStorage.getStorageDirectory());
    }

}
