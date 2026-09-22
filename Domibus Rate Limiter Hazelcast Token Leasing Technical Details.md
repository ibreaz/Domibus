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

- Version 1 does not return unused tokens; reservations expire only after the lease-aware retention period in section 4.6.1.

## 3. Main Runtime Objects

| Object | Where It Lives | Purpose |
| --- | --- | --- |
| RateLimitKey | Domibus node | Identifies tenant, direction, rule, and normalized composite key. |
| RateLimitConfig | Domibus node and EntryProcessor payload | Defines limit, window, bucket size, lease size, and config hash. |
| RateLimiterClusterState | Hazelcast IMap value | Stores aggregate reservations per time bucket for one limiter key. |
| LocalLease | Domibus node memory | Stores remaining locally consumable tokens for one limiter key. |
| LeaseResult | Returned from Hazelcast | Reports granted tokens, retry-after, and lease expiry. |

## 4. Design Decisions

Agreed design decisions are grouped here by topic, with their implementation follow-ups. Open implementation questions are listed in chapter 13 and in the relevant decision sections. This chapter takes precedence over earlier illustrative examples elsewhere in the document; those examples are not a complete implementation of the accumulated decisions.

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

This policy does not require a Hazelcast update per request. Requests consume valid local lease tokens as before; shared state is updated only when acquiring a lease. Existing reservations, including unused units in a newly acquired batch, remain for the lease-aware retention period in section 4.6.1. The same no-rollback behavior applies with local storage.

Implementation follow-up: retain the existing behavior, add a regression test proving that earlier consumption remains after a later rejection, and align the evaluation-order JavaDoc with section 4.1.2. No local refund API or shared lease-return mechanism is required for this decision.

### 4.2 Cluster State and Failures

#### 4.2.1 Fresh Quota After a Complete Cluster Restart

For version 1, a fresh quota is acceptable after the entire Hazelcast cluster stops and restarts. In the current Domibus deployment, Hazelcast runs embedded inside each Domibus JVM. Stopping all Domibus nodes therefore also stops all Hazelcast members.

Rate limiter reservations and local token leases are held in memory. After this complete shutdown, the restarted cluster can create empty reservation state and grant leases from each rule's full configured allowance. It does not need to recover previous reservations or wait for the previous sliding window to expire. Durable persistence of rate limiter state is not required for version 1.

For example, a rule allows 100 requests per five minutes and all 100 have been consumed. If every Domibus node stops and the cluster restarts one minute later, the rule may grant another 100 requests. Exceeding 100 requests across a five-minute period that spans this restart is an accepted consequence of this decision.

The configured rules and limits still apply after restart; only the usage history starts fresh. Consequently, the configured limit is not guaranteed across a complete cluster restart. The decision covers a complete cluster shutdown and restart. Quota preservation during an individual member failure is covered in section 4.2.2, and protection from eviction is covered in section 4.2.3. Rolling restart procedures remain a separate design decision.

#### 4.2.2 Preserve Reservations After a Single Node Crash

For version 1, existing reservations should survive a single Domibus node crash while the other cluster nodes continue running. Configure the rate limiter Hazelcast map with one synchronous backup (backupCount=1), so another member holds a copy of the reservation state. This protection assumes that the backup has been established on a member that survives the failure.

For example, nodes A, B, and C share a limit of 100 requests per five minutes. All 100 tokens have been reserved, and node A owns the corresponding map entry. If A crashes, the surviving backup must retain those reservations. Nodes B and C must not receive a fresh allowance simply because the owner of the entry failed; capacity becomes available as the existing reservations complete their lease-aware retention period in section 4.6.1.

Local leases on the crashed node are lost, but their unused tokens remain reserved in the shared state for that same retention period, as required by the version 1 no-return policy. The backup protects shared reservation state; it does not restore the crashed node's local leases.

The additional cost is storing one in-memory replica and synchronously replicating shared state updates during lease acquisition. Requests served from an existing local lease continue to consume tokens locally. These in-memory backups do not provide persistence across a complete cluster shutdown; the fresh-quota decision in section 4.2.1 still applies.

#### 4.2.3 Never Evict Active Reservations to Free Space

For version 1, Hazelcast must not delete reservations that still count toward a quota in order to free cache space. Configure the rate limiter map with EvictionPolicy.NONE. Size-based LRU or LFU eviction is unsuitable for this reservation store because deleting an entry would allow a subsequent lease acquisition to recreate it with a fresh allowance.

For example, a rule has exhausted its 100-request allowance for a five-minute window. Removing its map entry to make room for another entry must not allow a second batch of 100 requests before the existing reservations have left the window. A backup does not prevent a deliberate eviction of the entry.

Cleanup may remove an entry only after its reservations no longer count toward the limit, including the lease-aware retention in section 4.6.1. TTL and idle expiration must follow the retention requirements in section 15.8; they must not provide another way to discard active reservations prematurely.

With eviction disabled, a configured maxEntries value is not an eviction-based capacity limit. Map sizing, limits on retained state, and the response when capacity is exhausted remain to be decided. Any capacity policy must preserve active reservations.

#### 4.2.4 Configurable Storage Failure Behavior

For version 1, use the per-domain Domibus property domibus.rateLimiter.storage.failure.action to control admission when rate limiter storage is unavailable and a request needs a new lease. Supported values are REJECT and ALLOW. The default is REJECT, so the request is not admitted when its quota cannot be verified. Explicit action names replace the previous boolean setting to make the behavior easier to understand.

```properties
#Action when rate limiter storage is unavailable or lease acquisition times out.
#REJECT (default): reject the request when the required quota cannot be verified.
#ALLOW: allow the request without verified quota; the configured limit may be exceeded.
domibus.rateLimiter.storage.failure.action=REJECT
```

For example, node A cannot contact Hazelcast and has no usable local tokens left. With storage.failure.action=REJECT, it must not process another matching request without obtaining a lease. With storage.failure.action=ALLOW, it may allow that request despite the storage failure, accepting that the cluster-wide limit cannot be guaranteed for traffic admitted this way.

Requests that can be served from a valid local lease continue consuming already reserved tokens until the lease is exhausted or expires. The property does not extend a lease or create replacement local tokens. It also does not override an explicit rejection because a quota is exhausted; it controls behavior when storage fails.

