package eu.domibus.web.rest;

import eu.domibus.api.pmode.*;
import eu.domibus.api.util.MultiPartFileUtil;
import eu.domibus.common.model.configuration.ConfigurationRaw;
import eu.domibus.core.audit.AuditService;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.csv.CsvServiceImpl;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.pmode.validation.PModeValidationHelper;
import eu.domibus.web.rest.ro.PModeResponseRO;
import eu.domibus.web.rest.ro.ValidationResponseRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

import static org.mockito.Mockito.*;

/**
 * @author Tiago Miguel
 * @since 3.3
 */
@SuppressWarnings({"unchecked", "ConstantConditions", "ResultOfMethodCallIgnored"})
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PModeResourceTest {

    private static final String PMODE_FILE_HAS_BEEN_SUCCESSFULLY_UPLOADED = "PMode file has been successfully uploaded.";
    public static final byte[] BYTES = "Test".getBytes();
    @InjectMocks
    private PModeResource pModeResource;

    @Mock
    private PModeProvider pModeProvider;

    @Mock
    private DomibusCoreMapper coreMapper;

    @Mock
    private CsvServiceImpl csvServiceImpl;

    @Mock
    private AuditService auditService;

    @Mock
    PModeService pModeService;

    @Mock
    PModeValidationHelper pModeValidationHelper;

    @Mock
    MultiPartFileUtil multiPartFileUtil;

    @Test
    @Disabled("EDELIVERY-16641")
    public void testDownloadPmodes() {
        // Given
        final byte[] byteA = new byte[]{1, 0, 1};

        // When
        ResponseEntity<? extends Resource> responseEntity = pModeResource.downloadPmode("0", true, false);

        // Then
        validateResponseEntity(responseEntity, HttpStatus.OK);
    }

    @Test
    public void testDownloadPModesNoContent() {
        // Given
        final byte[] byteA = new byte[]{};

        // When
        ResponseEntity<? extends Resource> responseEntity = pModeResource.downloadPmode("0", true, false);

        // Then
        validateResponseEntity(responseEntity, HttpStatus.NO_CONTENT);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testDownloadPModesAudit() {
        // Given
        final byte[] byteA = new byte[]{1, 0, 1};
        ResponseEntity<? extends Resource> responseEntity = pModeResource.downloadPmode("0", true, false);
        validateResponseEntity(responseEntity, HttpStatus.OK);
        // add audit must be called
        verify(auditService, never()).addPModeDownloadedAudit(0);

        responseEntity = pModeResource.downloadPmode("0", false, false);
        validateResponseEntity(responseEntity, HttpStatus.OK);
        // add audit must be called
        verify(auditService).addPModeDownloadedAudit(0);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testDownloadPModesArchive() {
        // Given
        final byte[] byteA = new byte[]{1, 0, 1};

        ResponseEntity<? extends Resource> responseEntity = pModeResource.downloadPmode("0", false, true);
        validateResponseEntity(responseEntity, HttpStatus.OK);
        verify(auditService).addPModeArchiveDownloadedAudit(0);
    }

    private void validateResponseEntity(ResponseEntity<? extends Resource> responseEntity, HttpStatus httpStatus) {
        Assertions.assertNotNull(responseEntity);
        Assertions.assertEquals(httpStatus, responseEntity.getStatusCode());
        Assertions.assertEquals("attachment; filename=Pmodes.xml", responseEntity.getHeaders().get("content-disposition").get(0));
        Assertions.assertEquals("Byte array resource [resource loaded from byte array]", responseEntity.getBody().getDescription());
    }

    @Test
    public void testUploadPmodesSuccess() {
        // Given
        MultipartFile file = new MockMultipartFile("filename", new byte[]{1, 0, 1});
        when(pModeValidationHelper.getValidationResponse(new ArrayList<>(), PMODE_FILE_HAS_BEEN_SUCCESSFULLY_UPLOADED)).thenReturn(new ValidationResponseRO(PMODE_FILE_HAS_BEEN_SUCCESSFULLY_UPLOADED));

        // When
        ValidationResponseRO response = pModeResource.uploadPMode(file, "description");

        // Then
        Assertions.assertNotNull(response);
        Assertions.assertEquals(0, response.getIssues().size());
        Assertions.assertEquals(PMODE_FILE_HAS_BEEN_SUCCESSFULLY_UPLOADED, response.getMessage());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testUploadPmodesIssues() {
        // Given
        MultipartFile file = new MockMultipartFile("filename", new byte[]{1, 0, 1});
        List<ValidationIssue> issues = Collections.singletonList(new ValidationIssue("issue1"));
        when(pModeService.updatePModeFile(any(byte[].class), anyString())).thenReturn(issues);
        when(pModeValidationHelper.getValidationResponse(issues, PMODE_FILE_HAS_BEEN_SUCCESSFULLY_UPLOADED)).thenReturn(new ValidationResponseRO(PMODE_FILE_HAS_BEEN_SUCCESSFULLY_UPLOADED, issues));

        // When
        ValidationResponseRO response = pModeResource.uploadPMode(file, "description");

        // Then
        Assertions.assertNotNull(response);
        Assertions.assertEquals(1, response.getIssues().size());
        Assertions.assertEquals("issue1", response.getIssues().get(0).getMessage());
        Assertions.assertEquals(PMODE_FILE_HAS_BEEN_SUCCESSFULLY_UPLOADED, response.getMessage());
    }

    @Test()
    public void testUploadPModesXmlProcessingException() {
        // Given
        MultipartFile file = new MockMultipartFile("filename", new byte[]{1, 0, 1});
        List<ValidationIssue> issues = Collections.singletonList(new ValidationIssue("issue1"));
        when(pModeService.updatePModeFile(any(byte[].class), anyString())).thenThrow(new PModeValidationException(issues));

        // When
        try {
            pModeResource.uploadPMode(file, "description");
        } catch (PModeException ex) {
//         Then
            Assertions.assertTrue(ex instanceof PModeValidationException);
            PModeValidationException pex = (PModeValidationException) ex;
            Assertions.assertEquals(1, pex.getIssues().size());
            Assertions.assertEquals("issue1", pex.getIssues().get(0).getMessage());
        }
    }

    @Test
    public void testDeletePmodesEmptyList() {
        // Given
        final ArrayList<String> emptyList = new ArrayList<>();

        // When
        final ResponseEntity<String> response = pModeResource.deletePModes(emptyList);

        // Then
        Assertions.assertNotNull(response);
        Assertions.assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        Assertions.assertEquals("Failed to delete PModes since the list of ids was empty.", response.getBody());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testDeletePmodesSuccess() {
        // Given
        List<String> stringList = new ArrayList<>();
        stringList.add("1");
        stringList.add("2");

        // When
        final ResponseEntity<String> response = pModeResource.deletePModes(stringList);

        // Then
        Assertions.assertNotNull(response);
        Assertions.assertEquals(HttpStatus.OK, response.getStatusCode());
        Assertions.assertEquals("PModes were deleted\n", response.getBody());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testDeletePmodes_CannotDeleteCurrent() {
        // Given
        List<String> stringList = new ArrayList<>();
        stringList.add("0");
        stringList.add("1");
        stringList.add("2");

        // When
        final ResponseEntity<String> response = pModeResource.deletePModes(stringList);

        // Then
        Assertions.assertNotNull(response);
        Assertions.assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        Assertions.assertEquals("Could not delete current PMode [0]", response.getBody());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testDeletePmodesException() {
        // Given
        final Exception exception = new Exception("Mocked exception");
        List<String> stringList = new ArrayList<>();
        stringList.add("1");
//        when(pModeProvider.removePMode(anyLong())).thenThrow(exception);

        // When
        final ResponseEntity<String> response = pModeResource.deletePModes(stringList);

        // Then
        Assertions.assertNotNull(response);
        Assertions.assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        Assertions.assertEquals("Impossible to delete PModes due to \nMocked exception", response.getBody());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testRestorePmodeNestedException() {
        // Given
        final Exception exception = new Exception(new Exception("Nested mocked exception"));
        when(pModeService.updatePModeFile(any(byte[].class), anyString())).thenThrow(exception);

        // When
        final ValidationResponseRO response;
        try {
            response = pModeResource.restorePmode(1L);
            Assertions.fail();
        } catch (Exception e) {
            //OK
        }

    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testRestorePmodeIssues(@Mock ConfigurationRaw configurationRaw) {
        // Given
        List<ValidationIssue> issues = new ArrayList<>();
        issues.add(new ValidationIssue("issue1"));
        when(pModeProvider.getRawConfiguration(1L)).thenReturn(configurationRaw);
        when(configurationRaw.getConfigurationDate()).thenReturn(new Date());
        when(pModeService.updatePModeFile(eq(BYTES), anyString())).thenReturn(issues);
        when(pModeValidationHelper.getValidationResponse(issues, "PMode file has been successfully restored.")).thenReturn(new ValidationResponseRO("PMode file has been successfully restored. Some issues were detected:", issues));

        // When
        final ValidationResponseRO response = pModeResource.restorePmode(1L);

        // Then
        Assertions.assertEquals("PMode file has been successfully restored. Some issues were detected:", response.getMessage());
        Assertions.assertEquals(1, response.getIssues().size());
    }

    @Test
    public void testPmodeList() {
        // Given
        final Date date = new Date();
        final String username = "username";
        final String description = "description";

        PModeResponseRO pModeResponseRO = new PModeResponseRO();
        pModeResponseRO.setId("1");
        pModeResponseRO.setUsername(username);
        pModeResponseRO.setDescription(description);
        pModeResponseRO.setConfigurationDate(date);
        pModeResponseRO.setCurrent(true);

        ArrayList<PModeResponseRO> pModeResponseROArrayList = new ArrayList<>();
        pModeResponseROArrayList.add(pModeResponseRO);
        when(coreMapper.pModeArchiveInfoListToPModeResponseROList(anyList())).thenReturn(pModeResponseROArrayList);

        // When
        final List<PModeResponseRO> pModeResponseROSGot = pModeResource.pmodeList();

        // Then
        Assertions.assertEquals(1, pModeResponseROSGot.size());
        Assertions.assertEquals("1", pModeResponseRO.getId());
        Assertions.assertEquals(date, pModeResponseRO.getConfigurationDate());
        Assertions.assertEquals(username, pModeResponseRO.getUsername());
        Assertions.assertEquals(description, pModeResponseRO.getDescription());
        Assertions.assertTrue(pModeResponseRO.isCurrent());

    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testGetCsv() {
        // Given
        Date date = new Date();
        List<PModeArchiveInfo> pModeArchiveInfoList = new ArrayList<>();
        PModeArchiveInfo pModeArchiveInfo1 = new PModeArchiveInfo(1, date, "user1", "description1");
        PModeArchiveInfo pModeArchiveInfo2 = new PModeArchiveInfo(2, date, "user2", "description2");
        pModeArchiveInfoList.add(pModeArchiveInfo1);
        pModeArchiveInfoList.add(pModeArchiveInfo2);

        List<PModeResponseRO> pModeResponseROList = new ArrayList<>();
        PModeResponseRO pModeResponseRO1 = new PModeResponseRO(1, date, "user1", "description1");
        PModeResponseRO pModeResponseRO2 = new PModeResponseRO(2, date, "user2", "description2");
        pModeResponseROList.add(pModeResponseRO1);
        pModeResponseROList.add(pModeResponseRO2);
        when(pModeProvider.getRawConfigurationList()).thenReturn(pModeArchiveInfoList);
        when(coreMapper.pModeArchiveInfoListToPModeResponseROList(pModeArchiveInfoList)).thenReturn(pModeResponseROList);
        when(csvServiceImpl.exportToCSV(eq(pModeResponseROList), eq(PModeResponseRO.class), anyMap(), anyList())).thenReturn("Configuration Date, Username, Description" + System.lineSeparator() +
                date + ", user1, description1" + System.lineSeparator() +
                date + ", user2, description2" + System.lineSeparator());

        // When
        final ResponseEntity<String> csv = pModeResource.getCsv();

        // Then
        Assertions.assertEquals(HttpStatus.OK, csv.getStatusCode());
        Assertions.assertEquals("Configuration Date, Username, Description" + System.lineSeparator() +
                date + ", user1, description1" + System.lineSeparator() +
                date + ", user2, description2" + System.lineSeparator(),
                csv.getBody());
    }
}
