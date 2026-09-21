# Domibus Rate Limiter: Hazelcast Token Leasing Technical Design

Technical details for clustered storage, bucketed sliding-window accounting, token leasing, and implementation decisions.

## 1. Purpose

The goal is to enforce Domibus rate limits consistently across a cluster without writing to Hazelcast on every request. The proposed version 1 design uses Hazelcast only when a node needs to reserve a small batch of tokens. The node then consumes those tokens locally.

## 2. High-Level Flow

- Domibus extracts rate-limiter keys from the submission, dispatcher, or receiving context.

- Domibus resolves the matching RateLimitConfig from domibus.properties.

- If the node has a valid local lease for the key, it consumes one local token and does not contact Hazelcast.

- If the local lease is missing or exhausted, the node asks Hazelcast to atomically reserve a small batch of tokens.

- Hazelcast stores aggregate reservations in compact time buckets and returns a LeaseResult.

- Version 1 does not return unused tokens; unused reservations expire naturally when their bucket leaves the sliding window.

## 3. Main Runtime Objects

| Object | Where It Lives | Purpose |
| --- | --- | --- |
| RateLimitKey | Domibus node | Identifies tenant, direction, rule, and normalized composite key. |
| RateLimitConfig | Domibus node and EntryProcessor payload | Defines limit, window, bucket size, lease size, and config hash. |
| RateLimiterClusterState | Hazelcast IMap value | Stores aggregate reservations per time bucket for one limiter key. |
| LocalLease | Domibus node memory | Stores remaining locally consumable tokens for one limiter key. |
| LeaseResult | Returned from Hazelcast | Reports granted tokens, retry-after, and lease expiry. |

## 4. Design Decisions

Agreed design decisions are grouped here by topic, with their implementation follow-ups. Open implementation questions are listed in chapter 13 and in the relevant decision sections.

### 4.1 Rule Model and Evaluation

#### 4.1.1 Keep RateLimiterRule and RateLimitConfiguration Separate

Domibus should keep both RateLimiterRule and RateLimitConfiguration. They describe different layers of the rate-limiter design and should meet only after a request has been matched to a configured rule.

| **Object** | **Responsibility** | **Used By** |
| --- | --- | --- |
| RateLimiterRule | Property-level, domain-scoped rule. It contains the rule name, description, enabled flag, direction, match expression, and the limiter configuration. It answers whether a configured rule applies to the current request. | Configuration provider and rule resolution before rate limiting is executed. |
| RateLimitConfiguration | Algorithm-level configuration. It contains ruleId, limit, windowMillis, bucketMillis, maxLeaseUnits, maxLeasePercentage, leaseTtlMillis, and costType. It answers how the token-leasing sliding window behaves once a rule applies. | DefaultRateLimiterService, Hazelcast EntryProcessor, and storage implementations. |
| ResolvedRateLimitRule | Runtime boundary object created only after matching. It pairs the generated RateLimitKey with the RateLimitConfiguration that must be enforced. | ConfiguredRateLimiterService when evaluating all matching rules for a request. |

This split keeps the core limiter generic. The token-leasing service and Hazelcast storage do not need to know about Domibus property syntax, enabled flags, descriptions, directions, or match expressions. They receive only RateLimitKey, RateLimitConfiguration, and the request cost.

Using only RateLimiterRule would work technically, but it would couple rule selection to limiter execution and force the EntryProcessor and storage code to carry fields that are irrelevant once matching has already happened.

Decision: keep RateLimitConfiguration separate. Use RateLimiterRule for configured rule matching, then use ResolvedRateLimitRule as the runtime pair that crosses into the limiter execution layer.

#### 4.1.2 Deterministic Rule Evaluation Order

When several configured rules can apply to the same Domibus request, Domibus should evaluate them in a stable order. The order should make the most specific and usually most useful rule visible first, while preserving correctness by still requiring every matching rule to pass.

The implementation orders rules as follows:

- Specific non-global rules before global rules. In Java, Comparator.comparing(RateLimiterRule::isGlobal) sorts false before true, so rules with a match expression are evaluated before broad global rules.

- Lower configured limit before higher configured limit within the same specificity level. This normally checks the stricter quota first and can reject earlier.

- Rule name as the final tie-breaker. This makes the order deterministic when two rules have the same specificity and limit.

An accepted request must satisfy all matching rules, but evaluation stops at the first rejection. Tokens already consumed from earlier rules are not restored. Consequently, ordering affects not only which rejection is reported but also which quotas are consumed and the capacity available to subsequent requests. Rules after the rejecting rule are not evaluated. See section 4.1.3.

One nuance is that sorting by the numeric limit is only a deterministic heuristic. A lower numeric limit is not always semantically stricter when windows or cost types differ, for example 25 requests per minute versus 100 requests per hour. The ordering is therefore used for predictability and useful early rejection, not as the definition of rule correctness.

Pseudo-code:

```java
rules.stream()
    .sorted(Comparator
        .comparing(RateLimiterRule::isGlobal)
        .thenComparing(rule -> rule.getConfiguration().getLimit())
        .thenComparing(RateLimiterRule::getRuleName))
    .toList();
```

#### 4.1.3 Keep Earlier Consumption When a Later Rule Rejects

For version 1, keep the tokens consumed from earlier matching rules even when a later matching rule rejects the same request. Do not restore those tokens to local leases or refund their reservations to Hazelcast. This retains the current sequential behavior of ConfiguredRateLimiterService and avoids a multi-rule rollback mechanism.

