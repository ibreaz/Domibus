package eu.domibus.ext.rest;

import eu.domibus.api.exceptions.RequestValidationException;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.security.CertificatePurpose;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.util.DateUtil;
import eu.domibus.api.util.MultiPartFileUtil;
import eu.domibus.ext.delegate.mapper.DomibusExtMapper;
import eu.domibus.ext.domain.CertificatePurposeDTO;
import eu.domibus.ext.domain.DomainDTO;
import eu.domibus.ext.domain.ErrorDTO;
import eu.domibus.ext.domain.KeyStoreContentInfoDTO;
import eu.domibus.ext.domain.TrustStoreDTO;
import eu.domibus.ext.exceptions.CryptoExtException;
import eu.domibus.ext.rest.error.ExtExceptionHelper;
import eu.domibus.ext.services.DomainContextExtService;
import eu.domibus.ext.services.DomibusPropertyExtService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.List;

public abstract class AbstractTruststoreExtResource {

    protected interface TruststoreOps {
        KeyStoreContentInfoDTO downloadTruststoreContent();

        List<TrustStoreDTO> getTrustStoreEntries();

        void uploadTruststoreFile(KeyStoreContentInfoDTO contentInfo);

        void addCertificate(byte[] fileContent, String alias);

        void removeCertificate(String alias);

        String getStoreFileExtension();
    }

    @SuppressWarnings("squid:S2068")
    protected static final String ERROR_MESSAGE_EMPTY_TRUSTSTORE_PASSWORD = "Failed to upload the truststoreFile file since its password was empty.";

    protected final ExtExceptionHelper extExceptionHelper;
    protected final MultiPartFileUtil multiPartFileUtil;
    protected final DomainContextExtService domainContextExtService;
    protected final DomibusPropertyExtService domibusPropertyExtService;
    protected final SecurityProfileProvider securityProfileProvider;
    protected final DomibusExtMapper domibusExtMapper;
    protected final DomainContextProvider domainContextProvider;
    protected final SecurityProfileService securityProfileService;

    protected AbstractTruststoreExtResource(ExtExceptionHelper extExceptionHelper,
                                            MultiPartFileUtil multiPartFileUtil,
                                            DomainContextExtService domainContextExtService,
                                            DomibusPropertyExtService domibusPropertyExtService,
                                            SecurityProfileProvider securityProfileProvider,
                                            DomibusExtMapper domibusExtMapper,
                                            DomainContextProvider domainContextProvider,
                                            SecurityProfileService securityProfileService) {
        this.extExceptionHelper = extExceptionHelper;
        this.multiPartFileUtil = multiPartFileUtil;
        this.domainContextExtService = domainContextExtService;
        this.domibusPropertyExtService = domibusPropertyExtService;
        this.securityProfileProvider = securityProfileProvider;
        this.domibusExtMapper = domibusExtMapper;
        this.domainContextProvider = domainContextProvider;
        this.securityProfileService = securityProfileService;
    }

    @ExceptionHandler(CryptoExtException.class)
    protected ResponseEntity<ErrorDTO> handleTrustStoreExtException(CryptoExtException e) {
        return extExceptionHelper.handleExtException(e);
    }

    protected ResponseEntity<ByteArrayResource> downloadTrustStore() {
        KeyStoreContentInfoDTO info;
        byte[] content;
        try {
            info = getTruststoreOps().downloadTruststoreContent();
            content = info.getContent();
        } catch (Exception exception) {
            throw new CryptoExtException(getDownloadErrorMessage(), exception);
        }

        HttpStatus status = HttpStatus.OK;
        if (content.length == 0) {
            status = HttpStatus.NO_CONTENT;
        }
        return ResponseEntity.status(status)
                .contentType(MediaType.parseMediaType("application/octet-stream"))
                .header("content-disposition", "attachment; filename=" + getFileName())
                .body(new ByteArrayResource(content));
    }

    protected List<TrustStoreDTO> getTruststoreEntries() {
        return getTruststoreOps().getTrustStoreEntries();
    }

    protected String uploadTruststoreFile(MultipartFile truststoreFile, String password) {
        if (StringUtils.isBlank(password)) {
            throw new RequestValidationException(ERROR_MESSAGE_EMPTY_TRUSTSTORE_PASSWORD);
        }

        byte[] truststoreFileContent = multiPartFileUtil.validateAndGetFileContent(truststoreFile);
        KeyStoreContentInfoDTO contentInfo = new KeyStoreContentInfoDTO(getStoreName(), truststoreFileContent, truststoreFile.getOriginalFilename(), password);
        getTruststoreOps().uploadTruststoreFile(contentInfo);

        return getUploadSuccessMessage();
    }

    protected String addCertificateByParty(MultipartFile certificateFile,
                                           String partyName,
                                           String securityProfile,
                                           CertificatePurposeDTO certificatePurposeDTO) {
        CertificatePurpose certificatePurpose = domibusExtMapper.certificatePurposeDTOToApi(certificatePurposeDTO);
        SecurityProfileConfiguration securityProfileConfiguration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(securityProfile);
        String alias = securityProfileService.getCertificateAliasForPurpose(partyName, securityProfileConfiguration, certificatePurpose);
        return addCertificateByAlias(certificateFile, alias);
    }

    protected String addCertificateByAlias(MultipartFile certificateFile, String alias) {
        if (StringUtils.isBlank(alias)) {
            throw new RequestValidationException("Please provide an alias for the certificate.");
        }

        byte[] fileContent = multiPartFileUtil.validateAndGetFileContent(certificateFile);
    getTruststoreOps().addCertificate(fileContent, alias);
        return getAddCertificateSuccessMessage(alias);
    }

    protected String removeCertificateByParty(String partyName,
                                              String securityProfile,
                                              CertificatePurposeDTO certificatePurposeDTO) {
        CertificatePurpose certificatePurpose = domibusExtMapper.certificatePurposeDTOToApi(certificatePurposeDTO);
        SecurityProfileConfiguration securityProfileConfiguration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(securityProfile);
        String alias = securityProfileService.getCertificateAliasForPurpose(partyName, securityProfileConfiguration, certificatePurpose);
        return removeCertificateByAlias(alias);
    }

    protected String removeCertificateByAlias(String alias) {
        getTruststoreOps().removeCertificate(alias);
        return getRemoveCertificateSuccessMessage(alias);
    }

    protected String getFileName() {
        String fileName = getStoreName();
        DomainDTO domain = domainContextExtService.getCurrentDomainSafely();
        if (domibusPropertyExtService.isMultiTenantAware() && domain != null) {
            fileName = fileName + "_" + domain.getName();
        }
        fileName = fileName + "_"
                + LocalDateTime.now().format(DateUtil.DEFAULT_FORMATTER)
                + "." + getTruststoreOps().getStoreFileExtension();
        return fileName;
    }

    protected abstract TruststoreOps getTruststoreOps();

    protected abstract String getDownloadErrorMessage();

    protected abstract String getStoreName();

    protected abstract String getUploadSuccessMessage();

    protected abstract String getAddCertificateSuccessMessage(String alias);

    protected abstract String getRemoveCertificateSuccessMessage(String alias);
}