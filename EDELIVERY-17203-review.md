# EDELIVERY-17203 - step by step review

Nine steps, in dependency order: each one only relies on the ones above it. Read top to bottom
and you should never have to jump ahead to understand something.

**How to use this file.** Tick a box when you are happy with that step. If something is
unclear or wrong, write it on the `Q:` line under that step and leave the box unticked - I
answer in place, under your question, and you re-read just that step.

Everything is in commit `61f05563e0` on `bugfix/EDELIVERY-17203-TEMP`. To see one step on its
own: `git show 61f05563e0 -- <path>`.

**Updated after your `refToMessageId` question - steps 7, 8 and 9 only.** Two more places now
carry the annotation: `MessageLogRO.refToMessageId` and
`LatestIncomingMessageRequestRO.userMessageId`. Steps 0 to 6 are **untouched** - your OK marks
on them still hold and there is nothing to re-read above step 7. Not committed; these two
changes sit in the working tree, on top of `61f05563e0`.

---

## Step 0 - What is broken, in one paragraph

`domibus.userInput.whiteList` is documented as the set of characters a user may type. It is
enforced by a Spring interceptor on every `/rest/**` query parameter, and the Admin Console
passes `messageId` as a query parameter. So a message ID containing `~` - legal at reception,
because `domibus.sendMessage.messageIdPattern` allows all printable ASCII - makes an already
stored message impossible to download or even find. The `/ext` API does not have this problem:
it validates message IDs against the pattern property. The fix makes the console do the same.

- [OK] I understand the problem being fixed.

Q:

---

## Step 1 - The new annotation: a label, no behaviour

**File:** `Core/Domibus-MSH-api/src/main/java/eu/domibus/api/validators/MessageIdWhiteListed.java` (new)

An empty marker annotation for `FIELD` and `PARAMETER`, sitting next to the existing
`CustomWhiteListed` and `SkipWhiteListed`. It means: *this value is an AS4 message identifier,
not user input - validate it against `domibus.sendMessage.messageIdPattern` instead of the
user input whitelist.*

It carries no logic. Steps 3, 4 and 5 are what give it meaning.

What to look at: only whether the name and the Javadoc say the right thing. The name is the
one thing here I picked without asking - it matches the surrounding `*WhiteListed` family, but
it reads oddly for something that opts *out* of the whitelist. Renaming it later is a pure
find-and-replace across the eight files below.

- [OK] Annotation and its name are fine, or I have named a replacement.

Q:

---

## Step 2 - The rule: what "valid message id" now means

**File:** `Core/Domibus-MSH/src/main/java/eu/domibus/core/rest/validators/MessageIdParameterValidator.java` (new)

A small Spring component with two methods.

`isValid(String)` delegates to `DomibusStringUtil.isValidMessageId`, which is exactly what the
`/ext` API calls through `MessageIdValidator`. That is the whole point of the fix: one rule,
already in production, now used by both APIs. It also brings the 255 character limit along.

The one deliberate difference: **a blank value is valid**. `isValidMessageId` returns false for
blank, and an unused search filter sends an empty `messageId`, so without this every Messages
page load would fail.

`getErrorMessage(String location)` names the parameter and the property but **never includes
the offending value**. The class Javadoc on `ObjectPropertiesMapBlacklistValidator` warns about
reflecting XSS back to the caller, and the existing code only ever echoes forbidden
*characters*, never the value. The result is less specific than the old message but names the
real constraint:

    Invalid message id in [messageId]: it does not conform to domibus.sendMessage.messageIdPattern

Two judgement calls to confirm: the blank-is-valid rule, and dropping the value from the message.

- [OK] The rule and the error message are what we want.

Q:

---

## Step 3 - Query parameters, part 1: finding which parameters are message IDs

**File:** `Core/Domibus-MSH/src/main/java/eu/domibus/web/rest/validators/RestQueryParamsValidationInterceptor.java`

**This is the only structurally interesting change. If you review one step closely, make it this one.**

The reason the fix is not just "add the annotation" is that the whitelist had no per-parameter
granularity:

- `shouldSkipValidation` skips the **entire request** if any parameter is annotated. Marking
  `messageId` with the existing `@SkipWhiteListed` would have silently stopped validating
  `mshRole` on the same method.
- `extractMethodParameterInfo` resolved type information **only for single-parameter methods** -
  its own comment says "now all GET methods have maximum one Request Parameter that contain all
  fields". The download endpoints take `(messageId, mshRole)`, so they fell straight through
  this gap and no annotation of any kind would have been read.

The new `extractMessageIdParameters` collects annotated names from two places and returns just
the names:

