package eu.domibus.ext.rest;

import eu.domibus.ext.delegate.mapper.PModeExtMapper;
import eu.domibus.ext.domain.PModeArchiveInfoDTO;
import eu.domibus.ext.exceptions.PModeExtException;
import eu.domibus.ext.rest.error.ExtExceptionHelper;
import eu.domibus.ext.services.PModeExtService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Catalin Enache
 * @since 4.1.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class PModeFileExtResourceTest {

    @InjectMocks
    PModeFileExtResource pModeFileExtResource;

    @Mock
    PModeExtService pModeExtService;

    @Mock
    PModeExtMapper pModeExtMapper;

    @Mock
    ExtExceptionHelper extExceptionHelper;

    @Test
    public void test_downloadPMode() {
        final int pModeId = 1;

        final byte[] bytes = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n".getBytes(StandardCharsets.UTF_8);

        //tested method
        final ResponseEntity<ByteArrayResource> response = pModeFileExtResource.downloadPMode(pModeId);
        Assertions.assertNotNull(response);
//        ResponseEntity.status(HttpStatus.OK).
//                contentType(MediaType.parseMediaType(MediaType.APPLICATION_XML_VALUE))
//                .header("content-disposition", "attachment; filename=Pmodes.xml")
//                .body((ByteArrayResource) any);
    }

    @Test
    public void test_downloadPMode_NoContent() {
        final int pModeId = 1;

        final byte[] bytes = "".getBytes(StandardCharsets.UTF_8);

        //tested method
        final ResponseEntity<ByteArrayResource> response = pModeFileExtResource.downloadPMode(pModeId);
        Assertions.assertNotNull(response);
//        ResponseEntity.status(HttpStatus.NO_CONTENT).
//                contentType(MediaType.parseMediaType(MediaType.APPLICATION_XML_VALUE))
//                .header("content-disposition", "attachment; filename=Pmodes.xml")
//                .body((ByteArrayResource) any);
    }

    @Test
    public void test_GetCurrentPMode(final @Mock PModeArchiveInfoDTO pModeArchiveInfoDTO) {

        final int pModeId = 2;

        when(pModeExtService.getCurrentPmode()).thenReturn(pModeArchiveInfoDTO);

//        when(pModeArchiveInfoDTO.getId()).thenReturn(pModeId);

        //tested method
        final PModeArchiveInfoDTO result = pModeFileExtResource.getCurrentPMode();
        Assertions.assertNotNull(result);
        Assertions.assertEquals(pModeId, result.getId());

    }

    @Test
    public void test_uploadPMode(final @Mock MultipartFile pModeFile) {
        final String description = "test upload";
        final List<String> uploadResult = new ArrayList<>();
//        when(pModeExtService.updatePModeFile(pModeFile, description)).thenReturn(uploadResult);

        //tested
        pModeFileExtResource.uploadPMode(pModeFile, description);
    }

    @Test
    public void test_handlePartyExtServiceException() {

        //tested method
        PModeExtException e = new PModeExtException("");
        pModeFileExtResource.handlePModeExtException(e);
        verify(extExceptionHelper).handleExtException(e);
    }
}