Evaluate matching rules in the deterministic order described in section 4.1.2. Each rule that grants admission consumes the request cost immediately. If a rule cannot grant admission because its quota is exhausted, reject the request and stop evaluation. The rejecting rule consumes no additional tokens, and later rules are not evaluated or charged.

For example, assume four matching rules evaluated in order A, B, C, D, a cost of one token per rule, one-token leases, and no concurrent requests, configuration changes, or expiration during the example:

| Rule | Available units before the request | Available units after the request | Result |
| --- | --- | --- | --- |
| A | 6 | 5 | Passes; consumption is retained. |
| B | 8 | 7 | Passes; consumption is retained. |
| C | 0 | 0 | Rejects; consumes nothing further. |
| D | 30 | 30 | Not evaluated. |

The message is not admitted, but A and B remain charged. Six such rejected attempts can exhaust A while no message passes all checks. This is an accepted consequence of the version 1 policy: earlier rule consumption accounts for attempts reaching those rules, not exclusively for messages admitted by every rule. Changing the rule order can change which quotas are consumed.

The comparison with HAProxy concerns retaining earlier accounting, not reproducing all of its counter semantics. A track-before-deny HAProxy configuration can count the attempt in the rejecting rule too; Domibus must not grant nonexistent tokens or exceed its reservation allowance to emulate that counter update. Separate attempt and rejection metrics can describe rejected traffic without consuming unavailable quota. Rate limiter state remains aggregate counters and reservations, not a record or timestamp for every request.

This policy does not require a Hazelcast update per request. Requests consume valid local lease tokens as before; shared state is updated only when acquiring a lease. Existing reservations, including unused units in a newly acquired batch, remain until their buckets leave the sliding window. The same no-rollback behavior applies with local storage.

Implementation follow-up: retain the existing behavior, add a regression test proving that earlier consumption remains after a later rejection, and align the evaluation-order JavaDoc with section 4.1.2. No local refund API or shared lease-return mechanism is required for this decision.

### 4.2 Cluster State and Failures

#### 4.2.1 Fresh Quota After a Complete Cluster Restart

For version 1, a fresh quota is acceptable after the entire Hazelcast cluster stops and restarts. In the current Domibus deployment, Hazelcast runs embedded inside each Domibus JVM. Stopping all Domibus nodes therefore also stops all Hazelcast members.

Rate limiter reservations and local token leases are held in memory. After this complete shutdown, the restarted cluster can create empty reservation state and grant leases from each rule's full configured allowance. It does not need to recover previous reservations or wait for the previous sliding window to expire. Durable persistence of rate limiter state is not required for version 1.

For example, a rule allows 100 requests per five minutes and all 100 have been consumed. If every Domibus node stops and the cluster restarts one minute later, the rule may grant another 100 requests. Exceeding 100 requests across a five-minute period that spans this restart is an accepted consequence of this decision.

The configured rules and limits still apply after restart; only the usage history starts fresh. Consequently, the configured limit is not guaranteed across a complete cluster restart. The decision covers a complete cluster shutdown and restart. Quota preservation during an individual member failure is covered in section 4.2.2, and protection from eviction is covered in section 4.2.3. Rolling restart procedures remain a separate design decision.

#### 4.2.2 Preserve Reservations After a Single Node Crash

For version 1, existing reservations should survive a single Domibus node crash while the other cluster nodes continue running. Configure the rate limiter Hazelcast map with one synchronous backup (backupCount=1), so another member holds a copy of the reservation state. This protection assumes that the backup has been established on a member that survives the failure.

For example, nodes A, B, and C share a limit of 100 requests per five minutes. All 100 tokens have been reserved, and node A owns the corresponding map entry. If A crashes, the surviving backup must retain those reservations. Nodes B and C must not receive a fresh allowance simply because the owner of the entry failed; capacity becomes available as the existing reservations leave the sliding window.

Local leases on the crashed node are lost, but their unused tokens remain reserved in the shared state until their buckets leave the window, as required by the version 1 no-return policy. The backup protects shared reservation state; it does not restore the crashed node's local leases.

The additional cost is storing one in-memory replica and synchronously replicating shared state updates during lease acquisition. Requests served from an existing local lease continue to consume tokens locally. These in-memory backups do not provide persistence across a complete cluster shutdown; the fresh-quota decision in section 4.2.1 still applies.

#### 4.2.3 Never Evict Active Reservations to Free Space

For version 1, Hazelcast must not delete reservations that still count toward a quota in order to free cache space. Configure the rate limiter map with EvictionPolicy.NONE. Size-based LRU or LFU eviction is unsuitable for this reservation store because deleting an entry would allow a subsequent lease acquisition to recreate it with a fresh allowance.

For example, a rule has exhausted its 100-request allowance for a five-minute window. Removing its map entry to make room for another entry must not allow a second batch of 100 requests before the existing reservations have left the window. A backup does not prevent a deliberate eviction of the entry.

Cleanup may remove an entry only after its reservations no longer count toward the limit. TTL and idle expiration must follow the retention requirements in section 15.8; they must not provide another way to discard active reservations prematurely.

With eviction disabled, a configured maxEntries value is not an eviction-based capacity limit. Map sizing, limits on retained state, and the response when capacity is exhausted remain to be decided. Any capacity policy must preserve active reservations.

#### 4.2.4 Configurable Storage Failure Behavior

For version 1, use the per-domain Domibus property domibus.rateLimiter.failOpen to control admission when rate limiter storage is unavailable and a request needs a new lease. The default is false, so the request is not admitted when its quota cannot be verified.

