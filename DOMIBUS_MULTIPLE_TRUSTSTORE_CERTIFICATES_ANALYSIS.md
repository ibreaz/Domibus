# Multiple truststore certificates in single-tenancy Domibus

## 1. Purpose

This document proposes a limited first implementation for certificate rollover in the Domibus AS4 truststore.

The proposal applies only when:

- Domibus runs in single-tenancy mode;
- security profiles are disabled with `domibus.security.profiles.active=false`;
- certificates are managed manually in the AS4 truststore;
- one remote party uses one logical certificate group for signing and encryption.

The goal is to allow several certificate versions for one remote party, select a certificate according to its X.509 validity period, and optionally force one version during a PMode selection interval when certificate validity periods overlap.

## 2. Scope

### 2.1 In scope

- multiple public certificates for one PMode party;
- versioned physical aliases in the AS4 truststore;
- outbound encryption-certificate selection;
- inbound signing-certificate authorization;
- automatic selection based on X.509 validity periods;
- optional PMode selection intervals stored under the corresponding party;
- backwards compatibility with existing PModes and party-name aliases.

### 2.2 Out of scope

- security profiles and profile-specific aliases;
- different certificates for signing and encryption;
- multiple local private keys or local signing-certificate rollover;
- multi-tenancy;
- dynamic-discovery certificate rollover;
- TLS MSH and TLS Generic truststores;
- changes to cryptographic algorithms or WS-Security policies.

The existing single-tenancy store and private-key properties remain unchanged:

```properties
domibus.security.keystore.location=...
domibus.security.keystore.type=...
domibus.security.keystore.password=...
domibus.security.key.private.alias=blue_gw
domibus.security.key.private.password=...

domibus.security.truststore.location=...
domibus.security.truststore.type=...
domibus.security.truststore.password=...
```

No new certificate-rollover properties are added to `domibus.properties`.

## 3. Current behaviour

When security profiles are disabled, `SecurityProfileServiceImpl#getCertificateAliasForPurpose` returns the PMode party name.

For this party:

```xml
<party name="red_gw"
       endpoint="http://red_hostname:8080/domibus/services/msh">
    <identifier partyId="domibus-red"
                partyIdType="partyTypeUrn"/>
</party>
```

Domibus looks for exactly one truststore alias:

```text
red_gw
```

This creates three limitations:

1. a Java `KeyStore` cannot contain two entries with the same exact alias;
2. adding a new certificate under `red_gw` replaces the previous certificate;
3. adding a certificate under another alias makes it invisible to the current lookup.

The exact-alias assumption is used by:

- `MessageExchangeServiceImpl#verifyReceiverCertificate`;
- `SetPolicyOutInterceptor`;
- `DefaultAuthorizationServiceSpiImpl`;
- `MultiDomainCryptoService#getCertificateFromTruststore`.

`CertificateServiceImpl` also rejects different certificates sharing a Subject Key Identifier (SKI). A legitimate renewal can reuse the same key, so this rule must be narrowed for versions belonging to the same party.

### 3.1 Current incoming UserMessage authorization

For an incoming UserMessage, the current authorization flow is:

1. `IncomingUserMessageHandler#processMessage` calls `AuthorizationServiceImpl#authorizeUserMessage`.
2. `AuthorizationServiceImpl#getCertificateTrust` obtains the certificate chain through `getCertificatesFromSoapMessage` and uses `CertificateService#extractLeafCertificateFromChain` to identify the signing certificate.
3. `AuthorizationServiceDelegate#authorize` reads `UserMessage#getPartyInfo().getFrom().getFromPartyId()`.
4. `PModeDefaultService#findPartyName`, delegating to `CachingPModeProvider#findPartyName`, maps the PartyId value and type to the configured PMode party name.
5. `DefaultAuthorizationServiceSpiImpl#authorize` calls `SecurityProfileServiceImpl#getCertificateAliasForPurpose`. With security profiles disabled, the returned alias is the PMode party name.
6. `DefaultAuthorizationServiceSpiImpl#doAuthorize` calls `authorizeAgainstTruststoreAlias`.
7. When `domibus.sender.trust.validation.truststore_alias=true` and dynamic discovery is not active, `DefaultAuthorizationServiceSpiImpl#authorizeAgainstTruststoreAlias` loads the certificate through `MultiDomainCryptoServiceImpl#getCertificateFromTruststore`, which ultimately calls `DefaultDomainCryptoServiceSpiImpl#getCertificateFromTrustStore`.
8. `DefaultAuthorizationServiceSpiImpl#authorizeAgainstTruststoreAlias` performs the actual equality verification with `signingCertificate.equals(cert)`.
9. `DefaultAuthorizationServiceSpiImpl#doAuthorize` then calls:
   - `authorizeAgainstCertificateSubjectExpression`;
   - `authorizeAgainstCertificateCNMatch`;
   - `authorizeAgainstCertificatePolicyMatch`.

