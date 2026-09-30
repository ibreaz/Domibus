package eu.domibus.ext.rest;

import eu.domibus.api.exceptions.RequestValidationException;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.util.MultiPartFileUtil;
import eu.domibus.api.validators.SkipWhiteListed;
import eu.domibus.core.certificate.CertificateHelper;
import eu.domibus.ext.delegate.mapper.DomibusExtMapper;
import eu.domibus.ext.domain.CertificatePurposeDTO;
import eu.domibus.ext.domain.KeyStoreContentInfoDTO;
import eu.domibus.ext.domain.StoreEntryDTO;
import eu.domibus.ext.rest.error.ExtExceptionHelper;
import eu.domibus.ext.rest.validator.ValidString;
import eu.domibus.ext.services.DomainContextExtService;
import eu.domibus.ext.services.DomibusPropertyExtService;
import eu.domibus.ext.services.TrustStoreExtService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import java.util.List;

/**
 * Truststore Domibus services.
 * Domibus expose the REST API to upload and get the truststore.
 *
 * @author Soumya Chandran
 * @since 5.1
 */
@Validated
@RestController
@RequestMapping(value = "/ext/truststore")
@SecurityScheme(type = SecuritySchemeType.HTTP, name = "DomibusBasicAuth", scheme = "basic")
@Tag(name = "truststore", description = "Domibus truststore services API")
@PreAuthorize("hasAnyRole('ROLE_ADMIN','ROLE_AP_ADMIN')")
public class TruststoreExtResource extends AbstractStoreExtResource {

    public static final String DOMIBUS_TRUSTSTORE = "domibus.truststore";

    final TrustStoreExtService truststoreExtService;

    private final StoreOps truststoreOps = new StoreOps() {
        @Override
        public KeyStoreContentInfoDTO downloadStoreContent() {
            return truststoreExtService.downloadTruststoreContent();
        }

        @Override
        public List<StoreEntryDTO> getStoreEntries() {
            return truststoreExtService.getTrustStoreEntries();
        }

        @Override
        public void uploadStoreFile(KeyStoreContentInfoDTO contentInfo) {
            truststoreExtService.uploadTruststoreFile(contentInfo);
        }

        @Override
        public void addEntry(byte[] fileContent, String sourceStoreType, String password, String alias) {
            truststoreExtService.addCertificate(fileContent, alias);
        }

        @Override
        public void removeEntry(String alias) {
            truststoreExtService.removeCertificate(alias);
        }

        @Override
        public String getStoreFileExtension() {
            return truststoreExtService.getStoreFileExtension();
        }
    };

    public TruststoreExtResource(TrustStoreExtService truststoreExtService,
                                 ExtExceptionHelper extExceptionHelper,
                                 MultiPartFileUtil multiPartFileUtil,
                                 DomainContextExtService domainContextExtService,
                                 DomibusPropertyExtService domibusPropertyExtService,
                                 SecurityProfileProvider securityProfileProvider,
                                 DomibusExtMapper domibusExtMapper,
                                 DomainContextProvider domainContextProvider,
                                 SecurityProfileService securityProfileService,
                                 CertificateHelper certificateHelper) {
        super(extExceptionHelper, multiPartFileUtil, domainContextExtService, domibusPropertyExtService,
                securityProfileProvider, domibusExtMapper, domainContextProvider, securityProfileService,
                certificateHelper);
        this.truststoreExtService = truststoreExtService;
    }

    @ExceptionHandler(RequestValidationException.class)
    protected ResponseEntity<eu.domibus.ext.domain.ErrorDTO> handleRequestValidationException(RequestValidationException e) {
        return extExceptionHelper.handleExtException(e);
    }