```properties
#Allow requests when rate limiter storage is unavailable and a needed lease cannot be obtained.
#false (default): do not admit the request. true: allow the request without successful quota verification.
domibus.rateLimiter.failOpen=false
```

For example, node A cannot contact Hazelcast and has no usable local tokens left. With failOpen=false, it must not process another matching request without obtaining a lease. With failOpen=true, it may allow that request despite the storage failure, accepting that the cluster-wide limit cannot be guaranteed for traffic admitted this way.

Requests that can be served from a valid local lease continue consuming already reserved tokens until the lease is exhausted or expires. The property does not extend a lease or create replacement local tokens. It also does not override an explicit rejection because a quota is exhausted; it controls behavior when storage fails.

The property already exists in domibus-default.properties with value false and is read per domain by DomainRateLimiterConfigurationProvider. Deployments may override it in domibus.properties or the domain configuration. The precise classification of storage failures and their mapping to submission, sending, and receiving responses remain implementation details to resolve.

### 4.3 Configuration Changes

#### 4.3.1 Preserve Reservations When the Numeric Limit Changes

For version 1, changing only a rule's numeric limit must preserve the reservations already recorded for that rule. The tenant, direction, rule identity, match conditions, window duration, bucket duration, and cost type remain unchanged. The new limit changes the permitted allowance; it must not create an empty usage history.

For example, a rule allows 100 requests per five minutes and 80 units are already reserved within the active window. If the administrator lowers the limit to 50, those 80 units still count. No new tokens may be granted under the new limit until enough reservations leave the window to make capacity available. The rule must not start from zero and grant another 50 tokens.

Increasing the limit also preserves history. If the administrator raises the limit from 100 to 150 while 80 units remain reserved, the available capacity becomes 70 units, not 150. The version 1 no-return policy continues to apply to unused leased tokens.

Implementation follow-up: RateLimitKey.toStorageKey(RateLimitConfiguration) currently includes the numeric limit, so changing it selects a different storage entry. That behavior must be adjusted when implementing this decision, for both local and Hazelcast storage. Any configuration-reset examples elsewhere in this document must not reset reservations for a limit-only change.

Handling already granted local leases is covered in section 4.3.2. Propagating the new limit across cluster members remains to be specified. Changes to window duration, bucket duration, cost type, or rule matching are separate decisions and are not covered by this limit-only policy.

#### 4.3.2 Honor Existing Leases After a Limit Reduction

For version 1, a node may continue consuming tokens granted before a numeric limit reduction until that lease is exhausted or reaches its original expiry. The reduction does not revoke those tokens, extend the lease, replenish it, or return unused tokens to shared storage. The previously granted units remain recorded in reservation history as required by section 4.3.1.

For example, node A holds five unused tokens in a lease that expires in three seconds. An administrator lowers the rule's limit, and the existing reservations exceed the new allowance. Node A may still use its five tokens during those remaining three seconds. It cannot obtain a new lease under the reduced limit until sufficient capacity becomes available in the sliding window.

This accepts a short transition during which requests can still be admitted using tokens granted under the old limit. The transition for each existing lease is bounded by its original expiry. The effective lease lifetime is min(bucketMillis, leaseTtlMillis), which is five seconds with the current defaults; rules with different settings can have different lifetimes. This bound concerns already granted leases, not the time needed to propagate the configuration change across the cluster.

New lease acquisitions must apply the updated limit to the preserved reservation history. How all cluster members agree on that updated limit remains a separate configuration-propagation decision. The same existing-lease policy applies when using local storage.

### 4.4 Local Lease Coordination

#### 4.4.1 Coordinate Concurrent Lease Acquisition per Node and Key

For version 1, allow at most one lease acquisition to be in progress for the same limiter key on a given Domibus node. When concurrent request threads cannot consume from a usable local lease, one thread obtains a new lease while the others wait for that acquisition to finish and then recheck the local lease. They must not each reserve a new batch merely because they observed the same exhausted or missing lease.

Coordination is local to the node and the complete limiter key, including its domain, direction, rule, and matched values. Different keys remain independent, and different Domibus nodes may acquire leases concurrently. Shared storage still performs its atomic reservation check for each acquisition; this decision does not introduce a cluster-wide lock around request processing. Apply the same local coordination when using the local storage strategy.

For example, ten threads on node A arrive for the same key with no usable local tokens. One thread obtains a lease for 20 tokens. Assuming a cost of one token per request, no expiry, and no other consumers, the ten threads consume ten tokens from that lease and leave ten available. This requires one storage acquisition rather than ten competing acquisitions whose returned leases could replace one another in the local cache.

Waiting does not itself grant admission. After waking, each thread must recheck the current lease's expiry and remaining units and consume its own request cost atomically. If a lease is too small to serve every waiting request, a subsequent acquisition may be needed, still with only one acquisition in progress for that key. Threads must not reuse a stale lease reference or assume that another thread's successful acquisition accepted their request too.

If acquisition is rejected or fails, the waiting threads must be released; quota rejection and the configured storage-failure policy still apply. This decision does not add waiting for future quota to replenish. Caching of quota rejections for one-token requests is covered in section 4.4.2. Wait bounds and retry/backoff behavior after storage failures remain separate decisions.

Implementation follow-up: coordinate acquisition and publication of local leases in DefaultRateLimiterService, with a second lease check after entering the per-key coordination mechanism. Ensure coordination state can be cleaned up without creating competing acquisitions for the same key. Add concurrent tests for a shared successful refill, insufficient grants, expiry while waiting, rejection, storage failure, and independence of different keys. No Java changes are made as part of this design decision.

