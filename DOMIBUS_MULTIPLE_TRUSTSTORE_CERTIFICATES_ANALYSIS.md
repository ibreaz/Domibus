# Multiple truststore certificates in Domibus

## 1. Purpose

This document proposes support for certificate rollover in the Domibus AS4 truststore. It is aligned with the [Domibus 5.2.1 Security Profiles documentation](https://docs.edelivery.tech.ec.europa.eu/domibus/5.2.1/#_security_profiles).

The proposal covers single-tenancy Domibus with security profiles either disabled or enabled. It allows several public certificate versions for one remote party and:

- selects only certificates belonging to the applicable security profile and purpose;
- evaluates each certificate's X.509 validity period;
- optionally forces an outbound encryption certificate during a PMode selection interval;
- accepts the appropriate valid signing certificates for incoming messages.

The configuration remains under each PMode party. No certificate-rollover properties are added to `domibus.properties`.

## 2. Scope

### 2.1 In scope

- multiple AS4 truststore certificates for one PMode party;
- legacy operation with `domibus.security.profiles.active=false`;
- profile-aware static-discovery operation with `domibus.security.profiles.active=true`;
- independent rollover mappings for every security profile supported by a party;
- separate `SIGN` and `ENCRYPT` certificate groups within each profile;
- automatic selection based on X.509 validity;
- optional outbound selection intervals configured in the PMode;
- incoming signing-certificate authorization;
- backwards compatibility with existing aliases and PModes.

### 2.2 Out of scope

- multiple local private keys or local signing/decryption key rollover;
- multi-tenancy;
- dynamic-discovery certificate rollover;
- TLS MSH and TLS Generic truststores;
- changes to security-profile algorithms or WS-Security policies;
- time-restricted acceptance of incoming signing certificates.

The existing keystore, truststore, private-key, and security-profile properties remain unchanged.

### 2.3 Domibus 5.2.1 configuration baseline

The proposal builds on, and does not replace, the following documented behaviour:

- security profiles are activated globally with `domibus.security.profiles.active=true`;
- an individual profile is enabled with `domibus.security.profile.<profile>.enabled=true`;
- profile signing and encryption are independently enabled with `domibus.security.profile.<profile>.signature.enabled` and `domibus.security.profile.<profile>.encryption.enabled`;
- in Domibus 5.2.1, `rsa` is the only implemented profile; references to additional profiles in this document describe schema extensibility, not an additional 5.2.1 capability;
- for static discovery, the leg selects a profile through `<security profile="rsa">`;
- a receiver `<party securityProfile="rsa">` may override the leg profile for outbound messages;
- profile properties configure algorithms and the local private aliases used for signing and decryption;
- remote public truststore certificates follow `<party>_<profile>_encrypt` and `<party>_<profile>_sign`.

For example, `domibus.security.profile.rsa.key.private.sign.alias` and `domibus.security.profile.rsa.key.private.decrypt.alias` continue to identify local keystore keys. They must not be reused to configure remote rollover aliases. The versioned remote-alias bindings belong to the PMode party because they describe a static relationship with that remote party.

The new PMode certificate entries proposed below bind versioned physical truststore aliases to a party, security-profile code, and certificate purpose. They neither inherit from nor replace `party/@securityProfile`, and they do not activate a profile. A party may therefore contain simultaneous RSA, ECDSA, and future-profile certificate sets when those profiles are implemented and enabled. The existing party-over-leg profile-selection rules remain unchanged whether or not `<truststoreCertificates>` is present.

Dynamic discovery continues selecting a profile from the SMP transport profile and the configured profile order. Dynamically created parties and SMP-provided certificates do not use the static PMode rollover entries in this proposal.

## 3. Current behaviour

### 3.1 Current aliases

`SecurityProfileServiceImpl#getCertificateAliasForPurpose` derives one exact alias.

When security profiles are disabled:

```text
<party>
```

Example:

```text
red_gw
```

When security profiles are enabled:

```text
<party>_<security-profile-code>_<purpose>
```

Examples:

```text
red_gw_rsa_sign
red_gw_rsa_encrypt
```

Each exact alias resolves to one truststore entry. A Java `KeyStore` cannot contain several certificates under the same exact alias, so replacing a certificate overwrites the previous version.

### 3.2 Current outbound selection

For an outgoing UserMessage:

1. `AbstractUserMessageSender#getSecurityProfile` obtains the profile from the receiver party's optional `securityProfile` override, then from the leg's `security/@profile`; a blank result is handled as the default RSA configuration for backwards compatibility.
2. `SecurityProfileProviderImpl#getSecurityProfileConfigurationWithRSAAsDefault` returns the applicable `SecurityProfileConfiguration`.
3. `MessageExchangeServiceImpl#verifyReceiverCertificate` calls `SecurityProfileServiceImpl#getCertificateAliasForPurpose` with purpose `ENCRYPT` and validates that exact alias.
4. `SetPolicyOutInterceptor#setSecurityPropertiesOnMessage` independently derives the same exact alias and sets it as WSS4J's `ENCRYPTION_USER`.

There is no certificate-version or validity-based selection before the exact alias is chosen.

### 3.3 Current incoming UserMessage authorization

For an incoming UserMessage:

1. `SetPolicyInServerInterceptor#handleMessage` calls `SoapService#getMessageWithSecurityProfileMetadata` to extract the ebMS message and WS-Security metadata.
2. `SetPolicyInServerInterceptor#getSecurityProfile` delegates to `SecurityProfileProviderImpl#determineSecurityProfile`, which matches that metadata against the configured profiles.
3. `AbstractIncomingMessageHandler#processMessage` obtains the same profile from the retained metadata and passes it to `IncomingUserMessageHandler#processMessage`.
4. `IncomingUserMessageHandler#processMessage` calls `AuthorizationServiceImpl#authorizeUserMessage` with the detected profile.
5. `AuthorizationServiceImpl#getCertificateTrust` obtains the certificate chain through `getCertificatesFromSoapMessage` and uses `CertificateService#extractLeafCertificateFromChain` to identify the signing certificate.
6. `AuthorizationServiceDelegate#authorize` reads `UserMessage#getPartyInfo().getFrom().getFromPartyId()`.
7. `PModeDefaultService#findPartyName`, delegating to `CachingPModeProvider#findPartyName`, maps the PartyId value and type to the PMode party name.
8. `AuthorizationServiceDelegate#authorize` converts the profile to `SecurityProfileDTO` and passes it with the resolved party name to `DefaultAuthorizationServiceSpiImpl#authorize`.
9. `SecurityProfileProviderImpl#getSecurityProfileConfigurationWithRSAAsDefault` obtains the applicable profile configuration.
10. `SecurityProfileServiceImpl#getCertificateAliasForPurpose` derives the exact `SIGN` alias.
11. `DefaultAuthorizationServiceSpiImpl#doAuthorize` calls `authorizeAgainstTruststoreAlias`.
12. When `domibus.sender.trust.validation.truststore_alias=true` and dynamic discovery is not in use, `authorizeAgainstTruststoreAlias` loads one certificate through `MultiDomainCryptoServiceImpl#getCertificateFromTruststore`, ultimately calling `DefaultDomainCryptoServiceSpiImpl#getCertificateFromTrustStore`.
13. `authorizeAgainstTruststoreAlias` performs the actual equality check with `signingCertificate.equals(cert)`.
14. `doAuthorize` then invokes:
    - `authorizeAgainstCertificateSubjectExpression`;
    - `authorizeAgainstCertificateCNMatch`;
    - `authorizeAgainstCertificatePolicyMatch`.

The alias is the party name when profiles are disabled and `<party>_<profile>_sign` when they are enabled.

### 3.4 Other limitation

`CertificateServiceImpl` rejects different certificates sharing a Subject Key Identifier (SKI). A legitimate renewal can reuse the same key, but allowing it safely depends on the applicable security profile's certificate-reference type.

## 4. Proposed logical model

### 4.1 Certificate group

Resolve certificates inside this logical key:

```text
(party, certificate security-profile code, certificate purpose)
```

Each profile-aware PMode mapping explicitly declares its security-profile code and purpose. The effective `SecurityProfileConfiguration`, already selected by the existing outbound or inbound flow, selects the exact matching child group and validates its certificates for compatibility.

When security profiles are disabled, the profile and purpose dimensions are absent and one legacy group is used for the party.

When security profiles are enabled, supported truststore purposes are:

```text
SIGN
ENCRYPT
```

`SIGN` means the remote party certificate accepted when verifying that party's incoming signature. `ENCRYPT` means the remote party certificate used to encrypt an outgoing message addressed to that party. Neither purpose refers to the local signing or decryption private keys configured in `domibus.properties`.

Domibus must never use a certificate declared for another profile or purpose, even if its key type or algorithms happen to be compatible with the effective profile.

Domibus 5.2.1 implements only the `rsa` profile, so an unmodified 5.2.1 installation accepts only `securityProfile="rsa"`. The explicit child attribute is nevertheless required in the profile-aware form so the PMode model can represent several certificate sets for the same party without a later schema change. ECDSA examples in this document apply when an ECDSA profile is implemented and enabled.

### 4.2 Physical alias naming

Keep the current alias as the base alias and append a version using one underscore:

```text
legacy:
<party>_<version>

security profiles:
<party>_<profile>_<purpose>_<version>
```

Examples:

```text
red_gw_2026
red_gw_2027

red_gw_rsa_sign_2026
red_gw_rsa_sign_2027
red_gw_rsa_encrypt_2026
red_gw_rsa_encrypt_2027
red_gw_ecdsa_sign_2026
red_gw_ecdsa_encrypt_2026
```

The exact current aliases, such as `red_gw` and `red_gw_rsa_encrypt`, remain supported.

These names are a recommended convention. The resolver must treat PMode-configured physical aliases as opaque values and must not parse party, profile, purpose, or version from the alias.

In particular, `SecurityProfileServiceImpl#extractCertificatePurpose` and `extractSecurityProfile` cannot be used on a versioned physical alias: for `red_gw_rsa_encrypt_2026`, the final token is the version rather than the purpose. The profile and purpose must come from the child certificate entry; the effective runtime `SecurityProfileConfiguration` is then matched against that declared profile. Existing alias-parsing methods remain applicable to current base aliases and local private-key aliases.

## 5. Proposed PMode configuration

### 5.1 XML structure

Add an optional `<truststoreCertificates>` element under each `<party>`, after its `<identifier>` elements.

Each `<certificate>` entry contains:

- the physical truststore alias;
- an optional `securityProfile` attribute, required together with `purpose` in profile-aware operation;
- an optional `purpose` attribute;
- optional `useFrom` and `useUntil` attributes for outbound encryption selection.

The existing leg-level and party-level profile selection remains unchanged:

```xml
<securities>
    <security name="eDeliveryAS4PolicyRSA"
              profile="rsa"/>
</securities>
```

Profile-aware example for a party that supports both RSA and ECDSA:

```xml
<party name="red_gw"
       endpoint="http://red_hostname:8080/domibus/services/msh">
    <identifier partyId="domibus-red"
                partyIdType="partyTypeUrn"/>

    <truststoreCertificates>
        <!-- Incoming signing certificates for the RSA profile.
             Their acceptance is controlled by X.509 validity, not useFrom/useUntil. -->
        <certificate securityProfile="rsa"
                     purpose="SIGN"
                     alias="red_gw_rsa_sign_2026"/>
        <certificate securityProfile="rsa"
                     purpose="SIGN"
                     alias="red_gw_rsa_sign_2027"/>

        <!-- Outbound encryption certificates for the RSA profile. -->
        <certificate securityProfile="rsa"
                     purpose="ENCRYPT"
                     alias="red_gw_rsa_encrypt_2026"
                     useFrom="2026-01-01T00:00:00Z"
                     useUntil="2026-08-01T00:00:00Z"/>
        <certificate securityProfile="rsa"
                     purpose="ENCRYPT"
                     alias="red_gw_rsa_encrypt_2027"
                     useFrom="2026-08-01T00:00:00Z"
                     useUntil="2027-08-01T00:00:00Z"/>

        <!-- A separate, simultaneously configured ECDSA certificate set.
             This is applicable when the ECDSA profile is implemented and enabled. -->
        <certificate securityProfile="ecdsa"
                     purpose="SIGN"
                     alias="red_gw_ecdsa_sign_2026"/>
        <certificate securityProfile="ecdsa"
                     purpose="ENCRYPT"
                     alias="red_gw_ecdsa_encrypt_2026"/>
    </truststoreCertificates>
</party>
```

The example deliberately omits `party/@securityProfile`; the selected leg's `security/@profile` therefore supplies the outbound profile. Different legs may select different profiles for the same receiver party.

If `party/@securityProfile` is present, it retains its existing role as the singular outbound override. It is not a declaration of every profile the party supports and it is not inherited by the certificate entries. For example, `party securityProfile="rsa"` makes outbound processing select RSA for that party, but it neither removes the ECDSA child entries nor changes their meaning; those entries may still be used for inbound ECDSA authorization. To allow different outbound legs to choose RSA or ECDSA for the same party, omit the party-level override and configure the appropriate `security/@profile` on each leg.

#### Why the profile is declared on each certificate entry

The two profile attributes answer different questions:

- `party/@securityProfile`: which single profile should outbound processing prefer for this party?
- `certificate/@securityProfile`: to which profile-specific certificate set does this physical alias belong?

A singular party attribute cannot represent simultaneous RSA and ECDSA certificate sets. Inferring the child profile from the physical alias would also make the recommended naming convention part of the data model and would fail for valid opaque aliases. An explicit child attribute keeps the mapping unambiguous while retaining a flat XML collection and a simple one-row-per-alias persistence model.

The presence of `<truststoreCertificates>` must not change profile selection:

- outbound: party override, then leg profile, then the existing RSA default;
- inbound: profile detected from WS-Security metadata and checked during PMode leg matching.

Legacy example when security profiles are disabled:

```xml
<party name="red_gw"
       endpoint="http://red_hostname:8080/domibus/services/msh">
    <identifier partyId="domibus-red"
                partyIdType="partyTypeUrn"/>

    <truststoreCertificates>
        <certificate alias="red_gw_2026"
                     useFrom="2026-01-01T00:00:00Z"
                     useUntil="2026-08-01T00:00:00Z"/>
        <certificate alias="red_gw_2027"
                     useFrom="2026-08-01T00:00:00Z"
                     useUntil="2027-08-01T00:00:00Z"/>
    </truststoreCertificates>
</party>
```

The parent party supplies only the party dimension. In profile-aware form, each child supplies its security-profile code, purpose, physical alias, and optional outbound PMode selection interval. The effective runtime `SecurityProfileConfiguration` selects only children with the same profile code.

The PMode stores only mappings and PMode selection intervals. Certificate bytes remain in the truststore.

### 5.2 PMode selection interval versus X.509 validity

Two different periods are used:

- **PMode selection interval**: the operator-configured half-open `[useFrom, useUntil)` period;
- **X.509 validity period**: the certificate's intrinsic `notBefore` and `notAfter` dates.

A PMode selection interval controls which otherwise-valid outbound encryption certificate Domibus selects. It cannot make a certificate usable outside its X.509 validity period.

The PMode selection interval applies only to:

- `ENCRYPT` entries when profiles are enabled;
- legacy purpose-less entries when profiles are disabled.

`SIGN` entries must not define `useFrom` or `useUntil` in this proposal.

### 5.3 Conceptual XSD extension

```xml
<xs:element name="truststoreCertificates"
            minOccurs="0">
    <xs:complexType>
        <xs:sequence>
            <xs:element name="certificate"
                        minOccurs="1"
                        maxOccurs="unbounded">
                <xs:complexType>
                    <xs:attribute name="alias"
                                  type="max255-non-empty-string"
                                  use="required"/>
                    <xs:attribute name="securityProfile"
                                  type="max255-non-empty-string"/>
                    <xs:attribute name="purpose"
                                  type="truststore-certificate-purpose"/>
                    <xs:attribute name="useFrom"
                                  type="xs:dateTime"/>
                    <xs:attribute name="useUntil"
                                  type="xs:dateTime"/>
                </xs:complexType>
            </xs:element>
        </xs:sequence>
    </xs:complexType>
</xs:element>

<xs:simpleType name="truststore-certificate-purpose">
    <xs:restriction base="xs:string">
        <xs:enumeration value="SIGN"/>
        <xs:enumeration value="ENCRYPT"/>
    </xs:restriction>
</xs:simpleType>
```

Cross-field rules that cannot be expressed clearly in XSD must be enforced by the PMode validator.

### 5.4 Persistence

Extend `Party` with a one-to-many collection such as `PartyTruststoreCertificate`.

Suggested table:

```text
TB_PM_PARTY_CERTIFICATE
```

Suggested columns:

```text
ID_PK
FK_PARTY
SECURITY_PROFILE
CERTIFICATE_PURPOSE
CERTIFICATE_ALIAS
USE_FROM
USE_UNTIL
```

`SECURITY_PROFILE`, `CERTIFICATE_PURPOSE`, `USE_FROM`, and `USE_UNTIL` are nullable. `SECURITY_PROFILE` and `CERTIFICATE_PURPOSE` are both null for a legacy entry and both non-null for a profile-aware entry. The interval columns remain nullable for automatic candidates.

The child `SECURITY_PROFILE` column is deliberately separate from `TB_PM_PARTY.SECURITY_PROFILE`: the child column identifies the certificate set, while the existing party column remains an optional outbound profile override.

The collection must participate in PMode import/export, persistence, equality, update detection, deletion, validation, audit, and cluster notification.

## 6. PMode validation

### 6.1 Common rules

Validate that:

- every alias exists in the AS4 truststore and contains an X.509 certificate;
- an alias is not assigned to different parties;
- `securityProfile` and `purpose` are either both present or both absent;
- every declared child profile code resolves to an implemented Domibus security profile, using the same code normalization as the profile provider;
- a profile-aware certificate is compatible with its explicitly declared profile and purpose;
- in an unmodified Domibus 5.2.1 installation, the only valid child profile code is `rsa` and profile-aware entries contain RSA certificates;
- `useFrom` and `useUntil` are either both present or both absent;
- timestamps include `Z` or an explicit UTC offset;
- `useFrom < useUntil`;
- a PMode selection interval is contained within the certificate's X.509 validity period;
- PMode selection intervals do not overlap within the same `(party, securityProfile, ENCRYPT)` group or the same legacy party group.

For an enabled profile, use its `SecurityProfileConfiguration` from `SecurityProfileProviderImpl` and reuse or extend `SecurityProfileValidatorService` for public-certificate algorithm validation. A supported but disabled profile entry is dormant. It must pass the structural and public-key-family rules known for its declared profile, and the active PMode must be revalidated against the full newly effective configuration before a property change makes that profile eligible for message processing.

The same physical alias may be referenced by more than one profile/purpose group under the same party only when the certificate is compatible with every declared group.

Duplicate identity rules are:

- the same issuer and serial number remains a duplicate and is rejected;
- different certificates sharing an SKI may coexist only when the applicable profile's certificate-reference type identifies the certificate unambiguously;
- for a profile using `SKIKeyIdentifier`, simultaneously eligible different certificates with the same SKI must be rejected unless the underlying WSS4J lookup is changed to resolve them deterministically;
- the restriction is evaluated per `(party, child securityProfile, purpose)` group rather than as an unconditional truststore-wide rule.

### 6.2 Profile and purpose combinations

For a legacy entry:

```text
securityProfile absent
purpose absent
```

For a profile-aware entry:

```text
securityProfile is an implemented profile code
purpose is SIGN or ENCRYPT
```

An entry with only one of `securityProfile` or `purpose` is invalid.

`party/@securityProfile` is neither required nor prohibited for a profile-aware entry. It remains an independent, optional outbound profile override. It must not be copied into a child that omits `securityProfile`, and it must not require all children to use the same profile.

Both forms may coexist to support a coordinated change of `domibus.security.profiles.active` without requiring an invalid intermediate PMode:

- with `domibus.security.profiles.active=false`, the resolver uses only legacy entries;
- with `domibus.security.profiles.active=true`, the resolver uses only entries whose declared child profile and purpose exactly match the effective profile and requested purpose.

The non-applicable entries are dormant. They must still pass structural, alias-existence, X.509 validity, and algorithm-compatibility validation, but they are not candidates.

The rollover entries never enable a profile, signing, or encryption. Existing property handling must first produce an effective `SecurityProfileConfiguration`; `SecurityProfileConfiguration#isLegacyConfiguration` then selects the legacy group or the exact matching child-profile group.

Reject `useFrom/useUntil` on `SIGN` entries because incoming signing-certificate acceptance is not scheduled in this proposal.

## 7. Selection rules

### 7.1 Determine profile and purpose first

Certificate resolution must receive the already-selected `SecurityProfileConfiguration`.

For an outbound static-discovery message, keep the documented and implemented precedence:

1. `AbstractUserMessageSender#getSecurityProfile` reads the receiver party's optional `party/@securityProfile`;
2. if absent, it reads the selected leg's `security/@profile`;
3. `SecurityProfileProviderImpl#getSecurityProfileConfigurationWithRSAAsDefault` supplies the RSA default when neither is set.

For an incoming message, `SecurityProfileProviderImpl#determineSecurityProfile` derives the profile from the WS-Security metadata and PMode leg matching verifies it. The remote party's `securityProfile` override is not used to reinterpret an incoming message.

Only after those steps does the certificate resolver build one logical group:

```text
legacy:
(party)

profiles enabled:
(party, securityProfileConfiguration.securityProfile.code, SIGN|ENCRYPT)
```

The resolver does not activate, select, or fall back between profiles. It consumes the configuration already chosen by the normal Domibus flow. In Domibus 5.2.1 its non-legacy profile code is `rsa`.

### 7.2 Candidate set

The candidate set contains:

- the current exact base alias derived by `SecurityProfileServiceImpl#getCertificateAliasForPurpose`, when present;
- every PMode physical alias under the same party whose child `securityProfile` exactly matches the effective profile code and whose child `purpose` matches the requested purpose.

No child entry declared for another profile or purpose is considered. Compatibility checks are then applied to every certificate in the exact matching group. There is no cross-profile or cross-purpose fallback.

For a dynamically discovered party, keep the existing SMP certificate and alias handling. Do not apply static `<truststoreCertificates>` mappings.

### 7.3 Automatic outbound encryption selection

Automatic selection applies when no PMode selection interval matches the current processing time. This includes:

- no PMode selection interval configured for the group;
- current time before the first interval;
- a gap between intervals;
- current time on or after the final `useUntil`.

Domibus then:

1. keeps candidates inside their X.509 validity period;
2. keeps candidates compatible with the selected profile and `ENCRYPT` purpose;
3. applies the existing chain and revocation checks;
4. selects the certificate with the latest `notBefore`;
5. uses `notAfter` and then physical alias as deterministic tie-breakers.

If no usable certificate remains, sending fails. Domibus must not fall back to another security profile.

### 7.4 Forced outbound encryption selection

When one PMode `[useFrom, useUntil)` selection interval is active for the selected profile's `ENCRYPT` group:

1. load that interval's physical alias;
2. verify its X.509 validity;
3. verify compatibility with the effective profile and the `ENCRYPT` purpose;
4. apply the existing chain and revocation checks;
5. use that physical alias.

If the active alias is unusable, sending fails without fallback to another certificate or profile.

### 7.5 Incoming signing-certificate authorization

PMode selection intervals do not control inbound authorization.

The multi-certificate equality check applies when the existing `domibus.sender.trust.validation.truststore_alias` authorization check is enabled. The proposal does not change the enable/disable semantics of that property or the separate subject, CN, and policy checks.

The current party and profile-resolution steps remain:

1. read `From/PartyId` from the UserMessage;
2. resolve the PMode party name through `PModeService#findPartyName`;
3. use the security profile detected from the incoming WS-Security metadata by `SetPolicyInServerInterceptor#getSecurityProfile` and `SecurityProfileProviderImpl#determineSecurityProfile`;
4. obtain the corresponding `SecurityProfileConfiguration`;
5. build the `SIGN` candidate set for that exact party and profile.

When profiles are disabled, the candidate set is the exact party-name alias plus legacy PMode entries.

When profiles are enabled, the candidate set is the exact `<party>_<profile>_sign` alias plus that party's PMode entries whose `securityProfile` equals the detected profile and whose `purpose` is `SIGN`.

The incoming signing certificate must equal one currently X.509-valid candidate that passes the existing trust checks. Certificates declared for another profile or purpose, incompatible with the detected profile or `SIGN` purpose, or mapped to another party are rejected. The optional `party/@securityProfile` outbound override does not restrict or reinterpret this inbound candidate set.

After the certificate match:

- `authorizeAgainstCertificateSubjectExpression` remains unchanged;
- `authorizeAgainstCertificateCNMatch` receives the logical base alias returned by `getCertificateAliasForPurpose`, not a versioned physical alias;
- `authorizeAgainstCertificatePolicyMatch` remains applied.

## 8. Runtime changes

### 8.1 Resolver API

Introduce a profile-aware resolver:

```java
public interface TruststoreCertificateResolver {

    ResolvedCertificate resolveForEncryption(
            Party party,
            SecurityProfileConfiguration securityProfile,
            Instant evaluationTime);

    List<ResolvedCertificate> resolveAcceptedForSigning(
            Party party,
            SecurityProfileConfiguration securityProfile,
            Instant evaluationTime);
}
```

Use an injected `Clock`. The result contains the logical base alias, physical alias, profile code, purpose, and X.509 certificate.

Capture one UTC `evaluationTime` per processing attempt. It is the Domibus processing time, not `UserMessage/MessageInfo/Timestamp`, and the same value must be used for PMode interval and X.509 validity evaluation throughout that attempt.

### 8.2 Outbound methods

Change:

- `AbstractUserMessageSender`: after selecting `SecurityProfileConfiguration`, resolve one physical `ENCRYPT` certificate whenever the effective profile enables encryption;
- `MessageExchangeServiceImpl#verifyReceiverCertificate`: receive that resolved certificate and apply the existing optional chain/revocation validation without deriving another alias;
- the message/exchange context: store the resolved result for the dispatch attempt;
- `SetPolicyOutInterceptor#setSecurityPropertiesOnMessage`: reuse the resolved physical alias as `ENCRYPTION_USER`.

Intrinsic X.509 validity and PMode interval selection are always enforced by the resolver. The existing `domibus.receiver.certificate.validation.onsending` property continues to control the additional receiver chain/revocation validation; disabling it does not bypass rollover selection or X.509 validity.

The validator and interceptor must not resolve again. A dispatch crossing a time boundary must not validate one certificate and encrypt with another.

### 8.3 Inbound methods

Change:

- `DefaultAuthorizationServiceSpiImpl#authorize`: obtain the full `Party` after party-name resolution and pass the applicable `SecurityProfileConfiguration` to the resolver;
- `PModeProvider#getPartyByName`: provide the party and its certificate entries;
- `DefaultAuthorizationServiceSpiImpl#doAuthorize`: retain the logical base alias and accepted certificate set;
- `DefaultAuthorizationServiceSpiImpl#authorizeAgainstTruststoreAlias`: replace one exact-alias comparison with matching against all valid `SIGN` candidates;
- `MultiDomainCryptoService#getCertificateFromTruststore`: perform an exact lookup for each physical alias supplied by the PMode-backed resolver.

Compare complete encoded certificates or SHA-256 fingerprints, not only subject, CN, or SKI.

Apply the same profile-specific `SIGN` candidate logic in the `DefaultAuthorizationServiceSpiImpl#authorize` overload for `PullRequestDTO` after `MessageExchangeService#extractPullContextByMpc` resolves the initiator party.

### 8.4 Existing API compatibility

Keep exact-alias truststore methods. The resolver enumerates PMode entries, not the truststore; this prevents unrelated aliases from becoming candidates. A batch exact-lookup method may be added for efficiency, but a truststore-wide alias-discovery API is not required.

Keep `TruststoreResource`'s profile-aware `POST /certificates` behaviour for backwards compatibility: it derives and writes the current base alias from party, profile, and purpose. Versioned rollover aliases cannot use that operation because uploading a second certificate would target the same base alias.

Use the existing explicit-alias `POST /entries` operation for versioned certificates, or extend the profile-aware operation with a distinct optional physical-alias parameter. The Admin Console must expose the explicit physical alias when an operator uploads a rollover certificate. Deleting an alias or replacing the full truststore must be rejected when the active PMode still references that alias.

## 9. Cache and consistency

Cache candidates by:

```text
(party, effective security-profile code, purpose)
```

Invalidate caches when:

- the PMode changes;
- the truststore changes;
- active security-profile configuration changes.

`SecurityProfileAliasConfigurationsChangeListener` or the equivalent property-change path must also revalidate the active PMode mappings before publishing a new effective profile configuration. If the newly eligible mapping is incompatible, keep the previous effective configuration or fail the configuration change; do not leave a partially updated resolver cache.

A selected result must expire at the next relevant `useFrom`, `useUntil`, `notBefore`, or `notAfter`.

The resolved physical alias is immutable within one dispatch attempt.

## 10. Operational procedure

For each party, profile, and purpose:

1. when profiles are active, confirm that global profile processing, the applicable profile, and the required signature or encryption capability are enabled in `domibus.properties`;
2. configure `security/@profile` and optional `party/@securityProfile` exactly as required for normal message processing; `<truststoreCertificates>` does not change their precedence;
3. add the replacement certificate under a unique physical alias;
4. retain the current certificate;
5. upload the PMode containing the new party-level binding with its explicit child `securityProfile`, `purpose`, and any `ENCRYPT` PMode selection interval;
6. validate the certificate algorithm against its declared profile and purpose;
7. confirm PMode, truststore, and profile properties on every node;
8. retain old `SIGN` certificates until the inbound interoperability period ends;
9. remove obsolete aliases and PMode entries.

A PMode referencing a missing or incompatible alias must not activate. A full truststore replacement must not be accepted if it removes an alias referenced by the active PMode.

## 11. Implementation impact

| Area | Required change |
|---|---|
| `domibus-pmode.xsd` | Add optional party-level certificate entries after `identifier`; preserve existing `party/@securityProfile` and `security/@profile` semantics. |
| `Party` and child model | Retain the existing party `securityProfile` field, add a separate child profile field plus the remaining JAXB/JPA certificate bindings, and include the child collection in equality/update handling. |
| Database changelog | Add child profile, purpose, alias, and interval persistence; do not reuse the party-level profile override for rollover grouping. |
| PMode validation | Validate legacy and profile-aware entry forms, child profile/purpose pairing, supported-profile and certificate compatibility, X.509 validity, and interval overlap within each party/profile/purpose group. |
| `SecurityProfileProviderImpl` and profile-property listener | Continue enforcing global/profile/capability properties and selecting profiles as today; revalidate newly eligible PMode mappings before publishing the new effective configuration. |
| `SecurityProfileValidatorService` | Expose validation that receives the declared child profile and purpose instead of parsing a versioned alias. |
| New resolver | Resolve candidates by exact party/effective-profile/purpose match and apply automatic or forced selection. |
| `SecurityProfileServiceImpl` | Retain base-alias derivation and existing private/base-alias parsing; never parse version aliases. |
| `MultiDomainCryptoService` | Reuse exact physical-alias lookup; optionally add a batch exact-lookup method, but no truststore-wide enumeration. |
| `TruststoreResource` and Admin Console | Preserve base-alias upload, support explicit versioned aliases, and prevent deletion/replacement of PMode-referenced aliases. |
| `CertificateServiceImpl` | Replace truststore-wide duplicate-SKI rejection with profile-reference-aware validation per logical group. |
| `AbstractUserMessageSender` | Resolve the receiver's physical `ENCRYPT` certificate once after selecting the effective profile. |
| `MessageExchangeServiceImpl` | Apply optional chain/revocation validation to the already-resolved receiver certificate. |
| `SetPolicyOutInterceptor` | Reuse the resolved alias for WSS4J. |
| `DefaultAuthorizationServiceSpiImpl` | Match incoming signing certificates against the profile-specific `SIGN` set. |
| Cache/listeners | Invalidate on PMode, truststore, and profile configuration changes. |

## 12. Tests

### 12.1 PMode and validation tests

Cover:

- existing PMode without certificate entries;
- legacy purpose-less entries;
- profile-aware `SIGN` and `ENCRYPT` entries with explicit child `securityProfile`;
- RSA and ECDSA certificate groups under the same party when both profiles are implemented;
- profile-aware entries with no `party/@securityProfile`, using the leg profile;
- profile-aware entries with a party profile override;
- missing child profile, missing child purpose, and unknown child profile;
- the party profile override does not require all child entries to have that profile;
- profile-aware entry is accepted but dormant while profiles are globally disabled;
- legacy entry is accepted but dormant while profiles are globally enabled;
- an entry does not enable its declared disabled profile;
- a `SIGN` entry does not enable its declared profile's signature capability;
- an `ENCRYPT` entry does not enable its declared profile's encryption capability;
- enabling a profile revalidates previously dormant mappings and rejects an incompatible mapping before it becomes effective;
- alias missing from truststore;
- certificate algorithm incompatible with the profile;
- `SIGN` entry containing `useFrom/useUntil`;
- missing interval bound or timezone;
- PMode selection interval outside the certificate's X.509 validity period;
- overlapping intervals in the same party/profile/purpose group;
- overlapping intervals in different profile groups are allowed;
- one alias mapped to different parties;
- one compatible alias reused across compatible profile/purpose groups under the same party;
- same-SKI renewal allowed for an unambiguous certificate-reference type;
- ambiguous same-SKI renewal rejected for an `SKIKeyIdentifier` profile;
- explicit-alias REST upload of a versioned certificate;
- rejection of alias deletion or truststore replacement while the alias is PMode-referenced.

### 12.2 Resolver tests

Use a fixed `Clock` and cover:

- legacy exact and versioned aliases;
- RSA exact and versioned candidates for the same party;
- RSA and ECDSA versioned candidates for the same party, when both profiles are available;
- `SIGN` and `ENCRYPT` candidates for the same profile;
- exact child-profile matching with no cross-profile fallback;
- no cross-purpose fallback;
- expired old plus valid replacement;
- current plus future replacement;
- deterministic selection when candidates' X.509 validity periods overlap;
- forced encryption alias during its PMode selection interval;
- interval boundary and gap behavior;
- invalid active alias failing without fallback;
- same-SKI renewal behavior for both unambiguous and SKI-based profiles.

### 12.3 Outbound tests

Verify:

- the selected profile determines the `ENCRYPT` candidate group;
- the receiver party profile override takes precedence over the leg profile;
- the leg profile applies when the receiver party has no override, including when rollover entries exist;
- the existing RSA default applies when neither selector is present, including when rollover entries exist;
- child certificate entries are selected by their own profile code and do not inherit `party/@securityProfile`;
- RSA and ECDSA child groups may coexist, while only the group matching the effective outbound profile is eligible;
- receiver validation and WSS4J use the same physical alias;
- disabling optional receiver chain validation does not bypass PMode selection or intrinsic X.509 validity;
- a retry after a handover resolves the new alias;
- dynamic-discovery messages retain their existing SMP certificate handling.

### 12.4 Inbound tests

Verify:

- `From/PartyId` resolves to the expected PMode party;
- the WS-Security header determines the incoming security profile;
- either X.509-valid `SIGN` version for that profile is accepted;
- a valid `SIGN` entry for another profile under the same party is not accepted;
- inbound profile matching ignores the optional party-level outbound profile override;
- the outbound PMode selection interval is ignored inbound;
- a certificate incompatible with the detected profile or `SIGN` purpose is rejected;
- PullRequest authorization uses the initiator party and detected profile's `SIGN` candidates;
- the CN check uses the logical base alias, not the versioned alias;
- existing subject-expression and certificate-policy checks remain active.

## 13. Backwards compatibility

`<truststoreCertificates>` is optional.

When it is absent:

- profiles disabled: Domibus continues using the exact party-name alias;
- profiles enabled: Domibus continues using the exact `<party>_<profile>_<purpose>` alias.

Existing PModes and truststores therefore remain valid.

Legacy child entries omit both `securityProfile` and `purpose`. Profile-aware child entries provide both `securityProfile="<code>"` and `purpose="SIGN|ENCRYPT"`. Both forms may coexist for configuration migration, but the resolver never mixes legacy, profile, or purpose candidate sets.

No new `domibus.properties` settings are introduced. The existing activation, profile enablement, capability, algorithm, and private-key properties remain authoritative, and the existing security-profile selection precedence remains unchanged.

## 14. Acceptance criteria

The feature is complete when:

1. existing exact aliases work without PMode changes;
2. multiple certificate versions can coexist for one party/profile/purpose;
3. the applicable security profile is determined before certificate resolution;
4. one party can simultaneously contain mappings for every profile it supports;
5. only child entries explicitly matching the effective profile and requested purpose are selected;
6. automatic selection uses only X.509-valid, profile-compatible candidates;
7. an active PMode selection interval forces the configured outbound `ENCRYPT` alias;
8. an invalid active alias fails without certificate or profile fallback;
9. outbound validation and WSS4J use the same physical alias;
10. inbound authorization accepts all currently valid `SIGN` versions for the detected profile;
11. inbound authorization rejects certificates declared for another profile or purpose, incompatible with the detected profile, or mapped to another party;
12. legacy operation without security profiles remains compatible;
13. same-SKI rollover follows the applicable profile's certificate-reference semantics;
14. global profile activation, profile enablement, and signature/encryption capability properties remain authoritative and are evaluated before certificate resolution;
15. the existing `security/@profile` and optional `party/@securityProfile` precedence is unchanged;
16. `party/@securityProfile` remains an outbound selector and is never treated as the list of profiles supported by the party;
17. no new property is introduced for remote rollover aliases and local private-key properties keep their current meaning;
18. PMode import/export, persistence, audit, and cluster updates preserve child profile, purpose, alias, and interval data without coupling them to the optional parent profile override.

## 15. Reference baseline

This revision was checked against:

- [Domibus 5.2.1 — Security Profiles](https://docs.edelivery.tech.ec.europa.eu/domibus/5.2.1/#_security_profiles);
- `Core/Domibus-MSH/src/main/resources/schemas/domibus-pmode.xsd`;
- `eu.domibus.common.model.configuration.Party`;
- `AbstractUserMessageSender#getSecurityProfile`;
- `SecurityProfileProviderImpl` and `DomainSecurityProfileProvider`;
- `SecurityProfileServiceImpl#getCertificateAliasForPurpose`;
- `DefaultAuthorizationServiceSpiImpl#authorizeAgainstTruststoreAlias`.