The property is declared in domibus-default.properties with value REJECT and is read per domain by DomainRateLimiterConfigurationProvider into RateLimiterStorageFailureAction. Deployments may override it in domibus.properties or the domain configuration. Missing or unsupported action values are configuration errors reported using DomibusRateLimitException, not a reason to assume ALLOW or supply a Java default. Update existing configuration to the new property name and action values; the old boolean property is not retained as an alias.

Implementation status: the property, metadata, typed domain configuration, service checks, deployment examples, logs, and focused tests use the new action names. This naming change preserves the existing exception-handling behavior; narrowing the broad RuntimeException catches to classified availability failures remains the separate Q27 proposal, not an implemented change. The explicit acquisition timeout remains an implementation follow-up under section 4.4.7. Transport-specific error mapping also remains to be resolved.

### 4.3 Configuration Changes

#### 4.3.1 Preserve Reservations When the Numeric Limit Changes

For version 1, changing only a rule's numeric limit must preserve the reservations already recorded for that rule. The tenant, direction, rule identity, match conditions, window duration, bucket duration, and cost type remain unchanged. The new limit changes the permitted allowance; it must not create an empty usage history.

For example, a rule allows 100 requests per five minutes and 80 units are already reserved within the active window. If the administrator lowers the limit to 50, those 80 units still count. No new tokens may be granted under the new limit until enough reservations leave the window to make capacity available. The rule must not start from zero and grant another 50 tokens.

Increasing the limit also preserves history. If the administrator raises the limit from 100 to 150 while 80 units remain reserved, the available capacity becomes 70 units, not 150. The version 1 no-return policy continues to apply to unused leased tokens.

Implementation follow-up: RateLimitKey.toStorageKey(RateLimitConfiguration) currently includes the numeric limit, so changing it selects a different storage entry. That behavior must be adjusted when implementing this decision, for both local and Hazelcast storage. Any configuration-reset examples elsewhere in this document must not reset reservations for a limit-only change.

Handling already granted local leases is covered in section 4.3.2. The accepted mixed-configuration behavior during propagation is described in section 4.3.4. Changes to window duration, bucket duration, cost type, or rule matching follow section 4.3.3 rather than this limit-only policy.

#### 4.3.2 Honor Existing Leases After a Limit Reduction

For version 1, a node may continue consuming tokens granted before a numeric limit reduction until that lease is exhausted or reaches its original expiry. The reduction does not revoke those tokens, extend the lease, replenish it, or return unused tokens to shared storage. The previously granted units remain recorded in reservation history as required by section 4.3.1.

For example, node A holds five unused tokens in a lease that expires in three seconds. An administrator lowers the rule's limit, and the existing reservations exceed the new allowance. Node A may still use its five tokens during those remaining three seconds. It cannot obtain a new lease under the reduced limit until sufficient capacity becomes available in the sliding window.

This accepts a short transition during which requests can still be admitted using tokens granted under the old limit. The transition for each existing lease is bounded by its original expiry. The effective lease lifetime is min(bucketMillis, leaseTtlMillis), which is five seconds with the current defaults; rules with different settings can have different lifetimes. This bound concerns already granted leases, not the time needed to propagate the configuration change across the cluster.

After a node refreshes its configuration, its new lease acquisitions must apply the updated limit to the preserved reservation history. Nodes that have not refreshed may continue using the old limit as described in section 4.3.4. The same existing-lease policy applies when using local storage.

#### 4.3.3 Start Fresh Quota After Structural Rule Changes

For version 1, a change to a rule's window duration, bucket duration, cost type, or matching conditions starts a new accounting configuration with fresh quota. Invalidate that rule's old local leases, temporary holds, and cached rejections when the new configuration becomes active. Do not mix old and new reservation units or bucket layouts. This differs from changing only the numeric limit, for which sections 4.3.1 and 4.3.2 preserve reservation history and honor existing leases.

For example, changing a rule from 100 requests per five minutes to 100 requests per minute gives the new configuration a fresh 100-request allowance. Usage under the previous window does not reduce that new allowance. Additional admissions across a structural change are an accepted consequence; administrators should not interpret the new setting as preserving the previous window's usage history.

Apply this reset only to the affected rule, domain, and accounting keys. A change from REQUEST_COUNT to PAYLOAD_SIZE must not reinterpret request tokens as bytes. A semantic change to the match conditions defines a different set of traffic. Cosmetic property formatting, description changes, or reordering equivalent match conditions do not by themselves constitute a structural change.

Keep old and new accounting configurations logically separate so an in-flight operation from the old configuration cannot update the new reservation state or republish an old lease or cached rejection. Invalidating old local units is not a refund to Hazelcast. Old reservation entries can remain until their safe cleanup time; they are not carried into the new quota. Returning later to previously used settings is another structural change, not permission to revive stale local state.

This decision defines behavior once the new configuration is active on a node. Section 4.3.4 accepts mixed configurations during propagation without a shared revision check. The same fresh-quota and local-invalidation policy applies with local storage.

Current implementation finding: property-change listeners run on the initiating node before any cluster broadcast, and RateLimiterConfigurationChangeListener performs a local per-domain reset with lazy reconstruction on subsequent access. The composite domibus.rateLimiter.rule metadata currently declares clusterAware=false, so ordinary changes to individual rule properties are not broadcast through the cluster-aware property-change path. Defaults use cluster-aware metadata. These inspected paths provide no shared activation revision or all-node application barrier. Section 4.3.5 requires correcting broadcast coverage, while section 4.3.4 retains the accepted mixed-configuration limitation.

Implementation follow-up: distinguish structural changes from numeric-limit-only changes, identify the active accounting configuration, and invalidate old per-rule local state without resetting unrelated rules. Test each structural field, numeric-only changes retaining history, equivalent match formatting not causing resets, late results from an older configuration, and switching back to previously used settings. No Java changes are made as part of this design decision.

#### 4.3.4 No Shared Configuration-Revision Check for Lease Acquisition

For version 1, do not add a shared active-configuration revision that every lease acquisition must validate. Do not require an outdated node to refresh its configuration before storage can grant its next lease. This deliberately favors a simpler design over coordinated cluster-wide activation. Consuming existing local units still requires no Hazelcast call.