#### 4.4.2 Cache Quota Rejections Locally for One-Token Requests

For version 1, when storage confirms that a lease cannot be granted for a one-token request because the quota is exhausted, remember the rejection locally until its original retry deadline. Subsequent one-token requests for the same limiter key may reuse that rejection without making another storage call. This initially covers request-count rules with a cost of one token; variable-cost payload requests require a separate policy.

Store one temporary retry-not-before deadline per complete limiter key on each Domibus node, not an individual request history. Check for usable local lease tokens before consulting this deadline. If no token can be consumed and the deadline is still in the future, reject locally and report the remaining delay. Do not extend the deadline when a request uses the cached rejection. Remove expired rejection entries, and invalidate a rule's cached rejections when its configuration changes. An in-flight acquisition under an older configuration must not republish a stale rejection after that invalidation.

For example, at 10:04:57 a node with no usable local tokens receives a quota denial with an earliest retry time of 10:05:00. Requests at 10:04:58 and 10:04:59 are rejected locally with approximately two seconds and one second remaining, respectively. At 10:05:00, the next request may attempt a new lease acquisition. The deadline is permission to check again, not a guarantee that capacity will be available: other nodes may have reserved it in the meantime.

Preserve the retry deadline associated with the original denial rather than restarting the original delay for every cache hit. If that deadline has already passed, do not reuse the rejection. Publication and expiry of cached rejections must work with the per-key acquisition coordination in section 4.4.1: waiting threads recheck the resulting lease or rejection, and only one thread per node and key attempts the next acquisition when eligible.

Consult each cached rejection only when its rule is reached in the normal evaluation order. A cached rejection from rule B must not skip rule A or restore tokens that A already consumed. Stop at the rejecting rule as required by section 4.1.3. Other keys and other nodes remain independent. The same behavior can avoid repeated storage operations when using the local strategy.

Cache only confirmed quota exhaustion, not storage exceptions, connection failures, or timeouts. Those failures continue to follow the domain's failOpen policy. Do not reuse a denial for a larger request cost to reject a smaller request: insufficient capacity for ten units does not establish insufficient capacity for one unit.

Implementation follow-up: add the local rejection deadline alongside per-key lease coordination in DefaultRateLimiterService. Test reuse before the deadline, a new acquisition after the deadline, no deadline extension on repeated hits, decreasing retry-after values, local-token precedence, configuration invalidation including in-flight results, key isolation, normal multi-rule ordering, and storage failures not being cached as quota exhaustion. No Java changes are made as part of this design decision.

### 4.5 Request Cost and Payload Size

#### 4.5.1 Calculate Request Cost per Matching Rule

For version 1, select the request cost separately for each matching rule using that rule's effective costType. A REQUEST_COUNT rule consumes one unit per message/request evaluated by that rule. A PAYLOAD_SIZE rule consumes the supplied payload size in bytes. When both types apply to the same message, do not pass one common numeric cost to all rules.

For example, a message with a 2,000-byte payload matches two rules:

| Rule cost type | Cost for this message | Meaning of one unit |
| --- | --- | --- |
| REQUEST_COUNT | 1 | One message/request. |
| PAYLOAD_SIZE | 2000 | One byte of payload. |

Both rules must pass for the message to be admitted. Their budgets are independent and must not be added together or treated as interchangeable units. Normal evaluation order and the no-rollback policy in section 4.1.3 still apply: a rule that passes consumes its own calculated cost even if a later rule rejects.

ConfiguredRateLimiterService should select the cost before invoking RateLimiterService for each ResolvedRateLimitRule. The core limiter and its local or Hazelcast storage continue to receive a numeric unit cost; they do not inspect message payloads or perform transport-specific size measurement. Submission, sending, and receiving integration points will supply the required size information when those integrations are implemented. The exact request-context API remains an implementation detail.

For PAYLOAD_SIZE rules, the configured limit, lease sizes in units, local remaining units, and shared reservations are all expressed in bytes. For REQUEST_COUNT rules, they are expressed in request counts. Byte-based rules therefore need suitable lease-size settings: a maxLeaseUnits value of 20 means 20 bytes, not 20 messages, for a PAYLOAD_SIZE rule. Per-rule lease sizing must be reviewed for the expected payload sizes so that leasing remains effective.

The one-token rejection cache in section 4.4.2 must not be applied indiscriminately to these variable byte costs. A denial for a large payload does not establish that a smaller payload cannot fit. The receiving metric for AS4 attachment payloads is defined in section 4.5.2. Measurement for other integration points, handling of missing or zero size, and handling of a message whose cost exceeds the entire rule allowance remain separate decisions.

Implementation follow-up: replace the single shared request-cost assumption in ConfiguredRateLimiterService with per-rule cost selection. Test a message matching both cost types, request-count rules always costing one, exact byte charging for payload-size rules, and consistent behavior with both storage strategies. No Java changes are made as part of this design decision.

#### 4.5.2 Count Received Attachment Bytes Before AS4 Decompression

For incoming AS4 UserMessages, calculate PAYLOAD_SIZE as the sum of the payload attachment content sizes after AS4 decryption and MIME transfer decoding, but before AS4 decompression. A compressed attachment is charged for its compressed byte count, including its gzip framing, rather than for the size of its expanded business content. An uncompressed attachment is charged for its uncompressed content byte count because that is how its payload content was received.

Exclude the SOAP envelope, MIME headers and boundaries, MIME transfer-encoding overhead, HTTP/transport framing, and encryption overhead. This metric is received payload content size, not the complete HTTP message size or literal encrypted wire size. HTTP Content-Length is therefore not an appropriate substitute.