- the method parameters themselves - this is what closes the gap for the download endpoints;
- the fields of the single filter object, when there is one - this is what covers the grids.

`getRequestParameterName` reads the name from the `@RequestParam` `value` or `name` attribute
rather than from the compiled parameter name, so the fix does not depend on the project being
compiled with `-parameters`.

`shouldSkipValidation` is deliberately left alone. Making parameter-level `@SkipWhiteListed`
granular is the same class of problem but a separate change, and mixing it in would widen the
blast radius of this ticket.

What to check: that collecting *names* rather than annotation instances is enough for you, and
that reading the name off `@RequestParam` is right for this codebase.

- [OK] The approach to resolving the annotation is sound.

Q: 

---

## Step 4 - Query parameters, part 2: applying the rule

**File:** `Core/Domibus-MSH/src/main/java/eu/domibus/core/rest/validators/ObjectPropertiesMapBlacklistValidator.java`

`Parameter` now also carries the set of names from step 3. In the validation loop, a key in
that set takes a new branch and `continue`s; every other key goes down the existing whitelist
path, untouched:

```java
if (value.isMessageIdParameter(pair.getKey())) {
    ValidationResult messageIdResult = validateMessageIdParameter(pair.getKey(), pair.getValue());
    if (messageIdResult.isInvalid()) {
        return messageIdResult;
    }
    continue;
}
```

`validateMessageIdParameter` checks every value for that key and returns
`ValidationResult.invalid(emptyList())` on failure - the empty list because the constraint is a
pattern, not a character set, so there is no meaningful "forbidden characters" list to report.

The three-argument `Parameter` constructor is kept and delegates to the new four-argument one,
so existing callers and tests compile unchanged.

What to check: that the exemption is per key and not per request - this is the guarantee that
step 3's rejected alternative would have broken. There is a test for exactly this in step 9.

- [OK] The query parameter path is correct.

Q:

---

## Step 5 - Request bodies: the same rule while walking an object graph

**File:** `Core/Domibus-MSH/src/main/java/eu/domibus/core/rest/validators/ObjectBlacklistValidator.java`

Restore-selected-failed-messages sends the message IDs in the body, not the query string, so it
goes through a different validator. This one already walks an object graph reading
`@CustomWhiteListed` per field; the change adds one branch beside it:

```java
if (field.getAnnotation(MessageIdWhiteListed.class) != null) {
    validateMessageId(value, fieldPath);
} else {
    validate(value, fieldPath, field.getAnnotation(CustomWhiteListed.class));
}
```

`validateMessageId` handles a String, an array, or any Iterable of Strings, and ignores
anything else with a trace log rather than throwing - annotating a non-String field is a coding
mistake, not a request error, and should not turn into a 400 for the caller.

What to check: whether silently ignoring a misannotated field is the behaviour you want, or
whether it should fail loudly.

- [OK] The request body path is correct.

Q:

---

## Step 6 - Applying it: the download and resend endpoints

**File:** `Core/Domibus-MSH/src/main/java/eu/domibus/web/rest/MessageResource.java`

Four parameters annotated, one import added. These are the endpoints from the reproduction:

- `downloadUserMessage` - the actual download
- `checkCanDownload` - the console's pre-check, which fails first and is what disables the button
- `downloadEnvelopes` - envelope download
- `resend` - not in the ticket, but the same shape and the same defect

What to check: nothing subtle, just that these are the right four and that `mshRole` on the
same methods is deliberately left on the whitelist.

- [OK] The right endpoints are annotated.

Q:

---

## Step 7 - Applying it: the query filter objects

*Retitled from "the grids": one of the three is not a grid. No renumbering.*

**Files:** `web/rest/ro/MessageLogFilterRequestRO.java`, `web/rest/ro/ErrorLogFilterRequestRO.java`,
`web/rest/ro/LatestIncomingMessageRequestRO.java`

These are the request objects Spring binds from query parameters, so they go through the
field-annotation path described in step 3.

On `MessageLogFilterRequestRO`: `messageId` and `refToMessageId`. Covers the Messages grid filter
and its CSV export.

On `ErrorLogFilterRequestRO`: `errorSignalMessageId` and `messageInErrorId`. These are message
identifiers too, so the Errors page has the same defect - **not on the ticket, and I have not
confirmed it in a running environment.** Worth reproducing before you post, so the ticket records
the real scope.