Each node acquires leases using the effective configuration it currently knows. A node that has not received or applied a change can therefore acquire additional leases under its old settings. For example, after a reduction from 100 to 50 requests per five minutes with 40 units already reserved, a refreshed node sees 10 available units. An outdated node still calculates availability against 100 and can reserve more than the reduced limit permits. Both use the preserved reservation history for a numeric-only change; the history must not be reset merely because their numeric limits differ.

This is distinct from honoring already granted leases in section 4.3.2. Configuration propagation delay can allow new grants under the old limit, and that transition is not bounded by the lifetime of one existing lease. If a configuration notification is missed or never broadcast, divergence can last until the node is refreshed or reconfigured. During a structural change, nodes may temporarily use separate old and new accounting configurations; version 1 does not promise simultaneous activation or one common quota across that transition.

Normal configuration reloads must still invalidate incompatible local leases, holds, and cached rejections, and stale callbacks must not reinstall state that their own node has already invalidated. These local checks and the separation of structural accounting state remain required; rejecting a shared revision guard does not remove them. Numeric-only changes continue to preserve history and honor valid existing grants.

Use Domibus's existing property-change broadcast mechanism as agreed in section 4.3.5, correcting the clusterAware=false finding in section 4.3.3. No new shared revision authority, all-node activation barrier, or revision-check Hazelcast call is required by this decision. Apply normal per-node refresh behavior with local storage too, where quotas are already independent per node.

Implementation follow-up: document the propagation limitation, test lease acquisitions from nodes using different numeric limits without resetting history, and retain local invalidation and late-result compatibility checks. Do not implement the previously proposed shared revision validation. No Java or property-file changes are made as part of this design decision.

#### 4.3.5 Broadcast Rule Changes Through the Existing Domibus Mechanism

For version 1, make rate limiter rule properties cluster-aware and use the existing Domibus property-change broadcast mechanism to notify other nodes when their effective domain configuration changes. Include the named composite rule properties and their supported child properties, not only the shared defaults. Correct the current clusterAware=false metadata identified in section 4.3.3.

On a receiving node, use the normal property-change handling and domain-scoped configuration refresh. Apply the numeric-only and structural-change policies in sections 4.3.1 through 4.3.3, including local lease, hold, and rejection-cache handling. Do not reset quota history merely because a notification is received, and do not invalidate unrelated domains.

For example, reducing a receiving rule from 100 to 50 on node A should notify node B through the established cluster mechanism. Once B refreshes, its new lease acquisitions use 50 against the preserved history. B may continue using 100 before that refresh, as accepted in section 4.3.4. Broadcasting does not introduce simultaneous activation, acknowledgements from every node, or a shared revision check on lease acquisition.

Use the same configuration propagation with the local storage strategy in a cluster; refreshing the rules does not turn independent per-node quotas into a shared quota. This decision concerns supported Domibus property updates. It does not imply that editing a node's properties file directly automatically distributes that file to other nodes.

Implementation follow-up: enable the appropriate cluster-aware metadata, verify that supported composite child updates trigger the existing broadcast path, and test domain scoping, numeric and structural changes, and delayed delivery. Preserve the no-shared-revision decision. No Java or property-file changes are made as part of this design decision.

### 4.4 Local Lease Coordination

#### 4.4.1 Coordinate Concurrent Lease Acquisition per Node and Key

For version 1, allow at most one lease acquisition to be in progress for the same limiter key on a given Domibus node. When concurrent request threads cannot consume from a usable local lease, one thread obtains a new lease while the others wait for that acquisition to finish and then recheck the local lease. They must not each reserve a new batch merely because they observed the same exhausted or missing lease.

Coordination is local to the node and the complete limiter key, including its domain, direction, rule, and matched values. Different keys remain independent, and different Domibus nodes may acquire leases concurrently. Shared storage still performs its atomic reservation check for each acquisition; this decision does not introduce a cluster-wide lock around request processing. Apply the same local coordination when using the local storage strategy.

For example, ten threads on node A arrive for the same key with no usable local tokens. One thread obtains a lease for 20 tokens. Assuming a cost of one token per request, no expiry, and no other consumers, the ten threads consume ten tokens from that lease and leave ten available. This requires one storage acquisition rather than ten competing acquisitions whose returned leases could replace one another in the local cache.

Waiting does not itself grant admission. After waking, each thread must recheck the current lease's expiry and remaining units and consume its own request cost atomically. If a lease is too small to serve every waiting request, a subsequent acquisition may be needed, still with only one acquisition in progress for that key. Threads must not reuse a stale lease reference or assume that another thread's successful acquisition accepted their request too.

If acquisition is rejected or fails, the waiting threads must be released; quota rejection and the configured storage-failure policy still apply. This decision does not add waiting for future quota to replenish. Caching of quota rejections for one-token requests is covered in section 4.4.2, and cost-aware caching for payload-size requests is covered in section 4.4.3. The configurable total-wait bound is defined in section 4.4.7; retry/backoff behavior after storage failures remains a separate decision.

Implementation follow-up: coordinate acquisition and publication of local leases in DefaultRateLimiterService, with a second lease check after entering the per-key coordination mechanism. Ensure coordination state can be cleaned up without creating competing acquisitions for the same key. Add concurrent tests for a shared successful refill, insufficient grants, expiry while waiting, rejection, storage failure, and independence of different keys. No Java changes are made as part of this design decision.

#### 4.4.2 Cache Quota Rejections Locally for One-Token Requests

For version 1, when storage confirms that a lease cannot be granted for a one-token request because the quota is exhausted, remember the rejection locally until its original retry deadline. Subsequent one-token requests for the same limiter key may reuse that rejection without making another storage call. This section covers request-count rules with a cost of one token; the cost-aware policy for variable-cost payload requests is defined in section 4.4.3.

Store one temporary retry-not-before deadline per complete limiter key on each Domibus node, not an individual request history. Check for usable local lease tokens before consulting this deadline. If no token can be consumed and the deadline is still in the future, reject locally and report the remaining delay. Do not extend the deadline when a request uses the cached rejection. Remove expired rejection entries, and invalidate a rule's cached rejections when its configuration changes. An in-flight acquisition under an older configuration must not republish a stale rejection after that invalidation.

For example, at 10:04:57 a node with no usable local tokens receives a quota denial with an earliest retry time of 10:05:00. Requests at 10:04:58 and 10:04:59 are rejected locally with approximately two seconds and one second remaining, respectively. At 10:05:00, the next request may attempt a new lease acquisition. The deadline is permission to check again, not a guarantee that capacity will be available: other nodes may have reserved it in the meantime.