For example, if a message contains one attachment compressed from 10 MB to 1 MB and another uncompressed attachment of 2 MB, its PAYLOAD_SIZE cost is 3 MB expressed in bytes, not 12 MB. Compression changes the charge under this policy. The byte quota does not independently cap the amount of data produced by decompression; that remains a separate resource-protection concern.

Static inspection of the current receive path found that UserMessagePayloadServiceImpl.findPayloadInAttachment assigns the received attachment DataHandler to PartInfo without calculating its size. The compressed content stream is available, but a ready-to-use received byte count is not exposed. PayloadPersistenceImpl.saveIncomingFile wraps compressed input in GZIPInputStream, and saveIncomingPayload stores the resulting uncompressed copy count in PartInfo.length. Do not reuse or change PartInfo.length for the new metric, and do not infer the received size from persisted file/BLOB sizes because recompression and storage encryption can change those sizes.

Capture the count as separate receiving metadata, for example receivedPayloadBytes, and supply it to the configured rate limiter as described in section 4.5.1. Prefer counting during an existing attachment receive/cache read at the correct post-decryption, pre-decompression stage, avoiding an additional full read solely to measure payload size. SOAPMessageBuilderInterceptor already caches AttachmentDataSource attachments, but the current Domibus code does not retain their lengths as application metadata. This requires a receive-path extension, including handling attachments already cached or replaced during security processing; it is not an existing size-getter integration.

The intended enforcement point is after the complete attachment counts are known but before AS4 decompression and persistence work. Measuring during persistence is possible but too late for that purpose. Exact totals require the attachment bytes to have been read, so this policy cannot prevent the network and any earlier security/cache processing costs already incurred for that message. Count each payload once, not every subsequent read of the same stream.

This decision covers receiving AS4 attachment payloads. Inline SOAP-body payloads, split-and-join accounting, submission and sending measurement, and unavailable or zero sizes need separate decisions. In particular, the existing SOAP-body handling reserializes a DOM node, so its DataHandler length is not automatically the original received byte count.

Implementation follow-up: retain the separate byte counts through the receiving pipeline and test compressed and uncompressed attachments, multiple payloads, encrypted messages, already-cached attachments, and repeated stream reads. Verify that the quota excludes packaging/encryption overhead, counts before AS4 decompression, and leaves PartInfo.length semantics unchanged. The feasibility findings are based on static code inspection; no runtime validation or Java changes were performed for this decision.

## 5. Hazelcast Storage Key

The Hazelcast map key must isolate tenant, direction, rule, and normalized key value.

```text
tenant:<tenant_id>:rateLimiter:<direction>:<rule_id>:<composite_key_hash>

Example:
tenant:default:rateLimiter:receiving:partyFrom_service_action:a93f02c1
```

## 6. Cluster State Value

```java
class RateLimiterClusterState implements Serializable {
    String configHash;
    long windowMillis;
    long bucketMillis;
    long[] bucketEpochs;
    long[] reservedUnits;
    long lastUpdatedMillis;
}
```

| Field | Meaning |
| --- | --- |
| configHash | Hash of the active limiter configuration. If it changes, reset the state instead of mixing old and new counters. |
| windowMillis | The configured rate-limit window, for example 300000 for 5 minutes. |
| bucketMillis | Aggregation granularity. Smaller buckets are more accurate; larger buckets are cheaper. |
| bucketEpochs | Time labels for reusable ring-buffer slots. |
| reservedUnits | Parallel array storing reserved request units or payload-size units per bucket. |
| lastUpdatedMillis | Diagnostics and cleanup metadata. |

## 7. Buckets, Epochs, and Ring Buffer

A bucket epoch is computed by dividing the current epoch timestamp by the bucket size. All timestamps inside the same bucket have the same bucket epoch.

```java
long bucketEpoch = nowMillis / bucketMillis;
int slot = (int) (bucketEpoch % bucketCount);
```

The modulo operation maps a continuously increasing epoch into a fixed-size array. The bucketEpochs array is required because the same slot is reused over time and may still contain stale data.

```java
if (state.bucketEpochs[slot] != currentEpoch) {
    state.bucketEpochs[slot] = currentEpoch;
    state.reservedUnits[slot] = 0;
}
```

The oldest bucket still included in the sliding window is computed from the start of the current window.

### 7.1 Why Bucket Count Uses Ceiling Division Plus One Extra Slot when we calculate the number of buckets we need in the RateLimiterClusterState

The bucket array must be large enough to represent the full sliding window, even when the configured window is not an exact multiple of the bucket size. For that reason the implementation uses ceiling division:

```text
bucketCount = ceil(windowMillis / bucketMillis) + 1
```

In integer arithmetic, the ceiling division is implemented as:

```text
(windowMillis + bucketMillis - 1) / bucketMillis
```

For example, a 5-minute window with 10-second buckets needs 30 buckets. If the window were 305 seconds and the bucket size were still 10 seconds, normal integer division would return 30, but 30 buckets cover only 300 seconds. Ceiling division correctly returns 31 buckets.

The additional +1 bucket is intentional because the bucket array is used as a ring buffer. Runtime mapping uses:

```text
slot = bucketEpoch % bucketCount
```

Without the extra slot, a newly created current bucket could overwrite an old bucket that is still relevant at the edge of the sliding window. With the extra slot, the ring buffer can hold the complete window plus the current boundary bucket without premature collision.

Example with a 60-second window and 10-second buckets:

```text
ceil(60 / 10) = 6 buckets
6 + 1 = 7 ring-buffer slots
With only 6 slots: epoch 0 and epoch 6 both map to slot 0
With 7 slots: epoch 0 maps to slot 0, epoch 6 maps to slot 6, and epoch 7 maps back to slot 0
```

The bucketEpochs array is what makes this safe over time. Before a slot is counted or reused, Domibus checks whether bucketEpochs\[slot\] still represents the expected epoch. If the slot contains an older epoch, the reservedUnits value is ignored or reset before writing the new reservation.

```java
long oldestAllowedEpoch = (nowMillis - config.windowMillis) / config.bucketMillis;

for (int i = 0; i < state.bucketEpochs.length; i++) {
    if (state.bucketEpochs[i] >= oldestAllowedEpoch) {
        reservedInWindow += state.reservedUnits[i];
    }
}
```

## 8. Token Leasing

A token lease reserves capacity in Hazelcast before requests are processed locally. Hazelcast counts leased tokens as reserved immediately. The node then consumes the local lease without additional Hazelcast writes.

- Leasing prevents per-request Hazelcast updates.

- Leased tokens are treated as already consumed from the cluster quota.

- Unused tokens are not returned in version 1.

- Unused reservations remain in Hazelcast until their bucket leaves the sliding window.

- This avoids overshoot and keeps the design idempotent and simple.

## 9. Pseudo-Code

### Request Hot Path

```java
RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfig config) {
    LocalLease lease = localLeases.get(key);

    if (lease != null && lease.remainingTokens > 0 && lease.expiresAtMillis > now()) {
        lease.remainingTokens--;
        return ACCEPTED;
    }

    LeaseResult result = acquireLeaseFromHazelcast(key, config);

    if (result.grantedTokens <= 0) {
        return REJECTED_WITH_RETRY_AFTER(result.retryAfterMillis);
    }

    localLeases.put(key, new LocalLease(
        remainingTokens = result.grantedTokens - 1,
        expiresAtMillis = result.expiresAtMillis
    ));

    return ACCEPTED;
}
```

### Acquire Lease

```java
LeaseResult acquireLeaseFromHazelcast(RateLimitKey key, RateLimitConfig config) {
    int requestedTokens = calculateRequestedLeaseSize(config);

    return hazelcastMap.executeOnKey(
        key.asStorageKey(),
        new AcquireLeaseEntryProcessor(config, requestedTokens, now())
    );
}
```

### EntryProcessor

```java
LeaseResult process(Map.Entry<String, RateLimiterClusterState> entry) {
    RateLimiterClusterState state = entry.getValue();

    if (state == null || !state.configHash.equals(config.configHash)) {
        state = createEmptyState(config);
    }

    long currentEpoch = nowMillis / config.bucketMillis;
    long oldestAllowedEpoch = (nowMillis - config.windowMillis) / config.bucketMillis;

    long reservedInWindow = 0;
    for (int i = 0; i < state.bucketEpochs.length; i++) {
        if (state.bucketEpochs[i] >= oldestAllowedEpoch) {
            reservedInWindow += state.reservedUnits[i];
        }
    }

    long available = config.limit - reservedInWindow;
    if (available <= 0) {
        entry.setValue(state);
        return rejectedLease(calculateRetryAfterMillis(state, oldestAllowedEpoch, config));
    }

    long granted = min(requestedTokens, available);
    int slot = (int) (currentEpoch % state.bucketEpochs.length);

    if (state.bucketEpochs[slot] != currentEpoch) {
        state.bucketEpochs[slot] = currentEpoch;
        state.reservedUnits[slot] = 0;
    }

    state.reservedUnits[slot] += granted;
    state.lastUpdatedMillis = nowMillis;

    entry.setValue(state);
    return grantedLease(granted, calculateLeaseExpiry(nowMillis, config));
}
```

## 10. Lease Expiry

```java
long calculateLeaseExpiry(long nowMillis, RateLimitConfig config) {
    return nowMillis + min(config.bucketMillis, 5_000);
}
```

This keeps local leases short. If a node leases five tokens and uses only two before expiry, the remaining three cannot be used locally. They remain reserved in Hazelcast until the bucket leaves the sliding window. This can temporarily under-utilise the quota, but it prevents cluster-wide overshoot.

## 11. Configuration Guidance

| Property | Purpose |
| --- | --- |
| domibus.rateLimiter.storage.spi=distributedCache | Enables cluster-aware Hazelcast storage. |
| domibus.rateLimiter.storage.distributed.lease.maxTokens | Caps the number of tokens leased at once. |
| domibus.rateLimiter.storage.distributed.lease.maxPercent | Caps lease size as a percentage of the configured quota. |
| domibus.rateLimiter.storage.distributed.lease.ttl | Optional explicit local lease TTL; otherwise use min(bucketMillis, 5s). |
| domibus.rateLimiter.failOpen | Per-domain storage-failure policy. false (default) prevents admission when a needed lease cannot be obtained; true allows admission without successful quota verification. See section 4.2.4. |
| domibus.rateLimiter.storage.distributed.backupCount | Controls whether ephemeral limiter state has Hazelcast backup replicas. |

## 12. Questions and Answers