    @Operation(summary = "Download truststore", description = "Upload the truststore file",
            security = @SecurityRequirement(name = "DomibusBasicAuth"))
    @GetMapping(value = "/download", produces = {MediaType.APPLICATION_OCTET_STREAM_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<ByteArrayResource> downloadTrustStore() {
        return super.downloadStore();
    }

    @Operation(summary = "Get truststore entries", description = "Get the truststore details",
            security = @SecurityRequirement(name = "DomibusBasicAuth"))
    @GetMapping(value = {"/entries"})
    public List<StoreEntryDTO> getTruststoreEntries() {
        return super.getStoreEntries();
    }

    @Operation(summary = "Upload truststore", description = "Upload the truststore file",
            security = @SecurityRequirement(name = "DomibusBasicAuth"))
    @PostMapping(consumes = {"multipart/form-data"})
    public String uploadTruststoreFile(
            @RequestPart("file") MultipartFile truststoreFile,
            @SkipWhiteListed @RequestParam("password") String password) {
        return super.uploadStoreFile(truststoreFile, password);
    }

    //TODO: remove with EDELIVERY-11496
    @Operation(summary = "Add Certificate", description = "Add Certificate to the truststore",
            security = @SecurityRequirement(name = "DomibusBasicAuth"))
    @PostMapping(value = "/entries", consumes = {"multipart/form-data"})
    public String addCertificate(@RequestPart("file") MultipartFile certificateFile,
                                 @RequestParam("alias") @ValidString @NotNull String alias) throws RequestValidationException {
        return super.addEntryByAlias(certificateFile, null, alias);
    }

    @Operation(summary = "Add Certificate", description = "Add Certificate to the truststore",
            security = @SecurityRequirement(name = "DomibusBasicAuth"))
    @PostMapping(value = "/certificates", consumes = {"multipart/form-data"})
    public String addCertificate(@RequestPart("file") MultipartFile certificateFile,
                                 @RequestParam("partyName") @ValidString @NotNull String partyName,
                                 @RequestParam("securityProfile") @NotNull String securityProfile,
                                 @RequestParam("certificatePurpose") @NotNull CertificatePurposeDTO certificatePurposeDTO) throws RequestValidationException {
        return super.addCertificateByParty(certificateFile, partyName, securityProfile, certificatePurposeDTO);
    }

    //TODO: remove with EDELIVERY-11496
    @Operation(summary = "Remove Certificate", description = "Remove Certificate from the truststore",
            security = @SecurityRequirement(name = "DomibusBasicAuth"))
    @DeleteMapping(value = "/entries/{alias:.+}")
    public String removeCertificate(@ValidString @PathVariable String alias) throws RequestValidationException {
        return super.removeEntryByAlias(alias);
    }

    @Operation(summary = "Remove Certificate", description = """
            Remove Certificate from the truststore.
            If security profiles are disabled for the current domain then remove the certificate with the alias partyName.
            If security profiles are enabled for the current domain then remove the certificate with the alias partyName_securityProfile_certificatePurpose (e.g. blue_gw_rsa_sign).
            In this case the securityProfile and certificatePurpose are required parameters.
            SecurityProfile is case insensitive.
            """,
            security = @SecurityRequirement(name = "DomibusBasicAuth"))
    @DeleteMapping(value = "/certificates/{partyName:.+}")
    public String removeCertificate(@ValidString @PathVariable String partyName,
                                    @RequestParam(value = "securityProfile", required = false) String securityProfile,
                                    @RequestParam(value = "certificatePurpose", required = false) CertificatePurposeDTO certificatePurposeDTO) throws RequestValidationException {
        return super.removeCertificateByParty(partyName, securityProfile, certificatePurposeDTO);
    }

    @Override
    protected String getDownloadErrorMessage() {
        return "Could not download truststore.";
    }

    @Override
    protected String getStoreName() {
        return DOMIBUS_TRUSTSTORE;
    }

    @Override
    protected StoreOps getStoreOps() {
        return truststoreOps;
    }

    @Override
    protected String getUploadSuccessMessage() {
        return "Truststore file has been successfully replaced.";
    }

    @Override
    protected String getAddCertificateSuccessMessage(String alias) {
        return "Certificate [" + alias + "] has been successfully added to the truststore.";
    }

    @Override
    protected String getRemoveEntrySuccessMessage(String alias) {
        return "Certificate [" + alias + "] has been successfully removed from the truststore.";
    }
}