Preserve the retry deadline associated with the original denial rather than restarting the original delay for every cache hit. If that deadline has already passed, do not reuse the rejection. Publication and expiry of cached rejections must work with the per-key acquisition coordination in section 4.4.1: waiting threads recheck the resulting lease or rejection, and only one thread per node and key attempts the next acquisition when eligible.

Consult each cached rejection only when its rule is reached in the normal evaluation order. A cached rejection from rule B must not skip rule A or restore tokens that A already consumed. Stop at the rejecting rule as required by section 4.1.3. Other keys and other nodes remain independent. The same behavior can avoid repeated storage operations when using the local strategy.

Cache only confirmed quota exhaustion, not storage exceptions, connection failures, or timeouts. Those failures continue to follow the domain's storage.failure.action policy. Do not reuse a denial for a larger request cost to reject a smaller request: insufficient capacity for ten units does not establish insufficient capacity for one unit.

Implementation follow-up: add the local rejection deadline alongside per-key lease coordination in DefaultRateLimiterService. Test reuse before the deadline, a new acquisition after the deadline, no deadline extension on repeated hits, decreasing retry-after values, local-token precedence, configuration invalidation including in-flight results, key isolation, normal multi-rule ordering, and storage failures not being cached as quota exhaustion. No Java changes are made as part of this design decision.

#### 4.4.3 Cache Payload Quota Rejections by Cost and Retry Deadline

For version 1, extend local rejection caching to PAYLOAD_SIZE rules by retaining the cost of a temporarily rejected request together with its original retry deadline. A cached denial may reject another request for the same complete limiter key only when its byte cost is at least the rejected cost and the deadline has not passed. A smaller request must still be evaluated because it may fit the available allowance. When combining leases under section 4.4.5, also compare the additional units currently needed from storage with the minimum additional units that storage denied; the full request cost alone is not sufficient evidence for reusing a rejection.

For example, under a rule allowing 100 MB per five minutes, storage temporarily denies an 8 MB request with no usable local units and supplies a retry deadline three seconds away. During those three seconds, requests costing 8 MB or 12 MB may reuse that rejection locally while their additional storage requirement remains at least 8 MB. A 2 MB request cannot be rejected using that cached result; evaluate it normally, without assuming that it will succeed. If an 8 MB request can now reuse 4 MB locally, its 4 MB shortfall must not be rejected solely because an earlier 8 MB acquisition was denied.

Keep one rejection record per limiter key on each node, not a record for every rejected request or every payload size. The entry can contain minimumRejectedCostBytes, minimumRejectedAdditionalUnits, and retryNotBeforeMillis. All values describe the same confirmed denial; minimumRejectedAdditionalUnits is the minimum grant that storage actually refused, not the desired prefetch batch size. A later confirmed denial may replace the record, but do not independently combine the smallest costs from one denial with the latest deadline from another: that would claim a rejection interval that storage has not established.

Check usable local tokens first. If a new lease is needed and the cost exceeds the full configured allowance, return the distinct no-retry-after rejection from section 4.5.4 before considering a cached temporary denial. Otherwise, reuse the cache only when requestCost >= minimumRejectedCostBytes, the current additional units needed >= minimumRejectedAdditionalUnits, and the original retry deadline is still in the future. Report the remaining delay without extending the deadline on cache hits.

Use the same configuration invalidation, normal rule ordering, per-key acquisition coordination, and storage-failure exclusions as section 4.4.2. Invalidate the cached record after a successful refill for that key, and prevent an in-flight result from an older configuration from republishing a stale rejection. Expired entries can be removed; the next eligible request may acquire a lease, but the deadline does not guarantee that quota will be available. The policy applies to both local and Hazelcast storage.

Cache only confirmed temporary capacity shortages. Do not cache missing payload-size errors, storage failures, or the full-allowance rejection as a temporary rejection record. Known zero-cost requests remain governed by section 4.5.3. The rejecting rule consumes no units, while consumption from earlier rules remains unchanged under section 4.1.3.

Implementation follow-up: make the local rejection entry cost-aware and keep publication and invalidation consistent with local lease coordination. Test equal and larger costs reusing a denial, smaller costs and smaller storage shortfalls proceeding to normal evaluation, deadline expiry and non-extension, replacement of complete rejection records, configuration and successful-refill invalidation, valid local-token precedence, and full-allowance rejection taking precedence over a temporary cached result. No Java changes are made as part of this design decision.

#### 4.4.4 Allow a Single Request to Exceed the Normal Lease Batch Size

For version 1, maxLeaseUnits and maxLeasePercentage control normal lease batching, not an additional maximum request or payload size. When one eligible request needs more units than the normal batch, request enough units to cover that request. This exception must not increase the rule's total allowance or bypass the atomic available-quota check in storage.

For example, a PAYLOAD_SIZE rule allows 100 MB per five minutes, and the configured normal lease batch is 10 MB. With no usable local units, a message costing 15 MB may obtain a 15 MB lease if sufficient unreserved quota remains. It must not be rejected solely because it exceeds the 10 MB batch size. If only 12 MB is currently available in storage, the 15 MB acquisition is temporarily rejected because it cannot cover the request. If the request exceeds the entire 100 MB allowance, the distinct rejection in section 4.5.4 applies when a new lease is needed.

The normal batch is bounded by both maxLeaseUnits and the configured percentage of the rule limit, with a minimum of one unit. Account for usable local balances under section 4.4.5 before calculating the additional storage requirement. Only acquire a lease when additionalNeeded is positive:

```text
normalBatch = min(maxLeaseUnits, max(1, floor(limit * maxLeasePercentage / 100)))
additionalNeeded = max(0, requestCost - usableLocalUnits)
requestedUnits = max(additionalNeeded, normalBatch)  // only when additionalNeeded > 0
minimumUnits = additionalNeeded
```

Storage may grant less than the requested batch when available quota is lower, but it must still meet the minimum additional units needed for the request. When that shortfall exceeds the normal batch, do not add another batch on top merely for prefetching: request the shortfall. Existing local units and any new grant must still be valid and available when consumed. The normal lease expiry and no-return policy remain unchanged.