| Question | Answer |
| --- | --- |
| Why not store individual timestamps? | It grows with request volume and causes high serialization/network cost. Bucket counters keep memory bounded. |
| Why multiple buckets? | A single counter gives a fixed window. Multiple buckets approximate a sliding window. |
| What is bucketEpoch? | A numeric label for the time slice: nowMillis / bucketMillis. |
| Why can a bucket contain stale data? | The array is a ring buffer. Slots are reused lazily, so old values remain until overwritten or ignored. |
| Why do we store bucketEpochs? | To know which time slice each reusable slot represents and whether it is still inside the window. |
| Who passes entry.getKey() and entry.getValue()? | Hazelcast passes the map entry into the EntryProcessor running on the key owner. |
| Why not return unused tokens? | Safe returns require lease IDs and idempotency. By not implementing them it avoids that complexity by using small leases and natural expiry. |

## 13. Open Implementation Decisions

- Default bucket size per configured window.

- Default lease size for low-volume and high-volume limits.

- Metric cardinality limits for dynamic composite keys.

Payload-size units are settled in section 4.5.1.

## 14. EntryProcessor Allocation and Serialization

Creating a new AcquireLeaseEntryProcessor object is expected and acceptable because it happens per lease acquisition, not per request. When a local lease still has tokens, Domibus consumes a local token and does not create an EntryProcessor or contact Hazelcast.

The processor should be a small serializable command object carrying only the immutable values required by Hazelcast, such as the rate-limit configuration snapshot, requested units, and current time. It must not carry Spring services, DomibusPropertyProvider, Clock beans, or other heavy/non-serializable collaborators.

The main performance gain comes from leasing: for a lease size of 5, 100 matching requests should trigger about 20 Hazelcast executions rather than 100. Object allocation is small compared with remote execution and state serialization.

```java
class AcquireLeaseEntryProcessor
        implements EntryProcessor<String, RateLimiterClusterState, LeaseResult>, Serializable {

    private final RateLimitConfigSnapshot config;
    private final long requestedUnits;
    private final long nowMillis;
}

class RateLimitConfigSnapshot implements Serializable {
    String configHash;
    long limit;
    long windowMillis;
    long bucketMillis;
    long leaseTtlMillis;
}
```

## 15. Configuration Examples and Hazelcast Map Creation

### 15.1 Configuration Layers

Configuration should be split into rate limiter rules and Hazelcast storage settings. Rate limiter rules define what is limited. Hazelcast storage settings define how cluster-wide token reservations are stored.

- Rate limiter rules: direction, global quota, composite overrides, payload-size rules.

- Hazelcast storage: map name, TTL, eviction, backup count, lease size, lease TTL, and fail-open/fail-closed behaviour.

### 15.2 Simple Global Limits

```properties
domibus.rateLimiter.storage.spi=distributedCache

domibus.sending.rateLimiter=100req/1min
domibus.dispatcher.rateLimiter=20req/1min
domibus.receiving.rateLimiter=200req/1min
```

These rules define broad defaults for backend submissions, outgoing dispatcher attempts, and incoming AS4 reception.

### 15.3 Composite Overrides

```properties
domibus.sending.rateLimiter=100req/1min
domibus.sending.rateLimiter.composite=[
  authenticatedUser:sti-user-1=30req/1min;
  partyTo:EO1|service:SubmitInvoice|action:Create=20req/5min;
  finalRecipient:urn:eu:taxud:tapas:eo1=10req/1min
]

domibus.receiving.rateLimiter=200req/1min
domibus.receiving.rateLimiter.composite=[
  senderIP:10.10.20.5=50req/1min;
  partyFrom:EO1|service:SubmitInvoice|action:Create=25req/5min;
  x509Certificate:thumbprint:ABCD1234=40req/1min
]

domibus.dispatcher.rateLimiter=20req/1min
domibus.dispatcher.rateLimiter.composite=[
  partyTo:EO1=5req/1min;
  partyTo:EO2|service:SubmitInvoice=10req/1min
]
```

For each request, Domibus can evaluate the global rule and all matching composite rules. If any rule rejects, the request should be rejected and the response/log should identify the limiting rule.

### 15.4 Payload-Size Limits

```properties
domibus.sending.rateLimiter.payloadSize=500MB/5min
domibus.receiving.rateLimiter.payloadSize=1GB/10min

domibus.receiving.rateLimiter.composite=[
  partyFrom:EO1|payloadSize=250MB/5min
]
```

For request-count limits, one request consumes one unit. For payload-size limits, the request cost should be derived from payload size, for example bytes or kilobytes.

### 15.5 Token Leasing Properties

```properties
domibus.rateLimiter.storage.distributed.mapName=domibus.rateLimiter.state
domibus.rateLimiter.storage.distributed.lease.maxTokens=5
domibus.rateLimiter.storage.distributed.lease.maxPercent=10
domibus.rateLimiter.storage.distributed.lease.ttl=5s
domibus.rateLimiter.failOpen=false
```

| Example Rule | Lease Settings | Computed Lease Size |
| --- | --- | --- |
| 50req/5min | maxTokens=5, maxPercent=10 | min(5, 10% of 50) = 5 |
| 1000req/1min | maxTokens=5, maxPercent=10 | min(5, 10% of 1000) = 5 |
| 1000req/1min | maxTokens=50, maxPercent=5 | min(50, 5% of 1000) = 50 |

### 15.6 Hazelcast Map Strategy

Use one dedicated Hazelcast map for all rate limiter state, for example domibus.rateLimiter.state. Do not create one Hazelcast map per rate limiter rule. The rule identity should be part of the map key.

```text
tenant:default:rateLimiter:receiving:partyFrom_service_action:a93f02c1
tenant:default:rateLimiter:sending:authenticatedUser:bb7120a9
tenant:default:rateLimiter:dispatcher:partyTo:ff9012aa
```

- One map is easier to configure, monitor, clean up, and secure.