For example, an incoming `From/PartyId` mapped to PMode party `red_gw` is currently authorized against the one truststore certificate stored under alias `red_gw`.

## 4. Proposed PMode configuration

### 4.1 Logical and physical aliases

The PMode party name remains the logical alias. Each certificate version has a unique physical truststore alias:

```text
<party>
<party>_<version>
```

Example:

```text
red_gw
red_gw_2026
red_gw_2027
```

The exact `red_gw` alias remains valid for backwards compatibility.

The aliases cannot literally be identical because a Java `KeyStore` allows only one entry per alias. `<party>_<version>` is the recommended naming convention, but the resolver must treat each PMode-configured physical alias as an opaque value rather than parse it.

### 4.2 XML structure

Add an optional `<truststoreCertificates>` element directly under each `<party>`, after its `<identifier>` elements:

```xml
<parties>
    <partyIdTypes>
        <partyIdType name="partyTypeUrn"
                     value="urn:oasis:names:tc:ebcore:partyid-type:unregistered"/>
    </partyIdTypes>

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

    <party name="blue_gw"
           endpoint="http://blue_hostname:8080/domibus/services/msh">
        <identifier partyId="domibus-blue"
                    partyIdType="partyTypeUrn"/>
    </party>
</parties>
```

The parent party supplies the logical alias, so the previous `party=red_gw` property is unnecessary. Repeated XML elements also remove the need for `red-old` and `red-new` configuration identifiers.

The PMode stores only physical aliases and PMode selection intervals. Certificate bytes remain in the truststore.

Terminology used in this proposal:

- **PMode selection interval** means the operator-configured `[useFrom, useUntil)` period on a `<certificate>` element;
- **X.509 validity period** means the certificate's intrinsic `[notBefore, notAfter]` validity obtained from the certificate itself.

These are different periods. The PMode selection interval controls which otherwise-valid certificate Domibus selects; it cannot make a certificate usable outside its X.509 validity period.

### 4.3 Conceptual XSD extension

Extend the sequence inside the existing `party` element:

```xml
<xs:sequence>
    <xs:element name="identifier"
                maxOccurs="unbounded">
        <!-- existing definition -->
    </xs:element>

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
                        <xs:attribute name="useFrom"
                                      type="xs:dateTime"
                                      use="required"/>
                        <xs:attribute name="useUntil"
                                      type="xs:dateTime"
                                      use="required"/>
                    </xs:complexType>
                </xs:element>
            </xs:sequence>
        </xs:complexType>
    </xs:element>
</xs:sequence>
```

`xs:dateTime` permits a missing timezone, so the Domibus PMode validator must additionally require `Z` or an explicit UTC offset.

### 4.4 Persistence

Extend `Party` with a one-to-many child collection and introduce a small entity such as `PartyTruststoreCertificate`.

Suggested table:

```text
TB_PM_PARTY_CERTIFICATE
```

Suggested columns:

```text
ID_PK
FK_PARTY
CERTIFICATE_ALIAS
USE_FROM
USE_UNTIL
```

The new collection must participate in normal PMode:

- XML import and export;
- persistence and deletion;
- equality and update detection;
- validation;
- audit history;
- cluster update notification.

No security-profile reference or certificate-purpose column is required.

## 5. PMode selection-interval and X.509 validity rules

### 5.1 PMode selection intervals (`useFrom` and `useUntil`)

Each `<certificate>` entry defines a PMode selection interval. These intervals are half-open:

```text
[useFrom, useUntil)
```

At `useFrom`, the configured certificate becomes selected. At `useUntil`, that override ends and an adjacent PMode selection interval can take over.

PMode validation must enforce:

- `useFrom < useUntil`;
- both timestamps have a timezone;
- the alias exists in the AS4 truststore;
- the entry is an X.509 certificate;
- the PMode selection interval is contained within the certificate's X.509 validity period;
- aliases are unique within the party;
- PMode selection intervals under one party do not overlap;
- the alias is not configured under another party.

The X.509 validity period must be evaluated with `X509Certificate#checkValidity(Date)`. A PMode selection interval may narrow the effective usage period but must never extend the certificate's X.509 validity period.

### 5.2 Automatic selection when no PMode selection interval matches the current time

Domibus uses automatic selection when the current processing time is not covered by any PMode selection interval configured with `useFrom` and `useUntil`. This occurs when:

- the party has no `<truststoreCertificates>` element;
- the current time is before the first PMode selection interval;
- the current time falls in a gap between PMode selection intervals;
- the current time is on or after the final `useUntil`.