This interpretation applies to both local and Hazelcast storage. Units retain the meaning defined by the rule: request counts for REQUEST_COUNT and bytes for PAYLOAD_SIZE. Administrators should size byte-based batches for their expected traffic; a normal batch smaller than most payloads remains functionally valid but provides little opportunity to serve later messages from leftover local tokens.

Implementation follow-up: retain the single-request exception already present in RateLimitConfiguration.calculateRequestedUnits, adapting its input to the additional units needed when combining leases. Document the semantics in property comments and JavaDoc, and add focused tests for both lease-size caps, requests below and above the normal batch, sufficient and insufficient available quota, partial local balances, and the full-allowance boundary. No Java or property-file changes are made as part of this design decision.

#### 4.4.5 Combine Remaining Valid Units Across Local Leases

For version 1, retain and reuse remaining valid units when a request does not fit a single local lease. A request may consume units from multiple local leases for the same limiter key and compatible configuration. Consume units in earliest-expiry order. Do not discard a valid balance merely because it cannot cover the next request on its own.

For example, a node holds 4 MB of valid local units and the next request costs 6 MB. It needs at least 2 MB from a new lease, not another 6 MB. With a normal batch of 10 MB, it may request 10 MB but specify a minimum grant of 2 MB. If storage can grant only 2 MB, the request can still proceed using the existing 4 MB plus the new 2 MB, provided all units remain valid at consumption time.

Keep each contributing lease's original expiry. If the old 4 MB expires at 10:00:02 and a new lease expires at 10:00:05, combining their balances must not make the old units usable beyond 10:00:02. Retain per-lease remaining-unit and expiry metadata locally, removing exhausted or expired balances. This tracks leases, not individual request timestamps, and does not require shared lease IDs or returning reservations to Hazelcast.

Atomically check and consume the complete request cost across the eligible local balances. Never admit a request using expired units or permanently debit only part of its cost when the rule rejects it. A storage grant does not by itself guarantee admission: recheck the relevant balances and expiry after the acquisition returns. If older units expired during the call, the original shortfall calculation may no longer cover the request. Any newly granted units retain their own original expiry, and their shared reservations are not refunded.

Use the shortfall for both the minimum grant and the batch-size calculation in section 4.4.4. Keep the rejection cache aware of the denied additional-storage requirement as described in section 4.4.3. Normal rule ordering, no rollback of earlier rules, numeric-limit-change handling, and the distinct full-allowance rejection remain unchanged. Apply the same local pooling behavior with both storage strategies.

Implementation follow-up: replace the one-local-lease assumption with per-key handling of multiple valid lease balances and atomic earliest-expiry consumption. Coordinate refills under section 4.4.1. Test partial balances, grants smaller than the normal batch but sufficient for the shortfall, expiry during acquisition, separate lease expiries, failed refills without partial consumption, concurrent consumers, and cache reuse after the local shortfall changes. Protect units during refill as defined in section 4.4.6 and apply the wait bound in section 4.4.7. No Java changes are made as part of this design decision.

#### 4.4.6 Hold Local Units for a Request Awaiting Refill

For version 1, temporarily reserve a request's contributing local units while it acquires the additional units needed from storage. Other threads must not consume those held units. This prevents a request's calculated shortfall from becoming insufficient merely because another thread spent the local contribution while the storage call was in progress.

For example, a 6 MB request holds 4 MB from existing local leases and acquires at least another 2 MB. During the acquisition, a different request for the same key cannot spend the held 4 MB. Any other unheld valid units remain available for normal local consumption, and different limiter keys remain independent.

A local hold is not consumption and does not create another reservation in Hazelcast: those units were already reserved when their leases were granted. Preserve the contributing leases and their original expiries. A hold does not extend validity; if its units expire during the call, they cannot contribute to admission. Exclude units held by other requests when calculating usable local balances, while accounting for the current request's own still-valid holds.

After a successful refill, atomically validate and consume the full cost from the held contribution and the new grant in earliest-expiry order. If the request finishes without that successful full-cost consumption, including rejection, failure, timeout, or cancellation, release only its still-valid, configuration-compatible held units back to the local pool. Expired units remain unusable, and units from an invalidated structural configuration must not reappear in the new pool. No units are returned to shared storage, and tokens already consumed from earlier matching rules are not restored.

Associate each local hold with its waiting attempt so completion and release happen at most once. A delayed callback must not consume or release that hold again after the request has finished. Keep coordination local and scoped to the key; this does not introduce a distributed lock or shared lease-return protocol. Apply the total-wait bound from section 4.4.7 so a request cannot hold units indefinitely while waiting.

Implementation follow-up: add locally owned hold state and atomic hold/commit/release operations to lease pooling. Test competing consumers, unavailable held units, failed-refill release, expiry during refill, timeout and cancellation, structural invalidation, and callbacks racing with completion. Handling the newly granted lease itself when its result arrives after a timeout follows section 4.4.8. No Java changes are made as part of this design decision.

#### 4.4.7 Bound the Total Wait for Lease Acquisition

For version 1, use a configurable, finite timeout for waiting to acquire the units needed for admission. The default total acquisition-wait budget is 1,000 milliseconds, configurable per Domibus domain. Include time waiting behind another thread's acquisition for the same key and time waiting for the request's own storage acquisition. Do not restart the budget when moving from coordination to storage or when rechecking a result. For example, after 700 milliseconds of coordination waiting, only 300 milliseconds remain for storage waiting under the default, not another full second. This bounds acquisition waiting, not the full duration of AS4 reception or message processing, and does not add waiting for future quota to replenish.

When the wait budget expires without a completed successful acquisition, apply the domain's storage.failure.action policy: with REJECT, the default, do not admit the request; with ALLOW, admission without successful quota verification is permitted. Report a timeout distinctly from confirmed quota exhaustion. Do not store the timeout in the quota-rejection cache, invent a quota retry-after value, or let ALLOW override a definitive limit rejection that has already been obtained.

Release the request's temporary local holds as specified in section 4.4.6. The timeout does not extend lease expiries or undo reservations that storage may already have made. A timed-out caller does not prove that the storage operation was cancelled or that no lease was granted. Preserve per-key acquisition coordination while an operation is still outstanding; do not start overlapping acquisitions merely because a caller stopped waiting. Retain usable late grants as described in section 4.4.8.