On `LatestIncomingMessageRequestRO`: `userMessageId` - **added after your question.** Bound by
`MessageLogResource.getLastTestReceived` (line 161) and passed to
`testService.getLastTestReceivedWithErrors`. This is the Connection Monitoring page. Honest
caveat: those test message IDs are generated by Domibus itself, so they are UUIDs and this one
would never have failed in practice. I annotated it for consistency, not to fix an observed
defect - it is the one addition with no realistic reproduction behind it. Say the word if you
would rather leave it out. `partyId` and `senderPartyId` on the same object stay on the
whitelist: those really are user input.

`conversationId` on `MessageLogFilterRequestRO` is **deliberately not annotated**, per your
decision to defer that question. It is AS4-originated like the message ID, so the same argument
applies to it, but it has no pattern property of its own and inventing one is a bigger scope.
After this update it is the only message-ish identifier still on the user input whitelist, so
when you pick it up the question to settle is whether it gets `messageIdPattern` or a property
of its own.

- [OK] Coverage is right, the Connection Monitoring addition is wanted, and leaving
      `conversationId` out is understood.

Q:

---

## Step 8 - Applying it: the restore-selected body

**File:** `Core/Domibus-MSH/src/main/java/eu/domibus/web/rest/ro/MessageLogRO.java`

Two fields: `messageId`, and `refToMessageId` - **the latter added after your question.** This is
the object posted as a list by `MessageResource.restoreSelectedFailedMessages`, and it is what
makes step 5 reachable.

`refToMessageId` was a genuine miss rather than a judgement call. The clincher: at reception
`BackendMessageValidator.validateRefToMessageId` (line 171) validates it against
`messageIdPattern` through the *same* method as `messageId`. The two are already governed
identically by the MSH, so treating them differently in the console was indefensible. Without
this, restore-selected still failed for a message whose *reference* contained `~`, even though
its own ID was fine.

`conversationId` on this object is left alone, consistent with step 7.

Full user-visible scope of the fix, for the ticket: download message, download envelopes, the
download pre-check, resend, the Messages grid filter and its CSV export, the Errors grid filter
and its CSV export, restore-selected-failed-messages (both `messageId` and `refToMessageId`), and
the Connection Monitoring last-test-received lookup.

That is every message identifier field and parameter reaching `/rest/**`. I re-checked all of
them for this update. Deliberately excluded: `ErrorLogRO`, `TestServiceMessageInfoRO` and
`RestoreSelectedFailedMessagesResponseRO`, which are response objects - nothing validates an
outbound response, so annotating them would be noise; and `LatestOutgoingMessageRequestRO`, which
carries party IDs only.

- [OK] Scope list matches what we intend to fix.

Q:

---

## Step 9 - Tests

Four new classes, one existing class touched (a mock added to
`ObjectPropertiesMapFieldBlacklistValidatorTest` for the new constructor argument).

- `MessageIdParameterValidatorTest` - the rule from step 2, including blank-is-valid and that
  the error message does not echo the value.
- `MessageIdParameterBlacklistValidatorTest` - step 4. The one worth reading is
  `theOtherParametersOfTheSameRequestAreStillWhitelistValidated`: it asserts that exempting
  `messageId` does not exempt `mshRole`, which is precisely the trap the naive fix falls into.
- `MessageIdBodyBlacklistValidatorTest` - step 5, using the real shipped whitelist and blacklist
  values so the `~` case is genuine rather than mocked.
- `RestQueryParamsMessageIdInterceptorTest` - step 3. Includes a test that reads the real
  `MessageResource` methods, so removing an annotation in step 6 breaks the build. **Updated:**
  one more case asserting `LatestIncomingMessageRequestRO` resolves to exactly `userMessageId`,
  and that `partyId` stays on the whitelist.

Result after the update: 34 tests run, 0 failures, 0 skipped, across the new classes and all five
pre-existing validator and interceptor classes. (The earlier figure of 44 with 1 skip counted two
extra pre-existing classes that this run did not select; nothing regressed.)

Gap worth knowing: `MessageLogRO.refToMessageId` from step 8 has no test of its own. It goes down
exactly the same path as `MessageLogRO.messageId`, which `MessageIdBodyBlacklistValidatorTest`
does cover, so the mechanism is tested - but the specific field is not, and nothing would fail if
someone removed that annotation. Say if you want one added.

    export JAVA_HOME=/opt/java/temurin-21
    mvn -o -nsu test -pl Core/Domibus-MSH-api,Core/Domibus-MSH -Dtest="MessageId*Test,RestQueryParamsMessageIdInterceptorTest,Object*BlacklistValidatorTest,Rest*ValidationInterceptorTest,BaseBlacklistValidatorTest" -DfailIfNoTests=false -Dsurefire.failIfNoSpecifiedTests=false

