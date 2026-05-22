package eu.domibus.core.util;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author Catalin Enache
 * @since 4.1.4
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class FileServiceUtilImplTest {

    public static final String BASE_FILE_NAME = "content.xml";
    @InjectMocks
    FileServiceUtilImpl fileServiceUtil;

    @Test
    public void test_sanitizeFileName() {

        String sanitizedFileName = fileServiceUtil.sanitizeFileName(BASE_FILE_NAME);
        Assertions.assertEquals(BASE_FILE_NAME, sanitizedFileName);

    }

    @Test
    public void test_sanitizeFileName_blank() {

        String sanitizedFileName = fileServiceUtil.sanitizeFileName("");
        Assertions.assertNull(sanitizedFileName);

    }

    @Test
    public void test_sanitizeFileName_path() {

        String sanitizedFileName = fileServiceUtil.sanitizeFileName("./../../../" + BASE_FILE_NAME);
        Assertions.assertEquals(BASE_FILE_NAME, sanitizedFileName);

    }

    @Test
    public void test_sanitizeFileName_path2() {

        String sanitizedFileName = fileServiceUtil.sanitizeFileName("./../../../../..\\..\\" + BASE_FILE_NAME);
        Assertions.assertEquals(BASE_FILE_NAME, sanitizedFileName);
    }

    @Test
    public void test_sanitizeFileName_path3() {

        String sanitizedFileName = fileServiceUtil.sanitizeFileName("../../" + BASE_FILE_NAME);
        Assertions.assertEquals(BASE_FILE_NAME, sanitizedFileName);
    }

    @Test
    public void test_sanitizeFileName_path4() {

        String sanitizedFileName = fileServiceUtil.sanitizeFileName("/../../" + BASE_FILE_NAME);
        Assertions.assertEquals(BASE_FILE_NAME, sanitizedFileName);
    }

    @Test
    public void test_sanitizeFileName_path5() {

        String sanitizedFileName = fileServiceUtil.sanitizeFileName("./folder/" + BASE_FILE_NAME);
        Assertions.assertEquals(BASE_FILE_NAME, sanitizedFileName);
    }

    @Test
    public void test_isXmlMimeType() {
        Assertions.assertTrue(fileServiceUtil.isXmlMimeType("text/xml"));
        Assertions.assertTrue(fileServiceUtil.isXmlMimeType("application/soap+xml"));
        Assertions.assertFalse(fileServiceUtil.isXmlMimeType("application/pdf"));
        Assertions.assertFalse(fileServiceUtil.isXmlMimeType(" "));
    }

}