The timeout must be configured through the normal Domibus property mechanism, with the 1,000-millisecond default declared in domibus-default.properties rather than a Java fallback. The exact property name remains to be chosen. Track elapsed waiting against a monotonic deadline so wall-clock adjustments do not restart or extend the budget.

Implementation follow-up: propagate one acquisition-wait budget through local coordination and storage waiting, use a Domibus-specific timeout outcome, and apply the existing failure policy. Test queueing plus storage time sharing the budget, no budget reset on wakeups, release of holds, both storage-failure actions, expiry during waiting, and an outstanding operation completing after its caller timed out. No Java or property-file changes are made as part of this design decision.

#### 4.4.8 Retain Valid Grants That Arrive After a Caller Times Out

For version 1, a successful lease result arriving after the waiting caller has timed out may still be added to the local pool for subsequent requests. Publish the grant only if it has not expired and remains compatible with the node's active accounting configuration. Preserve its original expiry; receiving a late result does not start a new lease lifetime.

For example, an acquisition returns 20 units with an expiry of 10:00:05. The original caller times out at 10:00:01, but the result arrives at 10:00:02. If still configuration-compatible, the 20 units can serve later requests during their remaining three seconds of validity. If the result arrives at or after 10:00:05, discard it locally. A structural configuration change that invalidated the grant also prevents publication, even if its expiry is still in the future. A numeric-only limit reduction follows the existing-grant policy in section 4.3.2 rather than automatically discarding the grant.

The original caller's outcome remains final. Do not turn its rejection into acceptance, retrospectively debit a request admitted under storage.failure.action=ALLOW, or consume units on its behalf after timeout. Its temporary holds have already been released as required by section 4.4.6. Publishing the new grant must not resurrect or release those holds again.

Keep the acquisition tracked until it actually completes, publish its grant at most once, and coordinate publication with timeout handling, local consumers, and configuration invalidation. This requires local completion ownership, not a shared lease-return protocol. Discarding an expired or incompatible result does not refund Hazelcast: its reservations remain until they age out under the normal accounting policy. The same late-result policy applies to the local storage strategy if completion is delayed.

Implementation follow-up: separate caller completion from acquisition completion and add once-only, expiry-aware, configuration-compatible publication of late grants. Test results before and after expiry, structural invalidation, numeric limit reductions, both storage-failure actions, timeout/completion races, and no duplicate publication or hold release. No Java changes are made as part of this design decision.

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

For PAYLOAD_SIZE rules, the configured limit, lease sizes in units, local remaining units, and shared reservations are all expressed in bytes. For REQUEST_COUNT rules, they are expressed in request counts. Byte-based rules therefore need suitable lease-size settings: a maxLeaseUnits value of 20 means 20 bytes, not 20 messages, for a PAYLOAD_SIZE rule. Per-rule lease sizing must be reviewed for the expected payload sizes so that leasing remains effective. The single-request exception to normal batch limits is defined in section 4.4.4.

Variable byte costs use the cost-aware rejection cache in section 4.4.3 rather than an unconditional per-key denial: a rejection for a large payload does not establish that a smaller payload cannot fit. The receiving metric for AS4 attachment payloads is defined in section 4.5.2, absence of attachments versus unavailable size is covered in section 4.5.3, and requests exceeding the entire allowance are covered in section 4.5.4. Measurement for other integration points remains a separate decision.

Implementation follow-up: replace the single shared request-cost assumption in ConfiguredRateLimiterService with per-rule cost selection. Test a message matching both cost types, request-count rules always costing one, exact byte charging for payload-size rules, and consistent behavior with both storage strategies. No Java changes are made as part of this design decision.

#### 4.5.2 Count Received Attachment Bytes Before AS4 Decompression

For incoming AS4 UserMessages, calculate PAYLOAD_SIZE as the sum of the payload attachment content sizes after AS4 decryption and MIME transfer decoding, but before AS4 decompression. A compressed attachment is charged for its compressed byte count, including its gzip framing, rather than for the size of its expanded business content. An uncompressed attachment is charged for its uncompressed content byte count because that is how its payload content was received.

Exclude the SOAP envelope, MIME headers and boundaries, MIME transfer-encoding overhead, HTTP/transport framing, and encryption overhead. This metric is received payload content size, not the complete HTTP message size or literal encrypted wire size. HTTP Content-Length is therefore not an appropriate substitute.

For example, if a message contains one attachment compressed from 10 MB to 1 MB and another uncompressed attachment of 2 MB, its PAYLOAD_SIZE cost is 3 MB expressed in bytes, not 12 MB. Compression changes the charge under this policy. The byte quota does not independently cap the amount of data produced by decompression; that remains a separate resource-protection concern.

Static inspection of the current receive path found that UserMessagePayloadServiceImpl.findPayloadInAttachment assigns the received attachment DataHandler to PartInfo without calculating its size. The compressed content stream is available, but a ready-to-use received byte count is not exposed. PayloadPersistenceImpl.saveIncomingFile wraps compressed input in GZIPInputStream, and saveIncomingPayload stores the resulting uncompressed copy count in PartInfo.length. Do not reuse or change PartInfo.length for the new metric, and do not infer the received size from persisted file/BLOB sizes because recompression and storage encryption can change those sizes.

Capture the count as separate receiving metadata, for example receivedPayloadBytes, and supply it to the configured rate limiter as described in section 4.5.1. Prefer counting during an existing attachment receive/cache read at the correct post-decryption, pre-decompression stage, avoiding an additional full read solely to measure payload size. SOAPMessageBuilderInterceptor already caches AttachmentDataSource attachments, but the current Domibus code does not retain their lengths as application metadata. This requires a receive-path extension, including handling attachments already cached or replaced during security processing; it is not an existing size-getter integration.

The intended enforcement point is after the complete attachment counts are known but before AS4 decompression and persistence work. Measuring during persistence is possible but too late for that purpose. Exact totals require the attachment bytes to have been read, so this policy cannot prevent the network and any earlier security/cache processing costs already incurred for that message. Count each payload once, not every subsequent read of the same stream.

This decision covers receiving AS4 attachment payloads. Absence of attachments versus unavailable size is covered in section 4.5.3. Inline SOAP-body payloads, split-and-join accounting, and submission and sending measurement need separate decisions. In particular, the existing SOAP-body handling reserializes a DOM node, so its DataHandler length is not automatically the original received byte count.

