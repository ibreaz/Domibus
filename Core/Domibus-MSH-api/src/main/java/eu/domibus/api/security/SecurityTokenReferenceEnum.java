package eu.domibus.api.security;

public enum SecurityTokenReferenceEnum {

    ISSUER_SERIAL(SignatureCertificateReferenceType.ISSUER_SERIAL, false),
    BINARY_SECURITY_TOKEN(SignatureCertificateReferenceType.DIRECT_REFERENCE, false),
    PKI_PATH(SignatureCertificateReferenceType.DIRECT_REFERENCE, true),
    SUBJECT_KEY_IDENTIFIER(SignatureCertificateReferenceType.SKIKEY_IDENTIFIER, false);

    final String identifierType;
    final boolean isPkiPath;

    SecurityTokenReferenceEnum(String identifierType, boolean isPkiPath) {
        this.identifierType = identifierType;
        this.isPkiPath = isPkiPath;
    }

    public String getIdentifierType() {
        return identifierType;
    }

    public boolean isPkiPath() {
        return isPkiPath;
    }
}
