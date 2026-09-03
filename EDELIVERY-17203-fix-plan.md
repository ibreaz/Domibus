# EDELIVERY-17203 - Fix plan

Companion to `EDELIVERY-17203-reproduction.md`, which establishes the defect and the
verified behaviour of the `/ext` API. This document proposes how to fix it.

## Status

Implemented and unit tested; not committed, and not yet verified in a running environment.
The three items under "Open decisions for the team" are deferred, so `conversationId` keeps
its current whitelist behaviour and the annotation is named `@MessageIdWhiteListed` for now.

## Goal

Stop `domibus.userInput.whiteList` from deciding whether an AS4 identifier that Domibus has
already accepted can be retrieved through the Admin Console. Message identifiers should be
validated against `domibus.sendMessage.messageIdPattern` - the property that already defines
what a legal message ID is - exactly as the `/ext` API does today.

The property keeps its current name and meaning; it simply stops being applied to values
that are not user input.

## Design decision

The reproduction confirmed that `/ext/messages/usermessages/test~17203@domibus.eu/envelope`
returns 200 while the console rejects the same ID. So the target behaviour is not a new
invention - it is already implemented, in production, in
`Core/Domibus-MSH-ext-services-delegate/src/main/java/eu/domibus/ext/rest/validator/MessageIdValidator.java:51`,
built on `DomibusStringUtil.isValidMessageId`.

`DomibusStringUtil` is an interface in `Domibus-MSH-api` implemented by
`DomibusStringUtilImpl` in `Domibus-MSH`, so the Admin Console layer can inject it directly.
No module restructuring and no code duplication are required.

### Rejected alternatives

- **Add `~` to the default whitelist.** Only moves the boundary. Every printable ASCII
  character outside `[\w\-\.: @]` reproduces the defect - `!`, `$`, `^`, `|`, `'`. It also
  leaves the property doing something its documentation does not describe.
- **Annotate the message ID parameters with `@CustomWhiteListed(permitted = "~!$^|'...")`.**
  Same objection, plus it hard-codes a character list in several places that must then be
  kept in step with `messageIdPattern`.
- **Mark the endpoints `@SkipWhiteListed`.** This removes validation rather than correcting
  it, and - see below - the current implementation would silently drop validation of every
  other parameter on the same method.

## The obstacle in the current implementation

The whitelist has no per-parameter granularity, which is why this cannot be fixed by
annotation alone.

- `RestQueryParamsValidationInterceptor.shouldSkipValidation`
  (`Core/Domibus-MSH/src/main/java/eu/domibus/web/rest/validators/RestQueryParamsValidationInterceptor.java:59`)
  skips the **entire request** when *any* method parameter carries `@SkipWhiteListed` or
  `@RequestBody`. There is no way to exempt one parameter.
- `extractMethodParameterInfo` (line 100) resolves parameter type information **only when
  the method has exactly one request parameter**. The comment at line 111 states the
  assumption plainly: "now all GET methods have maximum one Request Parameter that contain
  all fields".
- Consequently, in `ObjectPropertiesMapBlacklistValidator.validateWithEmptyWhitelist`
  (line 47) `parameterType` is `null` for any multi-parameter method, the per-field
  annotation lookup at line 63 is skipped entirely, and every query parameter is validated
  with no annotation at all.

The `MessageResource` download endpoints take `(messageId, mshRole)` - two parameters - so
they fall into exactly that gap. Making the annotation work there is the substance of this
change; the filter endpoints, which do pass a single filter RO, already have a working
field-level annotation mechanism.

## Proposed change

### 1. New annotation

Add `MessageIdWhiteListed` to `eu.domibus.api.validators` (in `Domibus-MSH-api`, beside the
existing `CustomWhiteListed` and `SkipWhiteListed`), targeting `FIELD` and `PARAMETER`,
retention `RUNTIME`. Semantics: *this value is a message identifier supplied by a remote
access point, not user input; validate it against `domibus.sendMessage.messageIdPattern`
rather than against the user-input whitelist and blacklist.*

Per the project convention, the new file needs `@author Ionut Breaz` in its class-level
Javadoc.

Naming is worth a review comment - `@MessageIdWhiteListed` matches the surrounding
`*WhiteListed` family but reads oddly for something that opts *out* of the whitelist.
`@ValidMessageId` would mirror the `/ext` annotation, at the cost of two unrelated
annotations sharing a name across modules.

### 2. Make parameter-level annotations reachable

In `RestQueryParamsValidationInterceptor`:

- Replace the single `ParameterInfo` with a per-parameter-name map. Build it from the
  method's `MethodParameter` list, keying on the `@RequestParam` `value`, and - when the
  method has a single filter RO, as today - from that RO's declared fields. Reading the
  `@RequestParam` value avoids any dependency on the `-parameters` compile flag.