Both modules must be in the reactor: `domibus-api` otherwise resolves from `~/.m2`, whose
cached snapshot has no `MessageIdWhiteListed`.

- [OK] Test coverage is adequate.

Q:

---

## Not changed, on purpose

- `/ext/**` - already correct, verified returning 200 for `test~17203@domibus.eu`.
- Message ID validation at submission and reception - still `BackendMessageValidator`, untouched.
- The WS, JMS and FS plugins - the interceptor is registered on `/rest/**` only.
- `domibus.userInput.whiteList` itself - same name, same value, same read-only metadata. It just
  stops being applied to identifiers.
- The property documentation - still says "characters that are accepted in user input". Needs
  updating in `domibus-default.properties:800` and the five distribution `domibus.properties`
  files at line 1409, plus the administration guide. Not done.

---

## Still to verify

Partly done - the fixed WAR is deployed on C3 and the first three items below are settled.

- [OK] Rebuild the WAR and re-run the reproduction on C3: `test~17203@domibus.eu` downloads and
      filters, and an ID breaking `messageIdPattern` is still rejected with the new message.
- [Too late] Confirm the Errors page defect from step 7 exists before the fix. The fixed WAR is
      already deployed, so the *before* state can no longer be observed. Not worth rebuilding a
      pre-fix WAR for: the Errors filter goes through the same interceptor and the same filter
      object as the Messages filter, whose before-state was reproduced. Worth phrasing carefully
      on the ticket - report it as the same defect by construction, not as separately observed.
- [OK] Check the CSV exports for both grids, which share the filter objects but not the code path
      into them.

      Verified 2026-09-04 with `TODO/test_17203_csv.http`, responses saved under `TODO/out/`.
      The Messages export returned the real row for `test~17203@domibus.eu`:

          Message Id,From Party Id,To Party Id,Message Status,Received,AP Role,Conversation Id,Ref To Message Id
          test~17203@domibus.eu,domibus-blue,domibus-red,RECEIVED,2026-09-04 08:57:55GMT+0000,RECEIVING,...

      so the export path filters and writes the row, not merely passes validation. The control
      row is identical apart from the tilde. The negative check still returns
      `Invalid message id in [messageId]: it does not conform to domibus.sendMessage.messageIdPattern`,
      so the exemption did not widen into accept-anything.

      Two results in that run are **inconclusive, not passing**: the `refToMessageId` export and
      the Errors export both returned a header with zero rows, because no data on C3 matches
      either filter. That proves the parameters are no longer rejected; it does not prove they
      filter. See the next item.

      Note for anyone re-running it: the `fields` parameters on the Messages export are required.
      `MessageLogResource.getExcludedProperties` (line 166) excludes every column *not* listed in
      `fields`, and the RO returns an empty list when the parameter is absent - so omitting it
      writes an empty file even when rows match.
- [OK] Prove `refToMessageId` end to end.

      Verified 2026-09-04. A message `test~17203~new@domibus.eu` was submitted carrying
      `<ns:RefToMessageId>test~17203@domibus.eu</ns:RefToMessageId>`; it was accepted and received
      on C3, confirming `BackendMessageValidator.validateRefToMessageId` (line 171) lets `~`
      through on the way in. Request 3 of `test_17203_csv.http`, filtering on
      `refToMessageId=test~17203@domibus.eu`, then returned it:

          test~17203~new@domibus.eu,domibus-blue,domibus-red,RECEIVED,2026-09-04 09:54:40GMT+0000,RECEIVING,...,test~17203@domibus.eu

      This closes the gap: `refToMessageId` was the one annotation added on reasoning alone, with
      no unit test of its own (step 9) and no runtime evidence. It now has the second.

      The test message carries `~` in its own ID as well as in the reference, which does not
      weaken the result: the whitelist rejects in the interceptor, on the query parameter, before
      any row is read - so the stored row's contents cannot mask a missing annotation. Had
      `refToMessageId` not been annotated, that request would have been a 400 either way.
- [ ] Check `restoreSelectedFailedMessages` from the Messages grid with a `~` message selected.
      `test~17203~new@domibus.eu` is the convenient candidate: its body carries `~` in both
      `messageId` and `refToMessageId`, so one attempt exercises both annotations on the request
      body path (step 5), which no runtime check has touched yet.
- [ ] Connection Monitoring last-test-received - low priority, since Domibus generates those IDs
      itself and they are always UUIDs.

## One thing to check that is not mine

Commit `61f05563e0` also contains a 17 line change to `Notice.md` that did not come from this
work. Worth a look before the commit goes anywhere.