In these cases, the absence of a matching PMode selection interval is not a configuration error and does not disable X.509 certificate validation. Domibus selects from the party's currently usable certificates:

1. enumerate the exact party alias and every physical alias configured under that PMode party;
2. keep certificates valid at the evaluation instant;
3. apply the existing chain and revocation checks;
4. select the certificate with the latest `notBefore`;
5. use `notAfter` and then physical alias as deterministic tie-breakers.

If no usable certificate remains after these checks, sending fails. For an existing party without `<truststoreCertificates>`, only the exact party-name alias is considered, preserving the current behavior.

### 5.3 Forced selection with an active PMode selection interval

When one configured `[useFrom, useUntil)` PMode selection interval contains the evaluation instant:

1. load that PMode selection interval's physical alias;
2. verify that the certificate is inside its separate X.509 validity period;
3. apply the existing chain and revocation checks;
4. use that alias for outbound encryption.

This is a forced choice. If the alias is missing, expired, not yet valid, or rejected by the existing trust checks, sending fails. Domibus must not silently choose another certificate while the PMode selection interval is active.

When there is a gap between PMode selection intervals, automatic selection applies.

### 5.4 Inbound signing certificates

The configured PMode selection intervals control outbound encryption only. They do not determine which signing certificate the remote party is allowed to use for an incoming message.

Inbound authorization continues to resolve the PMode party name from the UserMessage `From/PartyId`. It then builds the accepted certificate set from:

- the exact truststore alias equal to the PMode party name, when present;
- every physical alias listed in that party's `<truststoreCertificates>` element.

The incoming signing certificate must equal one certificate in this set that is currently inside its X.509 validity period and passes the existing trust checks. Its PMode `useFrom/useUntil` selection interval is deliberately ignored for inbound authorization.

The existing subject-expression, CN, and certificate-policy checks still apply. The CN check must continue to use the logical PMode party name, not a versioned physical alias such as `red_gw_2026`.

This allows both X.509-valid certificate versions to be accepted during a rollover overlap even if the remote party changes its signing certificate at a different time from Domibus's outbound handover.

## 6. Runtime changes

### 6.1 Resolver

Introduce a resolver for the no-security-profile path:

```java
public interface LegacyTruststoreCertificateResolver {

    ResolvedCertificate resolveForEncryption(
            Party party,
            Instant evaluationTime);

    List<ResolvedCertificate> resolveAcceptedForSigning(
            Party party,
            Instant evaluationTime);
}
```

The result contains the logical party name, physical alias, and X.509 certificate. Use an injected `Clock` for deterministic tests.

### 6.2 Outbound flow

Change the flow as follows:

1. `MessageExchangeServiceImpl#verifyReceiverCertificate` resolves one physical receiver alias;
2. the resolver validates the selected certificate;
3. the resolved alias is stored in the message or exchange context;
4. `SetPolicyOutInterceptor` uses that same alias as WSS4J's `ENCRYPTION_USER`.

The interceptor must not resolve again. Otherwise a message crossing a time boundary could validate one certificate and encrypt with another.

### 6.3 Inbound flow

Keep the existing party-resolution steps, then change the certificate comparison:

1. read `From/PartyId` from the incoming UserMessage;
2. resolve the PMode party name with `PModeService#findPartyName`;
3. obtain the full `Party` configuration, including `<truststoreCertificates>`, using the resolved party name;
4. resolve the party's currently X.509-valid truststore certificates;
5. require the incoming signing certificate to match one of them.

The main methods affected by the proposal are:

- `DefaultAuthorizationServiceSpiImpl#authorize`: obtain the `Party` configuration after the party name has been resolved;
- `PModeProvider#getPartyByName`: retrieve the party's `<truststoreCertificates>` entries;
- `DefaultAuthorizationServiceSpiImpl#doAuthorize`: pass the logical party name and accepted certificate set;
- `DefaultAuthorizationServiceSpiImpl#authorizeAgainstTruststoreAlias`: replace the single exact-alias lookup and equality comparison with matching against all accepted aliases;
- `MultiDomainCryptoService`: expose the certificates for the aliases configured under the party.

Compare the encoded certificate or its complete SHA-256 fingerprint, not only its subject or CN.

After the certificate match, retain the existing `authorizeAgainstCertificateSubjectExpression`, `authorizeAgainstCertificateCNMatch`, and `authorizeAgainstCertificatePolicyMatch` calls. The CN method receives the logical PMode party name, not the matched physical alias.

### 6.4 Existing APIs

Retain exact-alias truststore methods for compatibility. Add only:

- candidate enumeration for a party;
- outbound certificate resolution;
- inbound accepted-certificate resolution.

The existing singular party-certificate REST endpoint should return the certificate currently selected for outbound use.

## 7. Cache and update behaviour

