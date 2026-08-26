package eu.domibus.ext.rest;

import eu.domibus.api.exceptions.RequestValidationException;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.util.MultiPartFileUtil;
import eu.domibus.api.validators.SkipWhiteListed;
import eu.domibus.ext.delegate.mapper.DomibusExtMapper;
import eu.domibus.ext.domain.CertificatePurposeDTO;
import eu.domibus.ext.domain.KeyStoreContentInfoDTO;
import eu.domibus.ext.domain.TrustStoreDTO;
import eu.domibus.ext.rest.error.ExtExceptionHelper;
import eu.domibus.ext.rest.validator.ValidString;
import eu.domibus.ext.services.DomainContextExtService;
import eu.domibus.ext.services.DomibusPropertyExtService;
import eu.domibus.ext.services.KeyStoreExtService;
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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * Keystore Domibus services.
 * Domibus exposes the REST API to download, list, upload and manage the certificates of the keystore.
 *
 * @author Ionut Breaz
 * @since 5.2.2
 */
@Validated
@RestController
@RequestMapping(value = "/ext/keystore")
@SecurityScheme(type = SecuritySchemeType.HTTP, name = "DomibusBasicAuth", scheme = "basic")
@Tag(name = "keystore", description = "Domibus keystore services API")
@PreAuthorize("hasAnyRole('ROLE_ADMIN','ROLE_AP_ADMIN')")
public class KeystoreExtResource extends AbstractTruststoreExtResource {

    public static final String DOMIBUS_KEYSTORE = "domibus.keystore";

    final KeyStoreExtService keystoreExtService;

    private final TruststoreOps keystoreOps = new TruststoreOps() {
        @Override
        public KeyStoreContentInfoDTO downloadTruststoreContent() {
            return keystoreExtService.downloadKeystoreContent();
        }

        @Override
        public List<TrustStoreDTO> getTrustStoreEntries() {
            return keystoreExtService.getKeyStoreEntries();
        }

        @Override
        public void uploadTruststoreFile(KeyStoreContentInfoDTO contentInfo) {
            keystoreExtService.uploadKeystoreFile(contentInfo);
        }

        @Override
        public void addCertificate(byte[] fileContent, String alias) {
            keystoreExtService.addCertificate(fileContent, alias);
        }

        @Override
        public void removeCertificate(String alias) {
            keystoreExtService.removeCertificate(alias);
        }

        @Override
        public String getStoreFileExtension() {
            return keystoreExtService.getStoreFileExtension();
        }
    };

    public KeystoreExtResource(KeyStoreExtService keystoreExtService,
                               ExtExceptionHelper extExceptionHelper,
                               MultiPartFileUtil multiPartFileUtil,
                               DomainContextExtService domainContextExtService,
                               DomibusPropertyExtService domibusPropertyExtService,
                               SecurityProfileProvider securityProfileProvider,
                               DomibusExtMapper domibusExtMapper,
                               DomainContextProvider domainContextProvider,
                               SecurityProfileService securityProfileService) {
        super(extExceptionHelper, multiPartFileUtil, domainContextExtService, domibusPropertyExtService,
                securityProfileProvider, domibusExtMapper, domainContextProvider, securityProfileService);
        this.keystoreExtService = keystoreExtService;
    }

    @ExceptionHandler(RequestValidationException.class)
    protected ResponseEntity<eu.domibus.ext.domain.ErrorDTO> handleRequestValidationException(RequestValidationException e) {
        return extExceptionHelper.handleExtException(e);
    }

    @Operation(summary = "Download keystore", description = "Download the keystore file",
            security = @SecurityRequirement(name = "DomibusBasicAuth"))
    @GetMapping(value = "/download", produces = {MediaType.APPLICATION_OCTET_STREAM_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<ByteArrayResource> downloadKeyStore() {
        return super.downloadTrustStore();
    }

    @Operation(summary = "Get keystore entries", description = "Get the keystore details",
            security = @SecurityRequirement(name = "DomibusBasicAuth"))
    @GetMapping(value = {"/entries"})
    public List<TrustStoreDTO> getKeystoreEntries() {
        return super.getTruststoreEntries();
    }

    @Operation(summary = "Upload keystore", description = "Upload the keystore file",
            security = @SecurityRequirement(name = "DomibusBasicAuth"))
    @PostMapping(consumes = {"multipart/form-data"})
    public String uploadKeystoreFile(
            @RequestPart("file") MultipartFile keystoreFile,
            @SkipWhiteListed @RequestParam("password") String password) {
        return super.uploadTruststoreFile(keystoreFile, password);
    }

    @Operation(summary = "Add Certificate", description = "Add Certificate to the keystore",
            security = @SecurityRequirement(name = "DomibusBasicAuth"))
    @PostMapping(value = "/entries", consumes = {"multipart/form-data"})
    public String addCertificate(@RequestPart("file") MultipartFile certificateFile,
                                 @RequestParam("alias") @ValidString @NotNull String alias) throws RequestValidationException {
        return super.addCertificateByAlias(certificateFile, alias);
    }

    @Operation(summary = "Add Certificate", description = "Add Certificate to the keystore",
            security = @SecurityRequirement(name = "DomibusBasicAuth"))
    @PostMapping(value = "/certificates", consumes = {"multipart/form-data"})
    public String addCertificate(@RequestPart("file") MultipartFile certificateFile,
                                 @RequestParam("partyName") @ValidString @NotNull String partyName,
                                 @RequestParam("securityProfile") @NotNull String securityProfile,
                                 @RequestParam("certificatePurpose") @NotNull CertificatePurposeDTO certificatePurposeDTO) throws RequestValidationException {
        return super.addCertificateByParty(certificateFile, partyName, securityProfile, certificatePurposeDTO);
    }

    @Operation(summary = "Remove Certificate", description = "Remove Certificate from the keystore",
            security = @SecurityRequirement(name = "DomibusBasicAuth"))
    @DeleteMapping(value = "/entries/{alias:.+}")
    public String removeCertificate(@ValidString @PathVariable(name = "alias") String alias) throws RequestValidationException {
        return super.removeCertificateByAlias(alias);
    }

    @Operation(summary = "Remove Certificate", description = "Remove Certificate from the keystore",
            security = @SecurityRequirement(name = "DomibusBasicAuth"))
    @DeleteMapping(value = "/certificates/{partyName:.+}")
    public String removeCertificate(@ValidString @PathVariable(name = "partyName") String partyName,
                                    @RequestParam("securityProfile") @NotNull String securityProfile,
                                    @RequestParam("certificatePurpose") @NotNull CertificatePurposeDTO certificatePurposeDTO) throws RequestValidationException {
        return super.removeCertificateByParty(partyName, securityProfile, certificatePurposeDTO);
    }

    @Override
    protected String getDownloadErrorMessage() {
        return "Could not download keystore.";
    }

    @Override
    protected String getStoreName() {
        return DOMIBUS_KEYSTORE;
    }

    @Override
    protected TruststoreOps getTruststoreOps() {
        return keystoreOps;
    }

    @Override
    protected String getUploadSuccessMessage() {
        return "Keystore file has been successfully replaced.";
    }

    @Override
    protected String getAddCertificateSuccessMessage(String alias) {
        return "Certificate [" + alias + "] has been successfully added to the keystore.";
    }

    @Override
    protected String getRemoveCertificateSuccessMessage(String alias) {
        return "Certificate [" + alias + "] has been successfully removed from the keystore.";
    }
}