- The map key isolates tenant, direction, rule identity, and normalized composite key.

- Near cache should be disabled because rate limiter state is write-heavy and decisions need authoritative state.

- Hazelcast expiration is cleanup only and must not remove entries whose reservations still count toward a quota. Bucket epochs exclude old reservations from accounting, but cannot recover reservations from an entry that was removed too early.

### 15.7 Example Hazelcast Map Creation

```java
@Configuration
@Conditional(ClusterDeploymentCondition.class)
public class RateLimiterHazelcastConfiguration {

    public static final String RATE_LIMITER_MAP = "domibus.rateLimiter.state";

    @Bean
    public IMap<String, RateLimiterClusterState> rateLimiterStateMap(
            HazelcastInstance hazelcastInstance) {

        Config config = hazelcastInstance.getConfig();

        if (config.getMapConfigOrNull(RATE_LIMITER_MAP) == null) {
            MapConfig mapConfig = new MapConfig(RATE_LIMITER_MAP);

            mapConfig.setBackupCount(1);
            mapConfig.setTimeToLiveSeconds(3600);
            mapConfig.setMaxIdleSeconds(3600);
            mapConfig.setNearCacheConfig(null);

            EvictionConfig evictionConfig = new EvictionConfig()
                    .setEvictionPolicy(EvictionPolicy.NONE);

            mapConfig.setEvictionConfig(evictionConfig);
            config.addMapConfig(mapConfig);
        }

        return hazelcastInstance.getMap(RATE_LIMITER_MAP);
    }
}
```

Use backupCount=1 for version 1 so limiter reservations have one synchronous backup on another Hazelcast member. This supports preserving the quota when one Domibus node crashes while the remaining nodes continue running. Replication occurs when shared reservation state is updated during lease acquisition; consuming an existing local lease does not require replication. See section 4.2.2.

### 15.8 TTL Guidance

Set the Hazelcast map TTL to at least the largest configured rate limiter window plus a grace period. For example, if the largest configured limit is 200req/10min, use a map TTL of at least 10 minutes plus grace, such as 15 minutes.

Apply the same retention requirement to any enabled max-idle timeout. Validate expiration settings against all rules and domains sharing the map, including bucket-boundary retention and local lease lifetime. The 3600-second values in the example are illustrative and must not be used for rules whose reservations need to be retained longer. An entry may be removed only when none of its reservations still counts toward a quota.

## 16. Readable Composite Keys in Hazelcast

For configured composite rate-limiter rules, Domibus should use readable Hazelcast keys by default. This improves operational debugging because administrators can inspect Hazelcast entries and immediately identify the matching rule and values. Hashing should be reserved for values that are long, sensitive, unsafe for key syntax, or explicitly configured to be hidden.

### 16.1 Composite Rule in domibus.properties

```properties
domibus.receiving.rateLimiter=200req/1min
domibus.receiving.rateLimiter.composite=[
  partyFrom:EO1|service:SubmitInvoice|action:Create=25req/5min
]
```

This rule applies to incoming AS4 messages where partyFrom, service, and action match the configured values. It allows 25 matching received messages in a 5-minute sliding window.

### 16.2 Parsed Rule

```text
RateLimitRule {
    direction = "receiving";
    ruleId = "partyFrom_service_action";
    matchers = {
        partyFrom = "EO1";
        service = "SubmitInvoice";
        action = "Create";
    };
    limit = 25;
    windowMillis = 300_000;
}
```

### 16.3 Hazelcast Map Configuration

Domibus should use one shared Hazelcast map for all rate limiter state.

```text
Map name:
domibus.rateLimiter.state
```

The configured composite rule is represented as an entry inside that map, not as a separate Hazelcast map.

### 16.4 Readable Hazelcast Key

For a matching message, Domibus builds a canonical readable key from tenant, rate-limiter namespace, direction, and normalized composite values.

```text
tenant=default;type=rateLimiter;direction=receiving;partyFrom=EO1;service=SubmitInvoice;action=Create
```

The semicolon-separated key format is easier to read and avoids ambiguity between the key components. Values should still be normalized, for example by trimming whitespace, using a configured UNKNOWN value for nulls, and escaping or encoding separators if a value can contain semicolon, equals, or pipe characters.

### 16.5 Hazelcast Entry

```text
domibus.rateLimiter.state[
  "tenant=default;type=rateLimiter;direction=receiving;partyFrom=EO1;service=SubmitInvoice;action=Create"
] = RateLimiterClusterState {
    configHash = "receiving|partyFrom_service_action|25|300000|5000|REQUEST_COUNT";
    windowMillis = 300000;
    bucketMillis = 5000;
    bucketEpochs = [...];
    reservedUnits = [...];
    lastUpdatedMillis = ...;
}
```

When a node needs a new local lease for this rule, it calls executeOnKey with the readable key above. Hazelcast runs the EntryProcessor atomically on that single map entry and updates the RateLimiterClusterState.

### 16.6 Multiple Runtime Entries

```text
domibus.rateLimiter.state[
  "tenant=default;type=rateLimiter;direction=receiving;global=true"
] = RateLimiterClusterState(... 200req/1min ...)

domibus.rateLimiter.state[
  "tenant=default;type=rateLimiter;direction=receiving;partyFrom=EO1;service=SubmitInvoice;action=Create"
] = RateLimiterClusterState(... 25req/5min ...)
```

A single incoming request can update both entries if both the global receiving rule and the composite receiving rule apply. If either rule rejects the lease request, the AS4 message should be rejected or handled according to the configured rate-limiter behavior.
