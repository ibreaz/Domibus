# Envelopes of the message security regression tests

This folder holds the SOAP/AS4 envelopes that the regression tests of the message security checks load. Domibus takes
its security decisions on an incoming message from the verification results of WSS4J, and must reject the envelopes
below that are marked as rejected.

## Files

| File | Finding | Role |
| --- | --- | --- |
| `F1-signature-wrapping.xml` | F1 | Envelope that must be rejected |
| `F3-encryption-decoy.xml` | F1 with F3 | Envelope that must be rejected |
| `F2-sender-certificate-confusion.xml` | F2 | Envelope that must be rejected |
| `F4-forged-receipt.xml` | F4 | Response that must be rejected |
| `F4-wrapped-receipt.xml` | F4 | Response that must be rejected |
| `F4-push-user-message.xml` | F4 | Supporting file: a sent push user message |
| `F4-held-message-request.xml` | F4 | Supporting file: a sent message as the sender keeps it |

## Reading the files

- Signatures, certificates, digests and cipher values are `PLACEHOLDER_*`: the structure is faithful, the crypto is not.
  Tests that need real cryptography produce it at runtime.
- The regression tests are the classes whose name contains the finding (`F1` to `F4`) under
  `Core/Domibus-MSH/src/test/java`.
- The scenarios are documented with the ticket of the change that added these files.
