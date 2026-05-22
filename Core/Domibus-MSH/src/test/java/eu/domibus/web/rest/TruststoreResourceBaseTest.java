package eu.domibus.web.rest;

import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.exceptions.RequestValidationException;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.*;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.TrustStoreEntry;
import eu.domibus.api.util.MultiPartFileUtil;
import eu.domibus.core.audit.AuditService;
import eu.domibus.core.certificate.CertificateHelper;
import eu.domibus.core.converter.PartyCoreMapper;
import eu.domibus.core.csv.CsvServiceImpl;
import eu.domibus.web.rest.error.ErrorHandlerService;
import eu.domibus.web.rest.ro.TrustStoreRO;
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
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

import static eu.domibus.web.rest.TruststoreResource.ERROR_MESSAGE_EMPTY_TRUSTSTORE_PASSWORD;
import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @since 5.0
 */
@SuppressWarnings("unchecked")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class TruststoreResourceBaseTest {

    @InjectMocks
    TruststoreResourceBase truststoreResourceBase;

    @Mock
    PartyCoreMapper partyCoreConverter;

    @Mock
    CsvServiceImpl csvServiceImpl;

    @Mock
    SecurityProfileService securityProfileService;

    @Mock
    SecurityProfileProvider securityProfileProvider;

    @Mock
    ErrorHandlerService errorHandlerService;

    @Mock
    MultiPartFileUtil multiPartFileUtil;

    @Mock
    private AuditService auditService;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    CertificateHelper certificateHelper;

    @Mock
    KeystorePersistenceService keystorePersistenceService;


    @Test
    public void replaceTruststoreOK(@Mock KeyStoreContentInfo storeInfo) {
        byte[] content = {1, 0, 1};
        String filename = "filename";
        String pass = "pass";
        MultipartFile multiPartFile = new MockMultipartFile("name", filename, "octetstream", content);

        truststoreResourceBase.uploadStore(multiPartFile, pass, true);
        verify(truststoreResourceBase).doUploadStore(storeInfo);
        verify(truststoreResourceBase).doUploadStore(storeInfo);
    }

    @Test
    public void testUploadTruststoreEmpty() {
        MultipartFile emptyFile = new MockMultipartFile("truststore", new byte[]{});
        when(multiPartFileUtil.validateAndGetFileContent(emptyFile)).thenThrow(new RequestValidationException("Failed to upload the truststore file since it was empty."));

        try {
            truststoreResourceBase.uploadStore(emptyFile, "pass", true);
            Assertions.fail();
        } catch (RequestValidationException ex) {
            Assertions.assertTrue(ex.getMessage().contains("Failed to upload the truststore file since it was empty."));
        }
    }

    @Test
    void testUploadTruststoreException(@Mock KeyStoreContentInfo storeInfo) {
        MultipartFile multiPartFile = new MockMultipartFile("filename", new byte[]{1, 0, 1});
        when(truststoreResourceBase.doUploadStore(storeInfo)).thenThrow(new CryptoException("Password is incorrect"));

        Assertions.assertThrows(CryptoException. class, () -> truststoreResourceBase.uploadStore(multiPartFile, "pass", true));
    }

    @Test
    public void testTrustStoreEntries() {
        Date date = new Date();
        List<TrustStoreEntry> trustStoreEntryList = new ArrayList<>();
        TrustStoreEntry trustStoreEntry = new TrustStoreEntry("Name", "Subject", "Issuer", date, date);
        trustStoreEntryList.add(trustStoreEntry);
        when(truststoreResourceBase.doGetStoreEntries()).thenReturn(trustStoreEntryList);
        when(partyCoreConverter.trustStoreEntryListToTrustStoreROList(trustStoreEntryList)).thenReturn(getTestTrustStoreROList(date));

        final List<TrustStoreRO> trustStoreROList = truststoreResourceBase.getTrustStoreEntries();

        Assertions.assertEquals(getTestTrustStoreROList(date), trustStoreROList);
    }

    @Test
    public void testGetCsv() {
        Date date = new Date();
        List<TrustStoreRO> trustStoreROList = getTestTrustStoreROList(date);
        when(truststoreResourceBase.getTrustStoreEntries()).thenReturn(trustStoreROList);
        when(csvServiceImpl.exportToCSV(eq(trustStoreROList), isNull(), anyMap(), anyList())).thenReturn("Name, Subject, Issuer, Valid From, Valid Until" + System.lineSeparator() +
                "Name, Subject, Issuer, " + date + ", " + date + System.lineSeparator());

        final ResponseEntity<String> csv = truststoreResourceBase.getEntriesAsCSV("moduleName");

        Assertions.assertEquals(HttpStatus.OK, csv.getStatusCode());
        Assertions.assertEquals("Name, Subject, Issuer, Valid From, Valid Until" + System.lineSeparator() +
                "Name, Subject, Issuer, " + date + ", " + date + System.lineSeparator(),
                csv.getBody());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void testGetCsv_validationException() {
        Date date = new Date();
        List<TrustStoreRO> trustStoreROList = getTestTrustStoreROList2(date);
        when(truststoreResourceBase.getTrustStoreEntries()).thenReturn(trustStoreROList);
//        when(csvServiceImpl.validateMaxRows(trustStoreROList.size())).thenThrow(new RequestValidationException(""));

        Assertions.assertThrows(RequestValidationException. class, () -> truststoreResourceBase.getEntriesAsCSV("truststore"));
    }

    @Test
    public void uploadTruststoreFile_rejectsWhenNoPasswordProvided(@Mock MultipartFile multipartFile) {
        final String emptyPassword = "";

        try {
            truststoreResourceBase.uploadStore(multipartFile, emptyPassword, true);
            Assertions.fail();
        } catch (RequestValidationException ex) {
            Assertions.assertTrue(ex.getMessage().contains(ERROR_MESSAGE_EMPTY_TRUSTSTORE_PASSWORD), "Should have returned the correct error message");
        }
    }

    @Test
    public void testDownload(@Mock KeyStoreContentInfo contentInfo, @Mock String storeName) {

        final byte[] fileContent = new byte[]{1, 0, 1};
        String fileName = "fileName";
        when(truststoreResourceBase.getTrustStoreContent()).thenReturn(contentInfo);
        when(truststoreResourceBase.getStoreName()).thenReturn(storeName);
        when(truststoreResourceBase.getFileName(any(KeyStoreContentInfo.class))).thenReturn(fileName);

        // When
        ResponseEntity<ByteArrayResource> responseEntity = truststoreResourceBase.downloadTruststoreContent();

        // Then
        validateResponseEntity(responseEntity);
        verify(auditService).addKeystoreDownloadedAudit(storeName);

    }

    @Test
    public void testDownload_MultiTenancy(@Mock KeyStoreContentInfo contentInfo, @Mock String storeName) {

        final byte[] fileContent = new byte[]{1, 0, 1};
        String fileName = "fileName";
        when(truststoreResourceBase.getTrustStoreContent()).thenReturn(contentInfo);
        when(truststoreResourceBase.getStoreName()).thenReturn(storeName);
        when(truststoreResourceBase.getFileName(any(KeyStoreContentInfo.class))).thenReturn(fileName);

        ResponseEntity<ByteArrayResource> responseEntity = truststoreResourceBase.downloadTruststoreContent();

        validateResponseEntity(responseEntity);
        Assertions.assertTrue(responseEntity.getHeaders().getContentDisposition().getFilename().contains(fileName));
        verify(auditService).addKeystoreDownloadedAudit(storeName);

    }

    @Test
    public void getTrustStoreEntries(@Mock MultiDomainCryptoService multiDomainCertificateProvider) {
        List<TrustStoreRO> entries = new ArrayList<>();
        List<TrustStoreEntry> trustStoreEntries = new ArrayList<>();
        when(truststoreResourceBase.doGetStoreEntries()).thenReturn(trustStoreEntries);
        when(partyCoreConverter.trustStoreEntryListToTrustStoreROList(trustStoreEntries)).thenReturn(entries);

        List<TrustStoreRO> res = truststoreResourceBase.getTrustStoreEntries();

        Assertions.assertEquals(entries, res);
    }

    private List<TrustStoreRO> getTestTrustStoreROList(Date date) {
        List<TrustStoreRO> trustStoreROList = new ArrayList<>();
        TrustStoreRO trustStoreRO = new TrustStoreRO();
        trustStoreRO.setName("Name");
        trustStoreRO.setSubject("Subject");
        trustStoreRO.setIssuer("Issuer");
        trustStoreRO.setValidFrom(date);
        trustStoreRO.setValidUntil(date);
        trustStoreROList.add(trustStoreRO);
        return trustStoreROList;
    }

    private List<TrustStoreRO> getTestTrustStoreROList2(Date date) {
        List<TrustStoreRO> trustStoreROList = getTestTrustStoreROList(date);
        TrustStoreRO trustStoreRO = new TrustStoreRO();
        trustStoreRO.setName("Name2");
        trustStoreRO.setSubject("Subject2");
        trustStoreRO.setIssuer("Issuer2");
        trustStoreRO.setValidFrom(date);
        trustStoreRO.setValidUntil(date);
        trustStoreROList.add(trustStoreRO);
        return trustStoreROList;
    }

    private void validateResponseEntity(ResponseEntity<? extends Resource> responseEntity) {
        Assertions.assertNotNull(responseEntity);
        Assertions.assertEquals(HttpStatus.OK, responseEntity.getStatusCode());
        Assertions.assertTrue(Objects.requireNonNull(responseEntity.getHeaders().get("content-disposition")).get(0).contains("attachment; filename="));
        Assertions.assertEquals("Byte array resource [resource loaded from byte array]", Objects.requireNonNull(responseEntity.getBody()).getDescription());
    }
}
