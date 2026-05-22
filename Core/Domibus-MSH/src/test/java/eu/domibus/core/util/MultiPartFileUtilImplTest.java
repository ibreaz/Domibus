package eu.domibus.core.util;

import eu.domibus.api.exceptions.RequestValidationException;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

import static org.mockito.Mockito.when;

/**
 * @author Ion Perpegel
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MultiPartFileUtilImplTest {

    @InjectMocks
    MultiPartFileUtilImpl multiPartFileUtil;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Test
    void sanitiseFileUpload_empty(final @Mock MultipartFile file) {

        when(file.isEmpty()).thenReturn(true);

        //tested
        Assertions.assertThrows(RequestValidationException.class, () -> multiPartFileUtil.validateAndGetFileContent(file));
    }

    @Test
    void sanitiseFileUpload_IOException(final @Mock MultipartFile file) throws IOException {

        when(file.isEmpty()).thenReturn(false);

        when(file.getBytes()).thenThrow(new IOException());

        //tested
        Assertions.assertThrows(RequestValidationException.class, () -> multiPartFileUtil.validateAndGetFileContent(file));
    }

    @Test()
    @Disabled("EDELIVERY-16641")
    public void sanitiseFileUpload(final @Mock MultipartFile file) throws IOException {
        byte[] bytes = new byte[]{1, 2, 3};
        when(file.isEmpty()).thenReturn(false);

        //tested
        byte[] result = multiPartFileUtil.validateAndGetFileContent(file);

        Assertions.assertTrue(result == bytes);
    }

}
