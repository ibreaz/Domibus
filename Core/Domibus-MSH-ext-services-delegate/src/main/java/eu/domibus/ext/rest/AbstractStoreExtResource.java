package eu.domibus.ext.rest;

import eu.domibus.api.exceptions.RequestValidationException;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.security.CertificatePurpose;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.util.DateUtil;
import eu.domibus.api.util.MultiPartFileUtil;
import eu.domibus.core.certificate.CertificateHelper;
import eu.domibus.ext.delegate.mapper.DomibusExtMapper;
import eu.domibus.ext.domain.*;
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

public abstract class AbstractStoreExtResource {

    protected interface StoreOps {
        KeyStoreContentInfoDTO downloadStoreContent();

        List<StoreEntryDTO> getStoreEntries();

        void uploadStoreFile(KeyStoreContentInfoDTO contentInfo);

        void addEntry(byte[] fileContent, String sourceStoreType, String password, String alias);

        void removeEntry(String alias);

        String getStoreFileExtension();
    }

    @SuppressWarnings("squid:S2068")
    protected static final String ERROR_MESSAGE_EMPTY_STORE_PASSWORD = "Failed to upload the store file since its password was empty.";

    protected final ExtExceptionHelper extExceptionHelper;
    protected final MultiPartFileUtil multiPartFileUtil;
    protected final DomainContextExtService domainContextExtService;
    protected final DomibusPropertyExtService domibusPropertyExtService;
    protected final SecurityProfileProvider securityProfileProvider;
    protected final DomibusExtMapper domibusExtMapper;
    protected final DomainContextProvider domainContextProvider;
    protected final SecurityProfileService securityProfileService;
    protected final CertificateHelper certificateHelper;

    protected AbstractStoreExtResource(ExtExceptionHelper extExceptionHelper,
                                       MultiPartFileUtil multiPartFileUtil,
                                       DomainContextExtService domainContextExtService,
                                       DomibusPropertyExtService domibusPropertyExtService,
                                       SecurityProfileProvider securityProfileProvider,
                                       DomibusExtMapper domibusExtMapper,
                                       DomainContextProvider domainContextProvider,
                                       SecurityProfileService securityProfileService,
                                       CertificateHelper certificateHelper) {
        this.extExceptionHelper = extExceptionHelper;
        this.multiPartFileUtil = multiPartFileUtil;
        this.domainContextExtService = domainContextExtService;
        this.domibusPropertyExtService = domibusPropertyExtService;
        this.securityProfileProvider = securityProfileProvider;
        this.domibusExtMapper = domibusExtMapper;
        this.domainContextProvider = domainContextProvider;
        this.securityProfileService = securityProfileService;
        this.certificateHelper = certificateHelper;
    }

    @ExceptionHandler(CryptoExtException.class)
    protected ResponseEntity<ErrorDTO> handleStoreExtException(CryptoExtException e) {
        return extExceptionHelper.handleExtException(e);
    }

    protected ResponseEntity<ByteArrayResource> downloadStore() {
        KeyStoreContentInfoDTO info;
        byte[] content;
        try {
            info = getStoreOps().downloadStoreContent();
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

    protected List<StoreEntryDTO> getStoreEntries() {
        return getStoreOps().getStoreEntries();
    }

    protected String uploadStoreFile(MultipartFile storeFile, String password) {
        if (StringUtils.isBlank(password)) {
            throw new RequestValidationException(ERROR_MESSAGE_EMPTY_STORE_PASSWORD);
        }

        byte[] storeFileContent = multiPartFileUtil.validateAndGetFileContent(storeFile);
        KeyStoreContentInfoDTO contentInfo = new KeyStoreContentInfoDTO(getStoreName(), storeFileContent, storeFile.getOriginalFilename(), password);
        getStoreOps().uploadStoreFile(contentInfo);

        return getUploadSuccessMessage();
    }

    protected String addCertificateByParty(MultipartFile certificateFile,
                                           String partyName,
                                           String securityProfile,
                                           CertificatePurposeDTO certificatePurposeDTO) {
        CertificatePurpose certificatePurpose = domibusExtMapper.certificatePurposeDTOToApi(certificatePurposeDTO);
        SecurityProfileConfiguration securityProfileConfiguration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(securityProfile);
        String alias = securityProfileService.getCertificateAliasForPurpose(partyName, securityProfileConfiguration, certificatePurpose);
        return addEntryByAlias(certificateFile, null, alias);
    }

    protected String addEntryByAlias(MultipartFile certificateFile, String password, String alias) {
        if (StringUtils.isBlank(alias)) {
            throw new RequestValidationException("Please provide the alias of the corresponding store entry.");
        }

        byte[] fileContent = multiPartFileUtil.validateAndGetFileContent(certificateFile);
        String sourceStoreType = certificateHelper.getStoreTypeSafely(certificateFile.getOriginalFilename());
        getStoreOps().addEntry(fileContent, sourceStoreType, password, alias);
        return getAddCertificateSuccessMessage(alias);
    }

    protected String removeCertificateByParty(String partyName,
                                              String securityProfile,
                                              CertificatePurposeDTO certificatePurposeDTO) {
        if (securityProfileProvider.areSecurityProfilesDisabled()) {
            return removeEntryByAlias(partyName);
        }
        if (StringUtils.isBlank(securityProfile)) {
            throw new RequestValidationException("The security profile parameter shouldn't be empty because security profiles are enabled for this domain.");
        }
        if (certificatePurposeDTO == null) {
            throw new RequestValidationException("The certificate purpose parameter shouldn't be null because security profiles are enabled for this domain.");
        }
        CertificatePurpose certificatePurpose = domibusExtMapper.certificatePurposeDTOToApi(certificatePurposeDTO);
        SecurityProfileConfiguration securityProfileConfiguration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(securityProfile);
        if (securityProfileConfiguration == null) {
            throw new RequestValidationException("No security profile configuration found with the given code");
        }
        String alias = securityProfileService.getCertificateAliasForPurpose(partyName, securityProfileConfiguration, certificatePurpose);
        return removeEntryByAlias(alias);
    }

    protected String removeEntryByAlias(String alias) {
        getStoreOps().removeEntry(alias);
        return getRemoveEntrySuccessMessage(alias);
    }

    protected String getFileName() {
        String fileName = getStoreName();
        DomainDTO domain = domainContextExtService.getCurrentDomainSafely();
        if (domibusPropertyExtService.isMultiTenantAware() && domain != null) {
            fileName = fileName + "_" + domain.getName();
        }
        fileName = fileName + "_"
                + LocalDateTime.now().format(DateUtil.DEFAULT_FORMATTER)
                + "." + getStoreOps().getStoreFileExtension();
        return fileName;
    }

    protected abstract StoreOps getStoreOps();

    protected abstract String getDownloadErrorMessage();

    protected abstract String getStoreName();

    protected abstract String getUploadSuccessMessage();

    protected abstract String getAddCertificateSuccessMessage(String alias);

    protected abstract String getRemoveEntrySuccessMessage(String alias);
}
