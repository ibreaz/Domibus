-- IT fixture equivalent to EDELIVERY-17392-clear-legacy-party-to-recipient in
-- domibus-sql's db/upgrade/5.2.2/changelog-5.2.2-delta.xml.
-- PARTY_TO never used finalRecipient as its lookup input. Preserve the historical
-- lookup metadata for retention, but release this misleading recipient binding.
UPDATE TB_DDC_LOOKUP SET FINAL_RECIPIENT = NULL
WHERE DYNAMIC_DISCOVERY_VALUE_SOURCE = 'PARTY_TO' AND LOOKUP_KEY IS NULL;