- Keep the existing single-RO path working unchanged so the filter endpoints are not
  regressed.
- Leave `shouldSkipValidation` as it is for `@RequestBody` and method-level
  `@SkipWhiteListed`. Changing the parameter-level `@SkipWhiteListed` behaviour is a
  separate concern and should not ride along with this ticket.

In `ObjectPropertiesMapBlacklistValidator.validateWithEmptyWhitelist`, resolve the
annotation for each entry from that map. When the resolved annotation is
`MessageIdWhiteListed`, validate the value with `DomibusStringUtil.isValidMessageId`
instead of `listValidator.validateWithEmptyWhitelist`, and on failure set a message naming
the real constraint, for example:

    Invalid message id [test~17203@domibus.eu]: does not conform to domibus.sendMessage.messageIdPattern

rather than the current, misleading

    Forbidden character(s) detected in the parameter [messageId]: [~]

### 3. Honour the annotation on request bodies

`ObjectBlacklistValidator.validate`
(`Core/Domibus-MSH/src/main/java/eu/domibus/core/rest/validators/ObjectBlacklistValidator.java:97`)
already reads `field.getAnnotation(CustomWhiteListed.class)` while walking an object graph.
Extend it to recognise `MessageIdWhiteListed` on a field and apply the message-ID
validation to that field. This covers the request-body endpoints listed below.

### 4. Annotate the call sites

**Query parameters** - `Core/Domibus-MSH/src/main/java/eu/domibus/web/rest/MessageResource.java`:

- line 75 `resend` - `messageId`
- line 136 `downloadUserMessage` - `messageId`
- line 148 `checkCanDownload` - `messageId` (the console's pre-check; it fails first and is
  what disables the Download button)
- line 154 `downloadEnvelopes` - `messageId`

**Filter ROs** - `Core/Domibus-MSH/src/main/java/eu/domibus/web/rest/ro/MessageLogFilterRequestRO.java`,
used by `MessageLogResource.getMessageLog` (line 81) and `getCsv` (line 121):

- line 24 `messageId`
- line 42 `refToMessageId`
- line 26 `conversationId` - see open decisions

**Filter ROs** - `Core/Domibus-MSH/src/main/java/eu/domibus/web/rest/ro/ErrorLogFilterRequestRO.java`,
used by `ErrorLogResource.getErrorLog` (line 51) and `getCsv` (line 80):

- line 22 `errorSignalMessageId`
- line 26 `messageInErrorId`

These are message identifiers too. Today an error row for a message whose ID contains `~`
cannot be filtered on the Errors page - the same defect, on a page the ticket does not
mention. Worth confirming in the environment before the fix, so the ticket records it.

**Request bodies** - `Core/Domibus-MSH/src/main/java/eu/domibus/web/rest/ro/MessageLogRO.java`
line 14 `messageId`, reached through `MessageResource.restoreSelectedFailedMessages`
(line 79, `@RequestBody List<MessageLogRO>`) and validated by
`RestBodyValidationInterceptor`. `restoreFilteredFailedMessages` (line 117) takes
`MessageLogFilterRequestRO` as a body and is covered by the RO annotations above.

So the user-visible scope is: download message, download envelopes, the download
pre-check, resend, the Messages grid filter and its CSV export, the Errors grid filter and
its CSV export, and restore-selected-failed-messages.

## Open decisions for the team

- **`conversationId`.** It is AS4-originated like the message ID, so the same reasoning
  applies, but it has no dedicated pattern property. Options: leave it on the user-input
  whitelist (inconsistent, and it will resurface as a ticket), validate it against
  `messageIdPattern` too (convenient, semantically sloppy), or add a property for it (most
  correct, largest scope). Recommend deciding explicitly rather than by omission.
- **Whether to align the `/ext` and console error responses.** They currently report the
  same class of failure with different wording and different status codes. Out of scope
  here, but worth a follow-up ticket.
- **Whether `domibus.userInput.whiteList` should stay read-only.** It is deliberately
  non-writable (`CorePropertyMetadataManagerImpl.java:471-473`), which is defensible for a
  security control but means any future mis-scoping again requires a restart to work
  around. Unchanged by this fix; noted because the ticket surfaced it.

## Tests

Unit:

- `ObjectPropertiesMapBlacklistValidatorTest` - a `messageId` entry annotated
  `MessageIdWhiteListed` passes with `~` and fails with a character outside
  `messageIdPattern`; an unannotated entry keeps today's whitelist behaviour.
- `RestQueryParamsValidationInterceptorTest` - a two-parameter method resolves the
  annotation for the annotated parameter and still validates the other one. This is the
  regression that the current single-parameter assumption would otherwise reintroduce.