Implementation follow-up: retain the separate byte counts through the receiving pipeline and test compressed and uncompressed attachments, multiple payloads, encrypted messages, already-cached attachments, and repeated stream reads. Verify that the quota excludes packaging/encryption overhead, counts before AS4 decompression, and leaves PartInfo.length semantics unchanged. The feasibility findings are based on static code inspection; no runtime validation or Java changes were performed for this decision.

#### 4.5.3 Distinguish Absent Attachments from Unavailable Payload Size

For version 1, a PAYLOAD_SIZE rule must not reject an AS4 message solely because the message has no payload attachments. Confirmed absence of attachments means a known byte cost of zero for the attachment-based metric in section 4.5.2. If payload attachments are present but their complete size is unavailable at the rate-limit check, reject with a clear Domibus-specific error instead of silently skipping the rule or inventing a byte count.

| Payload attachment state | PAYLOAD_SIZE behavior |
| --- | --- |
| Confirmed no payload attachments | Zero cost; consume no byte quota and do not reject on this rule. |
| Attachments present and every size is known | Use the sum of their measured byte counts. A known zero total is distinct from an unknown total. |
| Attachments present but at least one size is unknown | Reject with a Domibus-specific error identifying the unavailable payload size. |

Receiving metadata must explicitly distinguish confirmed absence, known sizes, and unavailable sizes. Missing metadata or a failed measurement must not be interpreted as an empty attachment list or a zero-byte message. Do not charge only the known subset of attachments when another attachment's size is unavailable. Normal AS4 validation still applies; this policy does not make a malformed message or a missing required attachment valid.

Treat a known zero-byte cost as a no-consumption outcome for the PAYLOAD_SIZE rule, without acquiring a lease or consulting storage for that rule. Exhausted byte quota or unavailable rate-limiter storage must not turn this zero-cost evaluation into a rejection. Other applicable rules still run in their normal order: in particular, REQUEST_COUNT still charges one unit and may reject the same message. This is not unconditional admission of payload-free messages.

Unavailable size for an attached payload is missing required input, not temporary quota exhaustion or a storage failure. Report it distinctly and do not cache it as a quota rejection. The storage-failure action in section 4.2.4 must not bypass this error.

Implementation follow-up: represent attachment presence and size availability separately in the receiving request context, and handle zero-cost payload-rule evaluations before the positive-cost leasing path. DefaultRateLimiterService currently rejects requestCost <= 0, so do not pass zero to that existing path or substitute one token. Test absent attachments, known sizes, a known zero total, a mix of known and unknown attachment sizes, missing metadata, concurrent request-count rules, exhausted byte quota, and unavailable storage. No Java changes are made as part of this design decision.

#### 4.5.4 Reject Requests Exceeding the Full Allowance When a New Lease Is Needed

For version 1, if a request needs a new lease and its cost exceeds the rule's entire configured allowance, return a distinct rejection indicating that the payload exceeds the configured allowance. This is not temporary quota exhaustion: even an empty reservation window cannot provide enough units. Do not call local or Hazelcast storage to acquire a lease that cannot fit under the active configuration.

For example, a PAYLOAD_SIZE rule allows 10 MB per five minutes, but the message costs 12 MB according to section 4.5.2. Without enough usable existing local units to cover that cost, reject the message without a retry-after value. Waiting for current reservations to expire cannot make a 12 MB request fit a 10 MB allowance. The request can become eligible only if its cost or the applicable configuration changes.

Preserve the existing-lease policy in section 4.3.2: check whether valid local leases can together cover the full cost before applying this new-lease rejection. Tokens granted under an earlier, higher limit remain usable until their original expiry. This decision must not introduce an unconditional maximum-message-size check that revokes those leases after a limit reduction.

Distinguish a cost greater than the full limit from a cost that fits the limit but exceeds the currently available capacity. The latter continues to use normal temporary quota rejection and retry-after handling. A cost exactly equal to the limit is eligible when sufficient capacity is available; do not reject it solely on its size.

Return the rule identity, request cost, and configured allowance so the caller can explain the rejection. Represent the absence of a retry-after explicitly; do not present it as zero seconds until an immediate retry or invent a wait duration. The condition is non-retryable under unchanged cost and configuration, not a permanently invalid AS4 message. Transport-specific error mapping remains part of the later integrations.

Do not use this result to block smaller requests for the same key through a key-wide temporary rejection cache. It is a confirmed limit decision, not a storage failure, so storage.failure.action=ALLOW must not override it. Normal rule order and earlier token consumption remain unchanged under section 4.1.3.

Implementation follow-up: add the pre-acquisition full-allowance check after the local-lease attempt, and extend the decision contract with a distinguishable rejection reason and no-retry-after semantics. RateLimitDecision currently exposes only a rejection flag and a numeric retryAfterMillis, so that distinction is not yet implemented. Test costs above and equal to the limit, absence of storage calls for impossible acquisitions, smaller subsequent requests, temporary capacity shortages, and valid leases granted before a limit reduction. No Java changes are made as part of this design decision.

### 4.6 Reservation Timing and Retention

#### 4.6.1 Retain Reservations Through Lease Expiry Plus the Window

For version 1, count every granted unit as reserved immediately and keep it counted until at least its original lease expiry plus the configured window duration. Bucket aggregation may conservatively keep units longer, but never release them earlier. This covers requests that consume tokens near the end of their lease rather than at the time the lease was granted. Apply the same retention with local and Hazelcast storage.

Reservation-time buckets alone do not provide this protection. For example, take a limit of 100 requests per 60 seconds, five-second buckets, and a five-second lease:

| Time in seconds | Event under the earlier reservation-time accounting |
| --- | --- |
| 4 | A node reserves 20 units in the bucket covering seconds 0 through 5, consumes one, and keeps 19 until the lease expires at second 9. |
| 8 | The node consumes the remaining 19 units locally. |
| 65 | The original bucket no longer counts under the earlier algorithm, allowing another 100 units to be reserved and consumed. |

The requests at seconds 8 and 65 total 119 within a 60-second interval. The original immediate consumption at second 4 is not needed for that counterexample. The issue is delayed local consumption, not a ring-buffer collision or a Hazelcast write race.

