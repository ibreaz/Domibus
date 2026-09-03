# EDELIVERY-17203 - Reproduction

**Ticket:** Revise the use of `domibus.userInput.whiteList=` when downloading messages
**Version:** Domibus 5.2.2 (verified on `5.2.2-JEE10-SNAPSHOT`)
**Related:** EDELIVERY-16336

A message whose ID contains a character outside `domibus.userInput.whiteList` is accepted,
transferred and stored normally, but afterwards cannot be downloaded or even found through
the Admin Console. The property is documented as governing *user input*, yet it decides
whether an already-received message is retrievable.

## Environment

`docker_52` compose project `test-tomcat10-tomcat10-h2`:

- C2 = `tomcatc2` / `domibus-blue`, Admin Console on <http://localhost:18080/domibus>
- C3 = `tomcatc3` / `domibus-red`, Admin Console on <http://localhost:28080/domibus>
- WS plugin submit endpoint on C2: `http://localhost:18080/domibus/services/wsplugin`

Started with:

    . ./setenv52.sh
    cd docker_52/run/test-tomcat10-tomcat10-h2
    ./1_buildImages.sh
    ./2_startup.sh && ./3_runTestsContainer.sh --result-folder=../../soapui-ws-results

## Precondition

No configuration change is needed to reproduce this. `domibus.userInput.whiteList` is
shipped commented out in the deployed `conf/domibus/domibus.properties` (line 1410), so
the file reads as if no whitelist were configured - but the Admin Console Properties page
shows the effective value inherited from `domibus-default.properties`:

    domibus.userInput.whiteList = ^[\w\-\.: @]*$

**Verified in the running C3.** This is the first trap in the ticket: the deployment looks
unconfigured while a restrictive default is active.

## Steps to reproduce

Submit a PUSH message from C2 through the WS plugin, setting an explicit message ID that
contains `~`. The only change from the standard TC1 submit envelope is the `MessageInfo`
block, added as the first child of `ns:UserMessage`:

```xml
<soap:Envelope xmlns:soap="http://www.w3.org/2003/05/soap-envelope"
               xmlns:ns="http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/"
               xmlns:eu="http://eu.domibus.wsplugin/">
   <soap:Header>
      <ns:Messaging>
         <ns:UserMessage mpc="http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMPC">
            <ns:MessageInfo>
               <ns:MessageId>test~17203@domibus.eu</ns:MessageId>
            </ns:MessageInfo>
            <ns:PartyInfo>
               <ns:From>
                  <ns:PartyId type="urn:oasis:names:tc:ebcore:partyid-type:unregistered">domibus-blue</ns:PartyId>
                  <ns:Role>http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender</ns:Role>
               </ns:From>
               <ns:To>
                  <ns:PartyId type="urn:oasis:names:tc:ebcore:partyid-type:unregistered">domibus-red</ns:PartyId>
                  <ns:Role>http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/receiver</ns:Role>
               </ns:To>
            </ns:PartyInfo>
            <ns:CollaborationInfo>
               <ns:Service type="tc1">bdx:noprocess</ns:Service>
               <ns:Action>TC1Leg1</ns:Action>
            </ns:CollaborationInfo>
            <ns:MessageProperties>
               <ns:Property name="originalSender">urn:oasis:names:tc:ebcore:partyid-type:unregistered:C1</ns:Property>
               <ns:Property name="finalRecipient">urn:oasis:names:tc:ebcore:partyid-type:unregistered:C4</ns:Property>
            </ns:MessageProperties>
            <ns:PayloadInfo>
               <ns:PartInfo href="cid:message">
                  <ns:PartProperties>
                     <ns:Property name="MimeType">text/xml</ns:Property>
                  </ns:PartProperties>
               </ns:PartInfo>
            </ns:PayloadInfo>
            <ns:ProcessingType>PUSH</ns:ProcessingType>
         </ns:UserMessage>
      </ns:Messaging>
   </soap:Header>
   <soap:Body>
      <eu:submitRequest>
         <payload payloadId="cid:message" contentType="text/xml">
             <value>PD94bWwgdmVyc2lvbj0iMS4wIiBlbmNvZGluZz0iVVRGLTgiPz4KPGhlbGxvPndvcmxkPC9oZWxsbz4=</value>
         </payload>
      </eu:submitRequest>
   </soap:Body>
</soap:Envelope>
```

`MessageId` is optional in the WS plugin schema (`webservicePlugin-header.xsd:73`, type
`max255-non-empty-string`) and `StubDtoTransformer.populateMessageInfo` (line 222) passes
the client value straight into the `Submission`, so the submitted ID is the one stored on
both access points.

1. Submit the envelope above to C2. The submission is **accepted**.
2. The message is sent and received normally - ACKNOWLEDGED on C2, RECEIVED on C3.
3. On the C3 Admin Console, open **Messages** and try to download the message.

### Actual result

The download fails. On C3 the UI shows:

    Could not download message. Forbidden character(s) detected in the parameter [messageId]: [~]

Filtering the Messages grid by `test~17203@domibus.eu` fails as well:

    Error loading data for 'Message Logs' component: Forbidden character(s) detected in the parameter [messageId]: [~]

So the message is not merely undownloadable - it cannot be located through the console at
all. Both messages come from `ObjectPropertiesMapBlacklistValidator.java:76`.

### Expected result

The message downloads, as any other message does.

### Control

The identical scenario with `test17203@domibus.eu` (same ID, tilde removed) works end to
end on C3: the message arrives, is found by the Message Id filter, and downloads normally.
The two runs differ by exactly one character, in the same environment, in the same session,
with no configuration change between them.

## Root cause

Two properties disagree about what a legal message ID is:

- `domibus.sendMessage.messageIdPattern` = `^[\x20-\x7E]*$`
  (`domibus-default.properties:742`) accepts all printable ASCII, so `~` is a legal ID at
  submission time. Enforced by `BackendMessageValidator.validateMessageIdPattern`
  (`Core/Domibus-MSH/src/main/java/eu/domibus/core/plugin/handler/BackendMessageValidator.java:177`).
- `domibus.userInput.whiteList` = `^[\w\-\.: @]*$`
  (`domibus-default.properties:801`) does not contain `~`.

The Admin Console download endpoints take `messageId` as a **query parameter** and carry no
`@SkipWhiteListed` or `@CustomWhiteListed`
(`Core/Domibus-MSH/src/main/java/eu/domibus/web/rest/MessageResource.java`):

- line 136 - `/rest/internal/user/message/download`
- line 148 - `/rest/internal/user/message/exists` (the console's pre-check, fails first)
- line 154 - `/rest/internal/user/message/envelopes`

`RestQueryParamsValidationInterceptor` is registered for `/rest/**`
(`Core/Domibus-MSH/src/main/java/eu/domibus/web/spring/DomibusWebConfiguration.java:42`).
Its `preHandle` (line 47) routes every query parameter through
`ObjectPropertiesMapBlacklistValidator` and on to
`BaseBlacklistValidator.whiteListValidate`
(`Core/Domibus-MSH/src/main/java/eu/domibus/core/rest/validators/BaseBlacklistValidator.java:167`),
which regex-matches the value against the user-input whitelist. The request is rejected
before any business logic runs, which is why the failure is identical for download, envelope
download, and the message-log search.

### It is the whitelist, not the blacklist

`~` is **not** in `domibus.userInput.blackList` (`'"(){}[];,+=%&*#<>/\`). It fails the
whitelist only, which isolates the cause precisely.

### No runtime workaround

`domibus.userInput.blackList` is runtime-writable, but the whitelist is deliberately
read-only and shows as RO in the Admin Console Properties page
(`Core/Domibus-MSH/src/main/java/eu/domibus/core/property/CorePropertyMetadataManagerImpl.java:471-473`):

```java
DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_USER_INPUT_BLACK_LIST, Type.FREE_TEXT),
// white list is read-only because it validates all userInputs
DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_USER_INPUT_WHITE_LIST, Type.REGEXP),
```

A message stuck behind the whitelist therefore requires editing `domibus.properties` and
restarting the server. In the docker setup the config directory is bind-mounted
(`./c3/conf/domibus:/data/tomcat/conf/domibus`) and the entrypoint skips reconfiguration on
restart (the `.configured` marker already exists), so an edit to line 1410 followed by
`docker compose restart tomcatc3` is enough to demonstrate the fix direction.

## The correct behaviour already exists elsewhere in the product

The `/ext/**` REST API is **not** covered by the whitelist interceptor
(`DomibusExtWebConfiguration.addInterceptors` registers only MDC and authentication
interceptors, line 36). Its download endpoints validate `messageId` against
`domibus.sendMessage.messageIdPattern` instead, via `@ValidMessageId`:

- `Core/Domibus-MSH-ext-services-delegate/src/main/java/eu/domibus/ext/rest/UserMessageExtResource.java:80` - `downloadUserMessageEnvelope`
- `Core/Domibus-MSH-ext-services-delegate/src/main/java/eu/domibus/ext/rest/UserMessagePayloadExtResource.java:92` - `downloadPayloadByMessageId`
- `Core/Domibus-MSH-ext-services-delegate/src/main/java/eu/domibus/ext/rest/validator/MessageIdValidator.java:51`

**Verified on C3.** `GET /domibus/ext/messages/usermessages/test~17203@domibus.eu/envelope`
returns **200** with the envelope XML, for the same message ID that the Admin Console
refuses with `Forbidden character(s) detected in the parameter [messageId]: [~]`.

The same product therefore applies two different rules to the same identifier depending on
which download path is used, and the Admin Console is the outlier: the behaviour this
ticket proposes already exists in Domibus and already works.

The split is incidental rather than designed. `RestQueryParamsValidationInterceptor` reads
only `request.getParameterMap()`, so it sees the console's `?messageId=...` query parameter
but never the ext API's `/{messageId}` path variable. Whether the user-input whitelist
applies to a message ID therefore depends on where that ID sits in the URL - which is not a
distinction anyone would choose deliberately, and is the clearest argument that the
whitelist is being applied here by accident rather than by intent.

The `/ext` request used is kept in `TODO/test_17203.http`.

## Implications for the proposed fixes

- **Adding `~` to the default whitelist** (suggested in EDELIVERY-16336) only moves the
  boundary. Every printable ASCII character outside `[\w\-\.: @]` reproduces the issue
  identically - `!`, `$`, `^`, `|`, `'` all work as repro cases.
- **Switching to `domibus.sendMessage.messageIdPattern`** (suggested by Silvia and Francois)
  matches what the `/ext/**` API already does *and is verified to work*, and answers
  Steven's objection directly: the
  value is not user input, it is an identifier the remote access point chose and Domibus
  already accepted at reception. Concretely this means annotating `messageId` on the three
  `MessageResource` endpoints so the whitelist interceptor skips it, and validating it
  against the message-ID pattern instead.
- **Documentation** must be updated either way. The current comment - "characters that are
  accepted in user input" - does not describe a property that also gates message retrieval.

## Variants worth testing

Same submit, different message IDs, all expected to reproduce:

    test!17203@domibus.eu
    test$17203@domibus.eu
    test^17203@domibus.eu
    test|17203@domibus.eu