- `ObjectBlacklistValidatorTest` - the annotation is honoured on a field inside a request
  body, including inside a `List`.

Integration - the existing `Tomcat/Domibus-MSH-tomcat-common/src/test/java/eu/domibus/ext/rest`
IT classes are the closest precedent for an end-to-end check on the REST layer.

Manual, in `docker_52/compose/test-tomcat10-tomcat10-h2`, against a build with the fix:
re-run the reproduction from `EDELIVERY-17203-reproduction.md` and confirm the message with
ID `test~17203@domibus.eu` downloads and filters, while a message ID violating
`messageIdPattern` is still rejected - with the new, accurate error message.

## Documentation

`domibus-default.properties:800` currently reads "characters that are accepted in user
input (regex expression)". Whatever the outcome, this and the corresponding text in the
distribution `domibus.properties` files (Tomcat, Tomcat-CAS, Weblogic, Weblogic-eu-login,
Wildfly - all at line 1409) should state that the property applies to values entered by a
user in the Admin Console, and not to identifiers received from a remote access point. The
Domibus administration guide needs the same correction; Steven's screenshot on the ticket
shows the current wording explicitly scoped to "submission", which is also inaccurate.

## Out of scope

- The `/ext` API - already correct, verified.
- The WS, JMS and FS plugins - not affected; the whitelist interceptor is registered on
  `/rest/**` only (`DomibusWebConfiguration.java:42`).
- Message ID validation at submission and reception - unchanged, still
  `BackendMessageValidator.validateMessageIdPattern`.


## Implementation

New files:

- `Core/Domibus-MSH-api/src/main/java/eu/domibus/api/validators/MessageIdWhiteListed.java` -
  the marker annotation, `FIELD` and `PARAMETER`, runtime retention.
- `Core/Domibus-MSH/src/main/java/eu/domibus/core/rest/validators/MessageIdParameterValidator.java` -
  delegates to `DomibusStringUtil.isValidMessageId`, treats a blank value as valid (an unused
  search filter carries no identifier), and builds the error message. The offending value is
  deliberately left out of that message: it is request controlled and the message travels back
  to the caller, so echoing it would reflect unvalidated input.

Changed:

- `RestQueryParamsValidationInterceptor` - added `extractMessageIdParameters`, which collects the
  annotated names from the method parameters *and*, for the single filter object methods, from
  that object's fields. This is what closes the multi-parameter gap. Parameter names are read
  from the `@RequestParam` `value`/`name` attribute so the fix does not depend on the
  `-parameters` compile flag. `shouldSkipValidation` is untouched.
- `ObjectPropertiesMapBlacklistValidator` - `Parameter` carries the set of message id parameter
  names; entries in that set take `validateMessageIdParameter` instead of the whitelist path.
  The three-argument `Parameter` constructor is kept so existing callers and tests are unaffected.
- `ObjectBlacklistValidator` - while walking an object graph, a field annotated
  `@MessageIdWhiteListed` is routed to `validateMessageId`, which handles a String, an array or
  any Iterable of Strings. This covers the request body endpoints.
- Annotated: the four `MessageResource` `messageId` parameters; `messageId` and `refToMessageId`
  on `MessageLogFilterRequestRO`; `errorSignalMessageId` and `messageInErrorId` on
  `ErrorLogFilterRequestRO`; `messageId` on `MessageLogRO`.

Tests - `MessageIdParameterValidatorTest`, `MessageIdParameterBlacklistValidatorTest`,
`MessageIdBodyBlacklistValidatorTest`, `RestQueryParamsMessageIdInterceptorTest`. Together with
the pre-existing validator and interceptor tests: 44 run, 0 failures, 1 pre-existing skip.

    export JAVA_HOME=/opt/java/temurin-21
    mvn -o -nsu test -pl Core/Domibus-MSH-api,Core/Domibus-MSH -Dtest="MessageId*Test,RestQueryParamsMessageIdInterceptorTest,Object*BlacklistValidatorTest,Rest*ValidationInterceptorTest,BaseBlacklistValidatorTest" -DfailIfNoTests=false -Dsurefire.failIfNoSpecifiedTests=false

Both modules must be in the reactor: `domibus-api` is resolved from the local repository
otherwise, and the cached snapshot there does not contain the new annotation.

### Still to do

- Rebuild the WAR and re-run the reproduction in `test-tomcat10-tomcat10-h2` to confirm the
  message with id `test~17203@domibus.eu` now downloads and filters on C3, and that an id
  breaking `messageIdPattern` is still rejected with the new message.
- Confirm the Errors page defect before the fix, so the ticket records it.
- Update the property documentation as described above.