Under the agreed policy, the original 20 units must count until at least second 69, calculated as lease expiry 9 plus window 60. At second 65, at most 80 new units are available if there is no other usage. Releasing the original reservation at second 69, or at a later conservative bucket boundary, cannot expose quota while a permitted consumption from that lease remains in the preceding 60-second window.

This deliberately retains some quota longer than necessary when tokens were consumed early or not consumed at all. That utilization cost is accepted in exchange for avoiding this timing overshoot without storing per-request timestamps, updating Hazelcast per request, or returning unused leases. Preserve aggregate bucket accounting; the exact representation of expiry obligations or a sufficient fixed retention allowance remains an implementation choice to settle.

Apply the longer horizon consistently to counting active reservations, ring-buffer sizing and slot reuse, retry-after calculations, rejection-cache deadlines, and entry cleanup. Merely keeping the map entry alive longer is insufficient if its bucket counters stop contributing too soon. Every counted bucket must remain representable until its obligations expire. Lowering the configured lease TTL must not shorten the retention owed to leases already granted with a longer original lifetime.

The protection assumes valid leases are checked at actual local consumption, compatible accounting, and the clock conditions in section 4.6.2. It does not remove the accepted exceptions for complete cluster restarts, structural configuration changes, mixed configurations, numeric limit reductions, or admission under storage.failure.action=ALLOW. Earlier rule consumption retained after a later rejection remains charged as already agreed.

Implementation follow-up: extend the current reservation-time algorithm and retry calculations together, validate storage expiration against the longer horizon, and test late consumption, boundary buckets, ring wraparound, partial leases, unused grants, and TTL reductions. The older bucket formulas and pseudocode in chapters 7 and 9 require adaptation before implementation of this decision. No Java changes are made as part of this design decision.

#### 4.6.2 Timestamp Reservations on the Storage Owner and Account for Call Latency

For Hazelcast storage, obtain the reservation timestamp on the member executing the atomic lease-acquisition operation for that key. Use that storage-side time consistently for the reservation bucket, lease expiry, and retention obligation. Do not use a timestamp captured on the requesting Domibus node before it waits for network delivery or operation execution. For local storage, obtain the equivalent timestamp when performing the local atomic reservation.

Distinguish storage accounting time from elapsed local waiting. Continue to use a monotonic clock for acquisition-wait budgets, and account conservatively for elapsed time when establishing local lease validity. Receiving a result must not grant a fresh full lifetime, and comparing a remote expiry with an unadjusted caller wall clock must not silently extend the lease. Validate remaining validity before consuming even the first unit from a new grant, as well as before publishing a late result under section 4.4.8.

For example, a five-second lease response delayed for two seconds must not become a new five-second lease starting at receipt. Only a conservatively determined remaining lifetime is usable. Local holds, pooled balances, and late results retain their existing validity boundaries; none gains extra time from queueing, network latency, or retries. The exact result fields and conversion to a local monotonic deadline remain implementation details.

Keep cluster member clocks synchronized because ownership may move to another member and shared reservation history outlives individual operations. Owner-side timestamping reduces dependence on requesters' clocks and stale request timestamps; it does not solve arbitrary clock skew, jumps, or ownership changes to a differently timed member. Operational skew tolerance and failure handling remain to be specified rather than claiming an unconditional real-time guarantee.

Implementation follow-up: move authoritative time sampling into storage execution, make time injectable for tests, derive a conservative local validity deadline that accounts for elapsed acquisition time, and use the longer retention from section 4.6.1. Test delayed execution and replies, already-expired results, first consumption after acquisition, local clock adjustments, and owner changes. No Java changes are made as part of this design decision.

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

The examples in this chapter explain the earlier reservation-time ring buffer. Section 4.6.1 now requires retention through lease expiry plus the window. The window-only bucket count and oldestAllowedEpoch formulas below are not sufficient for the final lease-aware algorithm; the counting horizon, ring capacity, and retry calculations must be adapted together.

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

- Used and unused reservations remain counted for the lease-aware retention period in section 4.6.1.

- This avoids per-request shared writes and a lease-return protocol. It does not by itself make repeated lease-acquisition commands idempotent.

## 9. Pseudo-Code

Historical illustration, not the final algorithm: the code below predates the decisions in chapter 4. In particular, reservation-time expiration must be replaced with the lease-aware retention in section 4.6.1, and reservation time must be sampled inside storage execution as required by section 4.6.2. Local pooling, coordination, timeout, and late-result decisions also require implementation.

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

This illustrates a short local lease lifetime; the effective configurable lifetime is min(bucketMillis, leaseTtlMillis). Under section 4.6.2, the reservation and expiry times are determined inside storage execution, and call latency must reduce usable local validity. If a node leases five tokens and uses only two before expiry, the remaining three cannot be used locally. All five remain counted until at least their original lease expiry plus the window, with conservative bucket rounding permitted, as required by section 4.6.1. This can temporarily under-utilise quota but prevents the delayed-consumption timing overshoot described there.

## 11. Configuration Guidance

| Property | Purpose |
| --- | --- |
| domibus.rateLimiter.storage.spi=distributedCache | Enables cluster-aware Hazelcast storage. |
| domibus.rateLimiter.storage.distributed.lease.maxTokens | Caps the number of tokens leased at once. |
| domibus.rateLimiter.storage.distributed.lease.maxPercent | Caps lease size as a percentage of the configured quota. |
| domibus.rateLimiter.storage.distributed.lease.ttl | Optional explicit local lease TTL; otherwise use min(bucketMillis, 5s). |
| domibus.rateLimiter.storage.failure.action | Per-domain storage-failure action. REJECT (default) prevents admission when a needed lease cannot be obtained; ALLOW permits admission without successful quota verification. See section 4.2.4. |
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

- Hazelcast storage: map name, TTL, eviction, backup count, lease size, lease TTL, and storage-failure action (REJECT or ALLOW).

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
domibus.rateLimiter.storage.failure.action=REJECT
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

Set the Hazelcast map TTL to cover the longest lease-aware reservation retention among all rules using the map, including the window, the maximum applicable lease lifetime, and any conservative bucket rounding. A window-only TTL is insufficient under section 4.6.1. For example, with a 10-minute window, five-second maximum lease lifetime, and five-second bucket rounding, a 15-minute map TTL provides sufficient retention for those settings; it is not a universal default for every rule.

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