Candidate caches must be invalidated when:

- a PMode is activated, replaced, or rolled back;
- the truststore is uploaded, reset, or reloaded.

Do not cache one selected certificate indefinitely. A cached selection must expire at the next relevant `useFrom`, `useUntil`, `notBefore`, or `notAfter`.

All cluster nodes must receive the PMode and truststore update signals before a scheduled handover.

## 8. Operational procedure

Truststore and PMode updates are separate operations. Use this order:

1. add the replacement certificate under a versioned alias;
2. retain the old certificate;
3. upload the PMode containing the selection intervals;
4. verify that every cluster node has reloaded the truststore and PMode;
5. wait until the old certificate is no longer required for outbound or inbound traffic;
6. remove the old physical alias and its obsolete PMode selection interval.

A PMode referencing a missing alias must fail validation rather than activate partially.

When replacing the complete truststore, Domibus must validate the active PMode references before accepting the replacement.

## 9. Implementation impact

| Area | Required change |
|---|---|
| `domibus-pmode.xsd` | Add optional party-level `truststoreCertificates`. |
| `Party` model | Add the JAXB/JPA child collection and include it in equality/update handling. |
| Database changelog | Add the party-certificate table and related constraints/audit support. |
| PMode validation | Validate aliases, timezones, selection intervals, truststore presence, and overlap. |
| New legacy resolver | Apply X.509 validity, automatic selection, and active PMode selection-interval overrides. |
| `MultiDomainCryptoService` | Add logical-party candidate enumeration while preserving exact lookup. |
| `CertificateServiceImpl` | Permit same-SKI versions only within one logical party when issuer/serial differ. |
| `MessageExchangeServiceImpl` | Resolve and validate one physical receiver alias. |
| `SetPolicyOutInterceptor` | Reuse the alias already resolved for the dispatch. |
| `DefaultAuthorizationServiceSpiImpl` | Match against all currently valid certificates for the party. |
| PMode/truststore listeners | Invalidate resolver caches on either type of update. |
| PMode samples and documentation | Document the optional child and rollover procedure. |

No new `domibus.properties` entries and no security-profile changes are required.

## 10. Tests

### 10.1 PMode tests

Cover:

- existing PMode without the new element;
- XML parsing and export of multiple entries;
- persistence, update, rollback, and deletion;
- missing truststore alias;
- invalid or timezone-less timestamps;
- PMode selection interval outside the X.509 validity period;
- overlapping PMode selection intervals;
- one alias configured under two parties.

### 10.2 Resolver tests

Use a fixed `Clock` and cover:

- one exact legacy alias;
- exact alias plus versioned aliases;
- expired old certificate plus valid replacement;
- current certificate plus future replacement;
- deterministic automatic selection when X.509 validity periods overlap;
- forced old certificate during an overlap;
- adjacent PMode selection intervals and exact boundaries;
- a gap using automatic selection;
- invalid active override failing without fallback;
- same-SKI versions with different issuer/serial for one party;
- same-SKI versions assigned to different parties rejected.

### 10.3 Runtime tests

Verify:

- outbound validation and WSS4J use the same physical alias;
- a retry after a handover resolves the new alias;
- the incoming UserMessage `From/PartyId` resolves to the expected PMode party name;
- either valid version is accepted inbound during overlap;
- inbound authorization ignores the outbound PMode selection interval;
- the CN check uses the logical party name rather than the versioned physical alias;
- an expired version is rejected inbound;
- a certificate belonging to another party is rejected;
- existing trust, subject, CN, and certificate-policy checks still run;
- PMode and truststore updates invalidate cached candidates.

## 11. Backwards compatibility

An existing PMode remains valid because `<truststoreCertificates>` is optional.

When the element is absent:

- the party name remains the logical truststore alias;
- the exact party-name alias continues to work;
- no additional physical alias is associated with the party;
- no PMode selection-interval override is applied.

The existing keystore properties continue to select one local private key. Supporting multiple local private keys is a separate feature.

## 12. Acceptance criteria

The first implementation is complete when:

1. security profiles are disabled;
2. an existing PMode and exact party alias still work unchanged;
3. several X.509 certificates can coexist for one logical party;
4. without an active PMode selection interval, Domibus selects a currently X.509-valid certificate deterministically;
5. an active party-level PMode selection interval forces its physical alias;
6. the forced certificate must also be intrinsically valid and pass existing trust checks;
7. an invalid active override fails without fallback;
8. a gap between PMode selection intervals uses automatic selection;
9. outbound validation and WSS4J use the same physical alias;
10. inbound authorization accepts any currently valid version belonging to the party;
11. PMode import, export, persistence, audit, and cluster updates preserve the selection intervals;
12. no new `domibus.properties` or security-profile configuration is introduced.
