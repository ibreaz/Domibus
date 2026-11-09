# Domibus Rate Limiter: Hazelcast Token Leasing Technical Design

The authoritative design and specification for the Domibus rate limiter: public API, domain configuration, local and Hazelcast storage, token leasing, accounting, and verification.

## 1. Purpose

High-volume traffic can consume a disproportionate share of Domibus CPU, memory, network bandwidth, and processing capacity. Domain-scoped request-count and payload-byte limits provide controls based on message metadata that coarse infrastructure limits cannot always express.

The goal is to enforce those limits without writing to shared storage on every request. With `hazelcast` storage, nodes reserve small batches of units from shared cluster quota and consume them locally. With `local` storage, each node maintains independent in-memory quota, including when Domibus is deployed in a cluster. Rate limiting complements reverse-proxy/WAF protection; it does not directly bound concurrent connections, worker threads, total memory, or decompressed payload expansion.

This document specifies required behavior, not a claim of complete implementation. Native asynchronous acquisition, one pending acquisition per local key, bounded waiting, cancellation, and expiry-aware late-grant publication are implemented. Lease pooling and holds, rejection caching, availability cooldown, idle-state cleanup, and the full configuration activation/invalidation lifecycle remain pending. Examples involving those capabilities describe target behavior.

Reading guide: [public API](#31-public-api-and-responsibilities), [design decisions](#4-design-decisions), [configuration](#11-configuration-guidance), and [future integrations](#16-future-transport-integrations).

### 1.1 Scope

The core covers reusable admission logic, domain property resolution, both storage strategies, local lease coordination, result/error contracts, in-memory metrics and threshold alerts (section 4.7), and verification through the public service. These are delivery requirements, not a claim of complete implementation.

Outside the core scope:

- Inserting checks into submission, sending, or receiving pipelines; extracting transport metadata; measuring payload streams; choosing plugin/HTTP/AS4 responses; and scheduling retries. Chapter 16 retains the essential integration considerations, while section 4.5 defines the future receiving-byte input contract.
- Inline SOAP payload measurement, split-and-join accounting, and submission/sending payload-size measurement contracts.
- Configuring proxies/WAFs, concurrency limits, or payload-expansion safeguards; building new dashboards or monitoring endpoints, deploying external monitoring platforms, or storing metrics history in the Domibus database.
- Shared unused-token returns, cross-rule rollback, individual request timestamp histories, durable reservation recovery, shared lease IDs or an acquisition deduplication ledger, guaranteed node shares, and a shared active-configuration revision authority.
- Live quota-history migration between storage strategies, an aggregate cache-capacity coordinator, and unrelated refactoring.

## 2. High-Level Flow

- Domibus supplies the domain and submission, sending, or receiving context. Outgoing dispatcher attempts belong to SENDING, not a separate direction; transport integration is outside the core scope.

- Domibus resolves all matching RateLimiterRule objects from the domain's effective properties, including global rules, in ascending priority order, then specific before global for equal priorities, then alphabetically by ruleName. Each ResolvedRateLimitRule pairs a RateLimitKey with its RateLimitConfiguration.

- For each rule, the node consumes the full cost from valid local units when possible: one unit for REQUEST_COUNT or the measured byte count for PAYLOAD_SIZE. Known zero-byte payload evaluations consume nothing. No shared call is needed on this path.

- If additional units are needed, the request waits for any acquisition already in progress for this key on the same node. If none exists, the node starts an asynchronous Hazelcast acquisition. Concurrent requests for that key do not each send a separate acquisition. Hazelcast atomically checks and reserves a batch of units.

- RateLimiterService remains synchronous for Domibus callers: the request thread waits for acquisition completion within the configured total waiting budget, then returns a decision or a Domibus-specific error. A timeout follows the affected rule's REJECT or ALLOW policy; ALLOW does not bypass the remaining matching rules.

- Hazelcast stores aggregate reservations in compact time buckets and completes the acquisition with a lease result. A local completion handler publishes a valid grant once, including when it arrives after a caller has stopped waiting. Section 4.4.13 defines the acquisition model.

- Unused tokens are not returned; reservations expire only after the lease-aware retention period in section 4.6.1.

## 3. Main Runtime Objects

| Object | Where It Lives | Purpose |
| --- | --- | --- |
| RateLimitKey | Domibus node | Contains the tenant/domain, direction, and normalized dimensions. `toStorageKey(configuration)` adds readable rule and accounting fields; it does not hash the key. |
| RateLimiterRule | Domain configuration | Describes whether, where, and under which match conditions a rule applies, and its evaluation priority. |
| ResolvedRateLimitRule | Rule-evaluation boundary | Pairs a matched RateLimitKey with its RateLimitConfiguration. |
| RateLimitConfiguration | Domibus node and EntryProcessor payload | Defines the rule ID, numeric limit, cost type, window, buckets, bucket ceiling, and lease controls. It has no configHash. |
| RateLimiterClusterState | Hazelcast IMap value, or an entry in local storage | Stores aggregate reservations per time bucket for one complete storage key. Despite its name, both storage strategies use it. |
| LocalRateLimitLease | Domibus node memory | Holds granted units and their local expiry. Pooling several grants requires the coordination described in section 4.4. |
| RateLimitLeaseResult | Storage acquisition result | Reports a confirmed grant with its expiry and remaining unreserved capacity, or a quota rejection with a retry delay. |
| RateLimitAcquisitionBudget | One caller's evaluation | Carries one monotonic deadline shared across coordination, storage waiting, and matching rules. It does not own or cancel an acquisition. |

### 3.1 Public API and Responsibilities

`RateLimiterService` is the primary public core contract. It evaluates one resolved key and configuration, with either a one-unit cost or an explicit positive cost:

```java
RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration);

RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration,
                             long requestCost);

RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration,
                             long requestCost, RateLimitAcquisitionBudget budget);
```

The call remains synchronous for Domibus callers, with asynchronous Hazelcast acquisition behind it. ConfiguredRateLimiterService passes the same budget to every matching rule. Direct calls without a supplied budget use the timeout explicitly provided to DefaultRateLimiterService's constructor; there is no Java fallback. The core accepts units; it does not parse AS4 messages, read streams, resolve properties inside storage, or choose transport responses. The tenant component of a key identifies the Domibus domain, not a separate tenancy model.

| Component | Responsibility |
| --- | --- |
| RateLimiterService | Public admission contract for one resolved rule; primary interface for core behavior tests. |
| ConfiguredRateLimiterService | Separate orchestration class that resolves domain rules and delegates to RateLimiterService. It shares one acquisition budget, applies ordering and classified per-rule failure policy, and retains ordered outcomes plus the overall admission decision. Per-rule cost selection remains pending. It is not an implementation of RateLimiterService. |
| DefaultRateLimiterService | Implements the core contract, local lease consumption, one pending acquisition per complete key, bounded waiting, and once-only grant publication. Lease pooling and holds remain pending. |
| RateLimiterStorage | Returns CompletionStage<RateLimitLeaseResult> from acquireLeaseAsync after submitting an atomic reservation for one complete storage key. Local storage completes its mutation directly; Hazelcast uses submitToKey. It does not interpret property syntax or message metadata. |

Selecting RateLimiterService as the main interface does not add message-context matching or multi-rule aggregation to its existing methods. Configuration orchestration has its own supporting tests. Known zero-byte checks must be handled before the positive-cost leasing path; do not pass zero to that path or substitute one unit. Section 4.1.5 defines required outcomes and retry semantics, and section 4.5 defines cost selection.

Use Domibus-specific validation and operational errors, preserve their underlying causes, and reuse common validation helpers. Do not turn arbitrary runtime errors into storage-availability failures. Callers and core contract tests should depend on the interface rather than implementation internals.

## 4. Design Decisions

Design requirements are grouped here by topic, with component responsibilities and verification criteria. Requirements do not imply that every capability is implemented. This chapter takes precedence over illustrative examples elsewhere in the document; those examples are not a complete implementation of these requirements.

### 4.1 Rule Model and Evaluation

#### 4.1.1 Keep RateLimiterRule and RateLimitConfiguration Separate

Domibus should keep both RateLimiterRule and RateLimitConfiguration. They describe different layers of the rate-limiter design and should meet only after a request has been matched to a configured rule.

| **Object** | **Responsibility** | **Used By** |
| --- | --- | --- |
| RateLimiterRule | Property-level, domain-scoped rule. It contains the rule name, description, enabled flag, direction, match expression, priority, and the limiter configuration. It answers whether a configured rule applies to the current request and controls evaluation order. | Configuration provider and rule resolution before rate limiting is executed. |
| RateLimitConfiguration | Algorithm-level configuration. It contains ruleId, limit, windowMillis, bucketMillis, maxBuckets, maxLeaseUnits, maxLeasePercentage, leaseTtlMillis, and costType, plus the derived accounting horizon and bucket count. It answers how token-leasing accounting behaves once a rule applies. | DefaultRateLimiterService, Hazelcast EntryProcessor, and storage implementations. |
| ResolvedRateLimitRule | Runtime boundary object created only after matching. It pairs the generated RateLimitKey with the RateLimitConfiguration that must be enforced. | ConfiguredRateLimiterService when evaluating all matching rules for a request. |

This split keeps the core limiter generic. The token-leasing service and Hazelcast storage do not need to know about Domibus property syntax, enabled flags, descriptions, directions, match expressions, or priority. They receive only RateLimitKey, RateLimitConfiguration, and the request cost. Priority belongs only to RateLimiterRule: do not add it to RateLimitConfiguration, storage keys, or reservation state.

Using only RateLimiterRule would work technically, but it would couple rule selection to limiter execution and force the EntryProcessor and storage code to carry fields that are irrelevant once matching has already happened.

Decision: keep RateLimitConfiguration separate. Use RateLimiterRule for configured rule matching, then use ResolvedRateLimitRule as the runtime pair that crosses into the limiter execution layer.

#### 4.1.2 Deterministic Rule Evaluation Order

When several configured rules can apply to the same Domibus request, Domibus must evaluate them in a stable, configurable order. Every matching rule must either pass its normal check or qualify individually for the storage-failure ALLOW policy in section 4.1.4.

The required order is:

- Lower effective priority first. Priority is a Java signed int, from -2147483648 through 2147483647; negative values and zero are valid.

- For equal priorities, specific (non-global) rules before global rules. Comparing RateLimiterRule::isGlobal sorts false before true; the number of match conditions does not add another specificity level.

- For equal priority and specificity, alphabetical ruleName order using Java String natural ordering.

The optional property `domibus.rateLimiter.rule.<name>.priority` overrides `domibus.rateLimiter.default.priority`. An omitted rule priority inherits the effective domain default, shipped as an active `domibus.rateLimiter.default.priority=100` assignment in domibus-default.properties. Resolve this through DomibusPropertyProvider, with no Java fallback. A missing effective default, malformed integer, or value outside the signed-int range is a configuration error, not permission to substitute 100. Invalid live replacements retain the last valid configuration under section 4.3.6.

```properties
#Default evaluation priority inherited by rules without an override; lower values run first.
domibus.rateLimiter.default.priority=100
#Optional specific-rule override: uncomment to evaluate at priority 10 instead of the shared default.
#domibus.rateLimiter.rule.receivingPartyServiceAction.priority=10
#Optional global-rule override: leave commented to inherit the shared default of 100.
#domibus.rateLimiter.rule.receivingGlobal.priority=100
```

With the specific override enabled and the global override omitted, these rules run at priorities 10 and 100 respectively. Giving the global rule a lower priority, for example 0, explicitly permits global-first evaluation. With both overrides omitted, both inherit 100 and the specific rule wins the tie. Equal priorities retain specific-before-global ordering, but within each group the order changes from numeric limit to rule name. Numeric limits, windows, and cost types are not sorting criteria.

Normally, an accepted request must satisfy the quota of every matching rule. The explicit exception is an eligible storage failure under ALLOW: only that rule is bypassed, and evaluation continues under section 4.1.4. Evaluation stops at the first rejection. Tokens already consumed from earlier rules are not restored. Consequently, ordering affects not only which rejection is reported but also which quotas are consumed and the capacity available to subsequent requests. Rules after the rejecting rule are not evaluated. See section 4.1.3.

Priority expresses the desired evaluation order, not which quota is semantically stricter. For example, numeric limits alone cannot meaningfully compare 25 requests per minute with 100 requests per hour.

Pseudo-code:

```java
rules.stream()
    .sorted(Comparator
        .comparingInt(RateLimiterRule::getPriority)
        .thenComparing(RateLimiterRule::isGlobal)
        .thenComparing(RateLimiterRule::getRuleName))
    .toList();
```

Use comparingInt rather than subtracting priorities, which can overflow. Verification criteria: cover inherited and overridden priorities, changes to the shared default, negative/zero/extreme int values, invalid values, global-first evaluation, specific-first ties, alphabetical ordering independent of limits, and priority-only reloads preserving reservations and valid leases.

#### 4.1.3 Keep Earlier Consumption When a Later Rule Rejects

Keep the tokens consumed from earlier matching rules even when a later matching rule rejects the same request. Do not restore those tokens to local leases or refund their reservations to Hazelcast. This retains the current sequential behavior of ConfiguredRateLimiterService and avoids a multi-rule rollback mechanism.

Evaluate matching rules in the deterministic order described in section 4.1.2. Each rule that passes its normal quota check consumes the request cost immediately; known zero-cost payload evaluations consume nothing. An eligible storage failure bypassed under section 4.1.4 is not a successful quota debit. If a rule cannot grant admission because its quota is exhausted, reject the request and stop evaluation. The rejecting rule consumes no additional tokens, and later rules are not evaluated or charged.

For example, assume four matching rules evaluated in order A, B, C, D, a cost of one token per rule, one-token leases, and no concurrent requests, configuration changes, or expiration during the example:

| Rule | Available units before the request | Available units after the request | Result |
| --- | --- | --- | --- |
| A | 6 | 5 | Passes; consumption is retained. |
| B | 8 | 7 | Passes; consumption is retained. |
| C | 0 | 0 | Rejects; consumes nothing further. |
| D | 30 | 30 | Not evaluated. |

The message is not admitted, but A and B remain charged. Six such rejected attempts can exhaust A while no message passes all checks. This is an accepted consequence of this policy: earlier rule consumption accounts for attempts reaching those rules, not exclusively for messages admitted by every rule. Changing the rule order can change which quotas are consumed.

In particular, if a global rule has priority 0 and a matching specific rule has priority 10, the global check runs first. If it consumes one token but the specific rule then rejects, the global token remains consumed. Repeated rejected attempts can therefore exhaust global capacity used by unrelated traffic. Explicit global-first ordering accepts this no-rollback consequence; it does not introduce a refund or bypass the specific check.

Domibus keeps quota consumption separate from attempt and rejection metrics: earlier successful rules remain charged, while the rejecting rule consumes no tokens. Separate attempt and rejection metrics can describe rejected traffic without consuming unavailable quota. Rate limiter state remains aggregate counters and reservations, not a record or timestamp for every request.

This policy does not require a Hazelcast update per request. Requests consume valid local lease tokens as before; shared state is updated only when acquiring a lease. Existing reservations, including unused units in a newly acquired batch, remain for the lease-aware retention period in section 4.6.1. The same no-rollback behavior applies with local storage.

#### 4.1.4 Apply ALLOW Only to the Failing Rule and Continue Evaluation

When a matching rule encounters an eligible storage-availability failure or acquisition timeout and the domain action is ALLOW, continue evaluating the remaining matching rules in their normal order. Bypass quota verification only for the affected rule; do not immediately accept the whole request. Failure classification follows section 4.2.5, including errors surfaced through the availability cooldown in section 4.4.9.

A request is accepted only after every matching rule has either passed normally or qualified individually for ALLOW. A confirmed quota rejection still rejects the request and stops evaluation, whether it came from storage, a valid local rejection cache, or a full-allowance check. With action REJECT, an eligible storage failure also stops admission. Configuration, input, and programming errors must not be converted into ALLOW outcomes.

Example: the domain uses the following action, and one incoming message matches specific rule A and global rule B, both at priority 100, so A is evaluated before B:

```properties
domibus.rateLimiter.storage.failure.action=ALLOW
```

| Rule | Configured allowance | State when evaluated |
| --- | --- | --- |
| A: receiving from a particular partyFrom | 25 requests per minute | No usable local tokens; acquisition fails because storage is unavailable. |
| B: global receiving | 1,000 requests per minute | No usable local tokens and a still-valid cached rejection confirming quota exhaustion. |

Under the specified per-rule ALLOW policy, evaluation proceeds as follows:

```text
Evaluate A -> eligible storage failure -> ALLOW for A only
Continue to B -> confirmed quota rejection -> reject the message
```

This example assumes the planned local rejection cache, which is not currently implemented: an in-memory record on each Domibus node, per complete limiter key, of a previous confirmed storage QUOTA_EXHAUSTED denial and its original retry deadline. It is not Hazelcast Near Cache and does not record a storage exception as quota exhaustion.

For example, storage previously denied B a one-unit grant at 10:04:57 with a retry deadline of 10:05:00. An incoming one-unit request at 10:04:58 with no usable local B tokens can therefore be rejected by B without another shared-storage call, even if A separately fails to contact storage. Reusing that confirmed shortage avoids repeated calls until the original deadline; cache hits do not extend it. Usable local tokens take precedence, and reuse requires compatibility with the current configuration and request cost, including any additional units needed from storage. After expiry, the next eligible request may attempt acquisition again, but admission is not guaranteed. See [section 4.4.2](#442-cache-quota-rejections-locally-for-one-token-requests) and [section 4.4.3](#443-cache-payload-quota-rejections-by-cost-and-retry-deadline) for the cache validity and cost-aware reuse rules.

| A's outcome | B's outcome | Final result, assuming no other rules |
| --- | --- | --- |
| Eligible failure with ALLOW | Sufficient valid tokens | Accept; B consumes its request cost normally. |
| Eligible failure with ALLOW | Confirmed quota exhaustion | Reject because of B. |
| Eligible failure with ALLOW | Another eligible failure with ALLOW | Accept without verified quota for either rule. |
| Eligible failure with REJECT | Not evaluated | Do not admit the request. |

Keep consumption from earlier successful rules even if a later rule rejects, as required in section 4.1.3. A bypassed check does not fabricate tokens, establish a successful debit, or refund reservations that an uncertain acquisition may already have made. Any valid late grant remains governed by section 4.4.8 and cannot retrospectively alter the message's completed outcome. Record the difference between normal quota-verified passage and a rule bypassed because of storage failure.

ConfiguredRateLimiterService catches only DomibusRateLimitStorageException in its per-rule ALLOW path, records ALLOWED_UNVERIFIED with the complete storage key and rule ID, and continues the evaluation loop. It does not return an accepted whole-request result from that path. Storage-service selection occurs outside this catch; a missing configured service is a configuration error under either action.

The per-rule failure path must preserve rule order and the shared acquisition-wait budget and represent bypassed checks distinctly. Verification criteria: cover the A/B example, later rules consuming normally after an earlier bypass, multiple eligible failures, REJECT stopping evaluation, and earlier consumption remaining after a later rejection.

#### 4.1.5 Return Explicit Per-Rule Outcomes and an Optional Retry Delay

Represent each evaluated rule's outcome explicitly rather than relying only on an accepted boolean and an always-present numeric retryAfterMillis. Keep a convenient overall accepted/rejected decision for callers, while retaining the individual results in evaluation order.

| Outcome | Meaning | Retry delay |
| --- | --- | --- |
| ACCEPTED | The rule passed its normal quota check, including the known zero-cost case in section 4.5.3. | Absent. |
| ALLOWED_UNVERIFIED | An eligible storage failure or acquisition timeout was bypassed for this rule under ALLOW. No successful quota debit is implied. | Absent. |
| QUOTA_EXHAUSTED | Insufficient capacity remains for the required acquisition, but the request can fit within the configured allowance. | Present, calculated under section 4.6.4. |
| COST_EXCEEDS_LIMIT | A new lease is needed and the full request cost exceeds the configured allowance, under section 4.5.4. | Absent. |

For example, under a 10 MB rule, a 3 MB message may pass using valid local units, be allowed unverified during an eligible storage failure, or be temporarily rejected because too little quota remains. A 12 MB message needing a new lease receives COST_EXCEEDS_LIMIT instead of a misleading temporary retry delay. Check usable local leases first so valid grants made before a numeric limit reduction remain usable, as required in section 4.3.2.

Make absence of a retry delay explicit in the result contract; do not overload zero to mean both immediate retry and no meaningful retry time. Waiting alone cannot resolve COST_EXCEEDS_LIMIT under unchanged request cost and configuration. Storage cooldown and acquisition-timeout durations are not quota retry delays.

Retain the per-rule distinction even when a later rule changes the final message outcome. If A returns ALLOWED_UNVERIFIED and B returns QUOTA_EXHAUSTED, the overall result is rejected and records both outcomes. If B instead returns ACCEPTED and there are no further rules, the overall result is accepted but A remains visibly unverified. A request with no matching rules can still be accepted without inventing a rule result. Rules after the first rejection are not evaluated, and earlier consumption remains charged.

Configuration errors, missing required input, cancellation, and eligible storage failures under REJECT remain distinguishable Domibus-specific errors, not quota-rejection outcomes. Preserve causes and interruption as appropriate. An implementation or serialization error must not be converted into ALLOWED_UNVERIFIED. Transport-specific mapping of outcomes and errors remains part of the later integrations.

RateLimitDecision provides all four RateLimitOutcome values and nullable Long retryAfterMillis. Its isAccepted() means admission is permitted for that rule and returns true for both ACCEPTED and ALLOWED_UNVERIFIED; getOutcome() distinguishes normal quota verification from policy admission. An ALLOWED_UNVERIFIED decision retains its complete storage key and rule ID, reports zero granted and remaining local units, and has no retry estimate, oversized request cost, or limit. These zero values do not establish a successful debit or a verified local balance. RateLimiterEvaluationResult.isAccepted() describes overall admission, while getDecisions() preserves each evaluated rule's outcome in order, including unverified checks before a later rejection. No matching rules produces an accepted result with an empty decision list.

Verification criteria: cover all four required outcomes, both multi-rule examples, absent retry values, zero-cost checks, the pre-reduction lease exception, and errors remaining distinct.

### 4.2 Cluster State and Failures

#### 4.2.1 Fresh Quota After a Complete Cluster Restart

A fresh quota is acceptable after the entire Hazelcast cluster stops and restarts. In the current Domibus deployment, Hazelcast runs embedded inside each Domibus JVM. Stopping all Domibus nodes therefore also stops all Hazelcast members.

Rate limiter reservations and local token leases are held in memory. After this complete shutdown, the restarted cluster can create empty reservation state and grant leases from each rule's full configured allowance. It does not need to recover previous reservations or wait for the previous sliding window to expire. Durable persistence of rate limiter state is not required.

For example, a rule allows 100 requests per five minutes and all 100 have been consumed. If every Domibus node stops and the cluster restarts one minute later, the rule may grant another 100 requests. Exceeding 100 requests across a five-minute period that spans this restart is an accepted consequence of this decision.

The configured rules and limits still apply after restart; only the usage history starts fresh. Consequently, the configured limit is not guaranteed across a complete cluster restart. The decision covers a complete cluster shutdown and restart. Quota preservation during an individual member failure is covered in section 4.2.2, and protection from eviction is covered in section 4.2.3. Normal rolling restarts preserve shared history under the conditions in section 4.2.8.

#### 4.2.2 Preserve Reservations After a Single Node Crash

Existing reservations should survive a single Domibus node crash while the other cluster nodes continue running. Configure the rate limiter Hazelcast map with one synchronous backup (backupCount=1), so another member holds a copy of the reservation state. This protection assumes that the backup has been established on a member that survives the failure.

For example, nodes A, B, and C share a limit of 100 requests per five minutes. All 100 tokens have been reserved, and node A owns the corresponding map entry. If A crashes, the surviving backup must retain those reservations. Nodes B and C must not receive a fresh allowance simply because the owner of the entry failed; capacity becomes available as the existing reservations complete their lease-aware retention period in section 4.6.1.

Local leases on the crashed node are lost, but their unused tokens remain reserved in the shared state for that same retention period, as required by the no-return policy. The backup protects shared reservation state; it does not restore the crashed node's local leases.

The additional cost is storing one in-memory replica and synchronously replicating shared state updates during lease acquisition. Requests served from an existing local lease continue to consume tokens locally. These in-memory backups do not provide persistence across a complete cluster shutdown; the fresh-quota decision in section 4.2.1 still applies.

#### 4.2.3 Never Evict Active Reservations to Free Space

Hazelcast must not delete reservations that still count toward a quota in order to free cache space. Configure the rate limiter map with EvictionPolicy.NONE. Size-based LRU or LFU eviction is unsuitable for this reservation store because deleting an entry would allow a subsequent lease acquisition to recreate it with a fresh allowance.

For example, a rule has exhausted its 100-request allowance for a five-minute window. Removing its map entry to make room for another entry must not allow a second batch of 100 requests before the existing reservations have left the window. A backup does not prevent a deliberate eviction of the entry.

Cleanup may remove an entry only after its reservations no longer count toward the limit, including the lease-aware retention in section 4.6.1. TTL and idle expiration must follow the retention requirements in section 14.8; they must not provide another way to discard active reservations prematurely.

The maxEntries setting has been removed from rate limiter configuration, metadata, and deployment examples. Section 4.2.7 specifies that no total key-count or cache-capacity limit is imposed. Deployment sizing and monitoring must account for retained state without evicting active reservations.

#### 4.2.4 Configurable Storage Failure Behavior

Use the per-domain Domibus property domibus.rateLimiter.storage.failure.action to control admission when rate limiter storage is unavailable and a request needs a new lease. Supported values are REJECT and ALLOW. The default is REJECT, so the request is not admitted when its quota cannot be verified. Explicit action names make the admission policy unambiguous.

```properties
#Action when rate limiter storage is unavailable or lease acquisition times out.
#REJECT (default): reject the request when the required quota cannot be verified.
#ALLOW: allow the request without verified quota; the configured limit may be exceeded.
domibus.rateLimiter.storage.failure.action=REJECT
```

For example, node A cannot contact Hazelcast and has no usable local tokens left. With storage.failure.action=REJECT, it must not process another matching request without obtaining a lease. With storage.failure.action=ALLOW, it may allow that request despite the storage failure, accepting that the cluster-wide limit cannot be guaranteed for traffic admitted this way.

Requests that can be served from a valid local lease continue consuming already reserved tokens until the lease is exhausted or expires. The property does not extend a lease or create replacement local tokens. It also does not override an explicit rejection because a quota is exhausted; it controls behavior when storage fails.

The property is declared in domibus-default.properties with value REJECT and is read per domain by DomainRateLimiterConfigurationProvider into RateLimiterStorageFailureAction. Deployments may override it in domibus.properties or the domain configuration. Missing or unsupported action values are configuration errors reported using DomibusRateLimitException, not a reason to assume ALLOW or supply a Java default. Update existing configuration to the new property name and action values; the old boolean property is not retained as an alias.

The property, metadata, typed domain configuration, service checks, deployment examples, logs, and focused tests use REJECT and ALLOW. The service applies this policy only through the classified failure boundary in section 4.2.5, including the implemented acquisition timeout in section 4.4.7. Transport-specific error mapping remains to be defined.

#### 4.2.5 Restrict the Storage-Failure Action to Availability Failures and Timeouts

Apply domibus.rateLimiter.storage.failure.action only to explicitly classified storage-availability failures and expiry of the lease-acquisition wait budget. Do not treat every RuntimeException, every Hazelcast exception, or every DomibusRateLimitException as evidence that storage is unavailable. ALLOW is a deliberate availability trade-off, not a way to hide invalid configuration, missing input, or programming errors.

| Outcome | Treatment |
| --- | --- |
| Recognized storage-availability failure, such as an unavailable connection preventing acquisition | Apply REJECT or ALLOW according to the domain configuration. |
| Lease-acquisition wait budget expires | Apply the configured action and the timeout rules in section 4.4.7. |
| Request cancellation or thread interruption | Stop the request under section 4.4.12; do not convert cancellation into admission through ALLOW. |
| Storage confirms quota exhaustion | Return the quota rejection, regardless of the configured storage-failure action. |
| Invalid configuration, missing configured storage service, or missing required request input | Report the appropriate Domibus-specific error; do not allow admission merely because ALLOW is configured. |
| Unexpected implementation error | Propagate or translate it through the normal error boundary without converting it into admission. |

Represent availability failures and acquisition timeouts with distinguishable Domibus-specific exceptions or outcomes, preserving the original cause where relevant. Translate known backend failure conditions at the storage boundary. A remote execution or serialization wrapper must not cause an underlying configuration or programming error to be mislabeled as an availability failure. The existing generic DomibusRateLimitException also represents validation failures and is not sufficient by itself to identify an eligible storage failure.

The asynchronous Hazelcast adapter translates direct HazelcastInstanceNotActiveException, HazelcastClientNotActiveException, HazelcastClientOfflineException, TargetDisconnectedException, and OperationTimeoutException into DomibusRateLimitStorageException, preserving the backend exception as its cause. This applies to submission failures and exceptional completions. Translation requires a causal chain containing only these recognized availability types or supported transport/timeout causes: SocketException, SocketTimeoutException, EOFException, TimeoutException, or ClosedChannelException excluding ClosedByInterruptException. Synchronous submission also checks the caller's interruption state; asynchronous classification does not confuse the callback thread's interruption state with the caller's cancellation. Unknown or cyclic causes leave the original exception unchanged. Generic Hazelcast, execution, and serialization wrappers are not unwrapped into availability failures. Local retention validation remains outside the translation boundary.

Hazelcast's own operation timeout remains distinct from the caller's acquisition-wait budget. DefaultRateLimiterService reports budget expiry as DomibusRateLimitAcquisitionTimeoutException, a distinct subtype of DomibusRateLimitStorageException eligible for the configured policy. Direct cancellation and interrupted waits use DomibusRateLimitCancellationException, which is outside that availability boundary, and interrupted waits preserve the thread's interruption flag. Native submitToKey acquisition adds no Domibus worker pool or background retry and does not cancel an outstanding operation when a caller stops waiting.

Requests that can consume valid local tokens do not need a storage call. Failure handling does not extend leases, refund reservations, or populate the quota-exhaustion cache. Invalid runtime configuration follows the last-valid-configuration policy in section 4.3.6, not the storage-failure action.

ConfiguredRateLimiterService must distinguish storage-service selection errors from eligible failures during rule execution. A missing configured service must produce an error under both REJECT and ALLOW. Configuration loading and rule resolution errors must remain outside the availability-failure boundary; a broad RuntimeException catch must not convert them into admission.

Service exception handling must use the classified Domibus failure boundary. Verification must require a missing-service error for both actions. Verification criteria: cover recognized availability failures and timeouts with both actions, explicit quota rejections, invalid configuration and input, unexpected errors, and wrapped remote failures.

#### 4.2.6 Accept Wasted Reservations After Uncertain Acquisition Completion

Accept that an uncertain lease acquisition can leave unused reservations or, if execution is repeated, more than one reservation for the attempted acquisition. Do not add shared acquisition IDs and a deduplication ledger. Do not assume that a missing reply proves the operation did not execute, and do not compensate by subtracting an unconfirmed reservation from shared counters.

For example, a rule has 100 available units. An acquisition reserves 20, but the requesting node never receives a usable result. Those 20 remain counted. If execution is repeated and another 20 are reserved, the shared state can contain 40 reserved units while the node has received only one usable 20-unit grant. The other 20 are temporarily unavailable until their retention period ends. This conservative loss of usable capacity is accepted; it is not permission to invent or locally consume an unconfirmed grant.

The current acquisition command has no deduplication identifier and adds a reservation on each successful execution. Reusing its configuration, storage key, or timestamp does not make the mutation idempotent. Hazelcast's AP data structures do not generally promise exactly-once execution, so the design must allow for an uncertain result or repeated execution during failure handling. Normal replication to a backup copy is not itself a second logical grant. See the [Hazelcast execution guarantees](https://docs.hazelcast.com/hazelcast/5.6/faq#what-guarantees-does-hazelcast-offer).

Do not add a blind application retry loop to recover an uncertain acquisition. This does not disable Hazelcast's internal retries or change global Hazelcast invocation settings used by other Domibus features. A later eligible request may start a new acquisition after the previous tracked operation has completed, subject to per-key coordination and the cooldown in section 4.4.9. A caller timeout alone must not clear an outstanding acquisition or start an overlapping one.

Retain a valid, configuration-compatible late grant under section 4.4.8 and publish it locally at most once. Preserve its original validity deadline and do not change an already completed request's outcome. Missing, expired, or incompatible grants are not refunded. All retained reservations age out under the accounting horizon in section 4.6.2, including units for which no request was ultimately admitted.

This decision accepts under-utilization from lost or repeated reservations; it does not introduce an exactly-once guarantee or remove the other documented failure and configuration limitations. Local storage has no Hazelcast network retry path, but delayed or uncertain application completion must still obey once-only local publication and the no-refund policy.

Acquisition coordination must retain one tracked acquisition per node and key and avoid application retries based solely on uncertain completion. Verification criteria: cover lost replies, repeated successful reservation execution, valid late replies, duplicate callback publication, and eventual release through normal retention. Keep accounting for each actual successful reservation without adding shared deduplication state.

#### 4.2.7 Do Not Impose an Aggregate Storage Capacity Limit

Do not impose an application-level maximum number of retained limiter keys or a total cache-memory ceiling. Do not add a distributed capacity coordinator, a new-key admission quota, or an entry-count limit for the local storage strategy. This decision concerns aggregate storage capacity; it does not remove the per-state bucket ceiling in section 4.6.3 or change the configured traffic quotas.

With the current property-based exact-match rules, each domain, rule, and accounting configuration produces one storage key, not one key per message. Additional rules and domains increase the number of entries, and historical structural configurations can coexist until safe cleanup. The generic Java API can accept additional caller-defined keys, so this observation is not a universal bound on total state.

Continue safe expiration of accounting history and idle local runtime cleanup under sections 4.6.2 and 4.4.10. Never evict active reservations to free space. Deployment sizing and memory monitoring remain operational responsibilities, and there is no guarantee of a fixed total-memory footprint or graceful rejection before JVM memory exhaustion. Memory-allocation failures must not be treated as ordinary storage-availability failures that permit unverified admission under ALLOW.

Storage configuration must retain the no-eviction policy without an aggregate key-count or memory-cap property. Cleanup must remain consistent with reservation retention and in-flight ownership.

#### 4.2.8 Preserve Shared Quota During Normal Rolling Restarts

Preserve shared reservation history during a healthy rolling restart with unchanged rate limiter configuration and compatible application code. Do not reset a rule's quota merely because one Domibus node restarts. This requires a multi-member Hazelcast cluster with surviving reservation state and the synchronous backup policy in section 4.2.2.

Restart one Domibus node at a time using graceful shutdown. Wait for partition migrations to finish, start the replacement, and wait for it to join and for migrations and backup replication to complete before proceeding to the next node. Check cluster health throughout and never stop all members as part of this procedure. Hazelcast is embedded, so restart the Domibus application rather than independently restarting its Hazelcast member. See the [Hazelcast rolling-restart procedure](https://docs.hazelcast.com/hazelcast/5.6/maintain-cluster/restart-cluster).

The restarted node loses its local leases, but their units remain in the shared reservation history until normal expiration; do not refund or reconstruct those local balances. For example, if 80 units remain reserved under a 100-unit limit and no reservations expire during the restart, the shared state still has 80 reserved afterwards, leaving 20 units available for new grants. Surviving nodes can continue using their own valid local leases.

This does not promise preservation when all copies of reservation state are lost or when the complete cluster stops. The full-restart fresh-quota policy in section 4.2.1 still applies. With local storage, restarting a node loses its independent in-memory quota history; there is no shared backup to restore it. Changing the storage strategy follows the coordinated-restart policy in section 4.3.9, not this unchanged-configuration rolling procedure.

Storage identity must remain stable across ordinary node restarts. Deployment procedures must verify graceful shutdown and backup readiness. Verification criteria: cover shared reservations surviving a sequential member restart without restoring lost local leases.

### 4.3 Configuration Changes

#### 4.3.1 Preserve Reservations When the Numeric Limit Changes

Changing only a rule's numeric limit must preserve the reservations already recorded for that rule. The tenant, direction, rule identity, match conditions, window duration, bucket duration, and cost type remain unchanged. The new limit changes the permitted allowance; it must not create an empty usage history.

For example, a rule allows 100 requests per five minutes and 80 units are already reserved within the active window. If the administrator lowers the limit to 50, those 80 units still count. No new tokens may be granted under the new limit until enough reservations leave the window to make capacity available. The rule must not start from zero and grant another 50 tokens.

Increasing the limit also preserves history. If the administrator raises the limit from 100 to 150 while 80 units remain reserved, the available capacity becomes 70 units, not 150. The no-return policy continues to apply to unused leased tokens.

RateLimitKey.toStorageKey(RateLimitConfiguration) excludes the numeric limit from structural accounting identity so a limit-only change continues to use the same reservation entry in both local and Hazelcast storage. A numeric-limit change must not reset reservations.

Handling already granted local leases is covered in section 4.3.2. The accepted mixed-configuration behavior during propagation is described in section 4.3.4. Changes to window duration, bucket duration, cost type, or rule matching follow section 4.3.3 rather than this limit-only policy.

#### 4.3.2 Honor Existing Leases After a Limit Reduction

A node may continue consuming tokens granted before a numeric limit reduction until that lease is exhausted or reaches its original expiry. The reduction does not revoke those tokens, extend the lease, replenish it, or return unused tokens to shared storage. The previously granted units remain recorded in reservation history as required by section 4.3.1.

For example, node A holds five unused tokens in a lease that expires in three seconds. An administrator lowers the rule's limit, and the existing reservations exceed the new allowance. Node A may still use its five tokens during those remaining three seconds. It cannot obtain a new lease under the reduced limit until sufficient capacity becomes available in the sliding window.

This accepts a short transition during which requests can still be admitted using tokens granted under the old limit. The transition for each existing lease is bounded by its original expiry. The effective lease lifetime is min(bucketMillis, leaseTtlMillis), which is five seconds with the current defaults; rules with different settings can have different lifetimes. This bound concerns already granted leases, not the time needed to propagate the configuration change across the cluster.

After a node refreshes its configuration, its new lease acquisitions must apply the updated limit to the preserved reservation history. Nodes that have not refreshed may continue using the old limit as described in section 4.3.4. The same existing-lease policy applies when using local storage.

#### 4.3.3 Start Fresh Quota After Structural Rule Changes

A change to a rule's window duration, bucket duration, cost type, or matching conditions starts a new accounting configuration with fresh quota. Invalidate that rule's old local leases, temporary holds, and cached rejections when the new configuration becomes active. Do not mix old and new reservation units or bucket layouts. This differs from changing only the numeric limit, for which sections 4.3.1 and 4.3.2 preserve reservation history and honor existing leases.

For example, changing a rule from 100 requests per five minutes to 100 requests per minute gives the new configuration a fresh 100-request allowance. Usage under the previous window does not reduce that new allowance. Additional admissions across a structural change are an accepted consequence; administrators should not interpret the new setting as preserving the previous window's usage history.

Apply this reset only to the affected rule, domain, and accounting keys. A change from REQUEST_COUNT to PAYLOAD_SIZE must not reinterpret request tokens as bytes. A semantic change to the match conditions defines a different set of traffic. Cosmetic property formatting, description changes, priority-only edits, or reordering equivalent match conditions do not by themselves constitute a structural change.

Changing only a rule's priority, or the shared default priority inherited by that rule, changes evaluation order only. Preserve its RateLimitConfiguration, complete storage key, reservation history, and still-valid local leases and holds. Do not reset quota, discard compatible in-flight grants, or clear accounting state merely because the rules have been reordered. For example, a rule with a 100-unit allowance, 80 reserved units, and five unused local tokens changes from priority 100 to 10. If no units expire or are consumed during reload, it still has 80 reserved units, at most 20 available for new grants, and the same five local tokens until their original expiry. Both local and Hazelcast storage follow this policy.

For structural changes, keep old and new accounting configurations logically separate so an in-flight operation from the old configuration cannot update the new reservation state or republish an old lease or cached rejection. Invalidating old local units is not a refund to Hazelcast. Old reservation entries can remain until their safe cleanup time; they are not carried into the new quota. Returning later to previously used settings is another structural change, not permission to revive stale local state.

This decision defines behavior once the new configuration is active on a node. Section 4.3.4 accepts mixed configurations during propagation without a shared revision check. The same fresh-quota and local-invalidation policy applies with local storage.

RateLimiterConfigurationChangeListener uses the existing property-prefix listener and domain-scoped provider reset for configuration refresh. Cluster-aware metadata covers both composite domibus.rateLimiter.rule properties and shared defaults, as described in section 4.3.5. Local listener execution and cluster notification do not establish a shared activation revision or an all-node application barrier; section 4.3.4 retains the accepted mixed-configuration limitation.

Configuration activation must distinguish structural changes from numeric-limit-only and priority-only changes, identify the active accounting configuration, and invalidate incompatible per-rule local state without resetting unrelated rules. Verification criteria: cover each structural field, numeric-only changes retaining history, priority-only changes retaining history and valid leases, equivalent match formatting not causing resets, late results from an older configuration, and switching back to previously used settings.

#### 4.3.4 No Shared Configuration-Revision Check for Lease Acquisition

Do not add a shared active-configuration revision that every lease acquisition must validate. Do not require an outdated node to refresh its configuration before storage can grant its next lease. This deliberately favors a simpler design over coordinated cluster-wide activation. Consuming existing local units still requires no Hazelcast call.

Each node acquires leases using the effective configuration it currently knows. A node that has not received or applied a change can therefore acquire additional leases under its old settings. For example, after a reduction from 100 to 50 requests per five minutes with 40 units already reserved, a refreshed node sees 10 available units. An outdated node still calculates availability against 100 and can reserve more than the reduced limit permits. Both use the preserved reservation history for a numeric-only change; the history must not be reset merely because their numeric limits differ.

This is distinct from honoring already granted leases in section 4.3.2. Configuration propagation delay can allow new grants under the old limit, and that transition is not bounded by the lifetime of one existing lease. If a configuration notification is missed or never broadcast, divergence can last until the node is refreshed or reconfigured. During a structural change, nodes may temporarily use separate old and new accounting configurations; the design does not promise simultaneous activation or one common quota across that transition.

Normal configuration reloads must still invalidate incompatible local leases, holds, and cached rejections, and stale callbacks must not reinstall state that their own node has already invalidated. These local checks and the separation of structural accounting state remain required; rejecting a shared revision guard does not remove them. Numeric-only changes continue to preserve history and honor valid existing grants. Priority-only changes preserve accounting and valid leases too; nodes may temporarily evaluate rules in different orders while sharing the same reservation entries.

Use Domibus's existing property-change broadcast mechanism with the rule-property coverage specified in section 4.3.5. No new shared revision authority, all-node activation barrier, or revision-check Hazelcast call is required by this decision. Apply normal per-node refresh behavior with local storage too, where quotas are already independent per node.

Local configuration handling must retain invalidation and late-result compatibility checks without shared revision validation. Operational documentation must describe the propagation limitation. Verification criteria: cover lease acquisitions from nodes using different numeric limits without resetting history.

#### 4.3.5 Broadcast Rule Changes Through the Existing Domibus Mechanism

Rate limiter properties use the existing Domibus property-change broadcast mechanism to notify other nodes when their effective domain configuration changes. In CorePropertyMetadataManagerImpl, the composite DOMIBUS_RATE_LIMITER_RULE metadata is clusterAware=true, covering named rule properties and supported children such as domibus.rateLimiter.rule.<name>.priority. DOMIBUS_RATE_LIMITER_DEFAULT_PRIORITY uses the normal cluster-aware domain metadata for domibus.rateLimiter.default.priority. Both shared and per-rule priority notifications therefore have metadata coverage.

RateLimiterConfigurationChangeListener already handles the domibus.rateLimiter property prefix and calls the domain-scoped provider reset. Priority updates use that existing path; they do not require a separate listener, broadcast mechanism, activation framework, or last-valid-configuration framework. The general validation requirements in section 4.3.6 remain distinct from this priority wiring.

On a receiving node, use the normal property-change handling and domain-scoped configuration refresh. Apply the numeric-only, priority-only, and structural-change policies in sections 4.3.1 through 4.3.3, including local lease, hold, and rejection-cache handling. Do not reset quota history merely because a notification is received, and do not invalidate unrelated domains.

For example, reducing a receiving rule from 100 to 50 on node A should notify node B through the established cluster mechanism. Once B refreshes, its new lease acquisitions use 50 against the preserved history. B may continue using 100 before that refresh, as accepted in section 4.3.4. Broadcasting does not introduce simultaneous activation, acknowledgements from every node, or a shared revision check on lease acquisition.

Use the same configuration propagation with the local storage strategy in a cluster; refreshing the rules does not turn independent per-node quotas into a shared quota. This decision concerns supported Domibus property updates. It does not imply that editing a node's properties file directly automatically distributes that file to other nodes.

Verification criteria for the existing broadcast path: cover domain scoping, numeric, priority and structural changes, shared-priority changes affecting only inheriting rules, and delayed delivery. Preserve the no-shared-revision decision.

#### 4.3.6 Validate Replacements Before Activating Them and Keep the Last Valid Configuration

Build and validate a complete replacement rate limiter configuration for the affected domain before making it active on a node. If an update is invalid, retain the last successfully validated configuration and continue enforcing it. Report the rejected update clearly so the administrator knows that the requested settings did not become effective. Do not silently disable rate limiting or switch to defaults because replacement validation failed.

For example, a domain currently enforces 100 requests per minute. An administrator enters an invalid limit value. The node continues enforcing 100 and reports the invalid property instead of replacing the working configuration or allowing traffic without enforcement. Once a corrected replacement validates successfully, activate it and apply the normal numeric-limit or structural-change policy.

Publish the complete validated configuration coherently: a request should resolve rules from one active snapshot, not a partially replaced mixture. Keep the old snapshot and its accounting state usable while a candidate is built. Only after successful validation should activation apply the required local lease, hold, and rejection-cache changes. An invalid update must not itself reset shared quota, invalidate working leases, or erase the previous rule set.

Validate the effective values obtained through the normal Domibus property mechanism, including shared defaults and rule overrides. Malformed values must not silently fall back to a different meaning, including top-level enabled and storage-failure settings. A disabled but valid configuration remains an explicit supported choice; an invalid configuration is not equivalent to disabling the limiter.

DomainRateLimiterConfigurationProvider reads the effective domibus.rateLimiter.enabled value through its strict required Boolean parser. Malformed, blank, or missing effective values raise a DomibusRateLimitException even under storage.failure.action=ALLOW; an omitted override still inherits the shipped false default. This validates initial loading and candidate values without implementing the last-valid replacement lifecycle described below.

If no valid configuration exists yet, fail the domain's rate-limiter initialization with a clear Domibus-specific configuration error. There is no last-valid snapshot to reuse. Do not fabricate a disabled configuration or let storage.failure.action=ALLOW bypass the initialization error. Exact integration with application startup and transport-specific error responses remains part of the later integration work.

The last-valid snapshot is local to each node and domain. This does not introduce a shared configuration revision, persistence of runtime snapshots across restarts, or simultaneous cluster activation. Existing property broadcasts still apply, and different nodes can refresh at different times as accepted in section 4.3.4. Atomic publication of a local snapshot does not by itself make a series of separate administrative property edits a cluster-wide transaction.

A rate limiter property-change notification must not discard the cached domain provider's working configuration before its replacement has been validated. Reconstruction failure must leave the last-valid snapshot available; cache invalidation alone is not a valid replacement lifecycle.

The configuration provider must retain the active immutable snapshot during candidate validation, publish only a valid replacement, and expose rejected updates without reporting them as successful activation. Verification criteria: cover invalid edits preserving enforcement and leases, successful correction, initial invalid configuration, domain isolation, malformed top-level values, concurrent reads during reload, and structural invalidation occurring only after successful validation.

#### 4.3.7 Preserve Reservations Across Rule Disablement and Re-Enablement

Once a node applies a valid configuration that disables a rule, evaluation skips that rule. Traffic that passes while the rule is disabled is not charged later when the rule is re-enabled. Changing only the enabled flag must not change the rule's storage key or clear its unexpired reservations.

When disablement takes effect, discard the affected rule's unused local lease tokens, local holds, and cached decisions. Do not refund any corresponding reservations to storage. Re-enabling the rule with otherwise unchanged settings retains its unexpired reservations, but cannot reuse the discarded local tokens.

For example, a rule permits 100 units and has 80 reserved. It is disabled briefly, then re-enabled unchanged before those reservations expire. The 80 reserved units still count, including any unused local tokens discarded on disablement, leaving at most 20 available for new leases if there has been no other relevant activity. If the reservation retention period has already ended, capacity becomes available through normal aging, not through the enablement toggle.

If a lease acquisition started before disablement and its response arrives after disablement takes effect, that response must not restore local tokens, even if the rule has already been re-enabled. Any reservation made by that acquisition remains in storage and expires through normal aging; it is not refunded.

Other setting changes keep their existing behavior: a numeric-only limit change preserves reservation history, while changes to window, bucket size, cost type, or matching conditions follow the structural-change policy in section 4.3.3. These policies also apply to settings edited while the rule is disabled.

Apply disablement and discard local state only after the replacement configuration passes validation. An edit that disables the last enabled rule while leaving the domain limiter enabled is invalid under section 4.3.8. Reject that replacement and leave the previous configuration and its leases intact.

A valid single-rule disablement must not affect other rules or domains. All requirements in this section apply to both Hazelcast and local storage.

#### 4.3.8 Require Enabled Rules When the Domain Limiter Is Enabled

Keep the validation that an enabled domain rate limiter must have at least one enabled rule. Do not silently accept an empty enabled configuration as a valid no-op. To stop all rate limiting for a domain explicitly, set:

```properties
domibus.rateLimiter.enabled=false
```

A domain limiter with enabled=true and no enabled rules is invalid, whether no rules are defined or every defined rule is disabled. On initial loading without a valid prior snapshot, report a Domibus-specific configuration error. The storage-failure action does not bypass this validation.

For a live update, apply the last-valid-configuration policy from section 4.3.6. For example, if one rule remains enabled and an administrator disables that last rule while keeping the domain limiter enabled, reject the candidate configuration and retain the complete previous snapshot, including that rule. Report that the requested change did not become effective. Do not first discard the working rule's leases or partially publish the invalid configuration.

A valid domain configuration with enabled=false is the explicit way to suspend all checks; it does not require an enabled rule. This decision does not require every direction to have a rule, or every message to match one. An enabled domain can have valid rules for selected traffic only; requests with no matching rule continue without a limiter debit.

DomainRateLimiterConfigurationProvider.createConfiguration must reject an enabled limiter when createRules returns no enabled rules. Atomic replacement and last-valid fallback must preserve this validation. Verification criteria: cover initial empty configuration, all rules disabled, invalid removal of the last enabled rule, explicit domain disablement, and a valid configuration whose rules do not match a particular request.

#### 4.3.9 Require a Coordinated Restart to Change the Storage Strategy

Do not activate a live change of domibus.rateLimiter.storage between local and hazelcast. Require a coordinated restart of the Domibus deployment. Do not use a rolling transition that leaves some nodes enforcing independent local quotas while others use a shared quota for the same rules.

Reject a live candidate that changes the active storage strategy with a clear Domibus-specific configuration error and retain the last valid configuration under section 4.3.6. Do not invalidate its leases, change the destination of in-flight acquisitions, or partially apply other fields from that rejected candidate. Report that the storage change requires restart; storage.failure.action=ALLOW must not bypass this restriction. Other supported rule changes keep their specified dynamic behavior.

For the coordinated change, stop admission and shut down the deployment before starting it with the new storage setting consistently configured on its nodes. Do not transfer or merge reservation history between strategies. The new strategy starts with fresh quota, consistent with the complete-restart policy in section 4.2.1. This is distinct from the normal rolling restart in section 4.2.8, which preserves shared history with unchanged settings.

For example, three nodes each enforcing a local 100-request allowance may collectively have used more than a single shared 100-request allowance. The rate limiter does not attempt to merge their histories when changing to Hazelcast, or distribute a shared history when changing back to local. The coordinated restart establishes the new behavior with fresh in-memory state.

The property and configuration lifecycle must enforce restart-only storage-strategy activation and retain the old active snapshot when a live change is attempted. Writable or cluster-aware property metadata must not permit runtime backend switching. Verification criteria: cover both switching directions, rejected updates leaving leases and in-flight ownership unchanged, and initial loading of the selected strategy after restart.

### 4.4 Local Lease Coordination

#### 4.4.1 Coordinate Concurrent Lease Acquisition per Node and Key

Allow at most one lease acquisition to be in progress for the same limiter key on a given Domibus node. If another thread on this node is already asking storage for tokens for that key, wait for that existing acquisition instead of sending another request to storage. If no acquisition is in progress, register and start one. Coordinate this check and registration atomically so two threads cannot both start a refill. For Hazelcast, submission is asynchronous under section 4.4.13; each caller waits within its own remaining evaluation budget.

Coordination is local to the node and the complete limiter key, including its domain, direction, rule, and matched values. Different keys remain independent, and different Domibus nodes may acquire leases concurrently. Shared storage still performs its atomic reservation check for each acquisition; this decision does not introduce a cluster-wide lock around request processing. Apply the same local coordination when using the local storage strategy.

For example, node A has no local tokens for a receiving-rule key. Three request threads arrive before Hazelcast responds:

| Thread | What it does | New Hazelcast acquisitions |
| --- | --- | --- |
| Thread 1 | Starts an asynchronous acquisition for 20 tokens, then waits. | 1 |
| Thread 2 | Sees that node A is already acquiring tokens for the same key and waits for that operation's completion. | 0 |
| Thread 3 | Also waits for the existing operation rather than starting another one. | 0 |

When Hazelcast grants 20 tokens, the coordinator adds them once to node A's local pool and notifies the waiting threads. Each thread then checks and atomically consumes its own request cost. Assuming a cost of one token, no expiry, and no other consumers, all three succeed and 17 tokens remain. There was one acquisition for 20 tokens, not three acquisitions and not a separate 20-token balance for each thread.

Each thread has its own remaining waiting budget. If thread 2 times out first, only its wait ends; threads 1 and 3 can keep waiting within their budgets, and the acquisition remains tracked. A different key on node A does not wait for this operation. Node B can independently acquire tokens for the same shared limiter key. These waits concern the acquisition result, not the lifetime of thread 1; they do not mean calling Thread.join().

Waiting does not itself grant admission. After waking, each thread must recheck the current lease's expiry and remaining units and consume its own request cost atomically. If a lease is too small to serve every waiting request, a subsequent acquisition may be needed, still with only one acquisition in progress for that key. Threads must not reuse a stale lease reference or assume that another thread's successful acquisition accepted their request too.

The per-key coordinator owns completion and installs each grant in the local pool at most once before notifying waiting callers. Do not let every waiter independently cache the same returned grant: sharing an acquisition shares one balance, not one copy of the balance per request. A caller's timeout ends only its wait, not the coordinator's ownership of the pending acquisition.

If acquisition is rejected or fails, the waiting threads must be released; quota rejection and the configured storage-failure policy still apply. This decision does not add waiting for future quota to replenish. Caching of quota rejections for one-token requests is covered in section 4.4.2, and cost-aware caching for payload-size requests is covered in section 4.4.3. The configurable total-wait bound is defined in section 4.4.7. Uncertain completion follows section 4.2.6, and availability failures use the cooldown in section 4.4.9.

DefaultRateLimiterService must coordinate acquisition and publication of local leases, with a second lease check after entering the per-key coordination mechanism. Ensure coordination state can be cleaned up without creating competing acquisitions for the same key. Verification criteria: cover a shared successful refill, insufficient grants, expiry while waiting, rejection, storage failure, and independence of different keys.

Current implementation: DefaultRateLimiterService owns one coordinator per complete storage key. It atomically checks the local lease and registers a pending acquisition; concurrent callers join that operation. Completion publishes its unexpired grant once before releasing waiters, and each waiter rechecks and consumes its own cost under the coordinator. A shared denial is reused only when the caller's cost and numeric allowance match the acquisition's values; other callers may acquire again after it completes, using their remaining budget. Different keys and service instances remain independent. Periodic coordinator cleanup is still pending.

The coordinator currently retains one local lease rather than the multiple-lease pool required by section 4.4.5. A balance too small for a larger request can still be discarded when that request starts a refill; this includes mixed-cost concurrent traffic. Pooling and attempt-owned holds remain separate pending work. The implemented coordination prevents overlapping acquisitions and duplicate publication but does not yet solve partial-balance reuse.

#### 4.4.2 Cache Quota Rejections Locally for One-Token Requests

When storage confirms that a lease cannot be granted for a one-token request because the quota is exhausted, remember the rejection locally until its original retry deadline. Subsequent one-token requests for the same limiter key may reuse that rejection without making another storage call. This section covers request-count rules with a cost of one token; the cost-aware policy for variable-cost payload requests is defined in section 4.4.3.

Store one temporary retry-not-before deadline per complete limiter key on each Domibus node, not an individual request history. Check for usable local lease tokens before consulting this deadline. If no token can be consumed and the deadline is still in the future, reject locally and report the remaining delay. Do not extend the deadline when a request uses the cached rejection. Remove expired rejection entries, and invalidate a rule's cached rejections when its accounting configuration changes or a refill succeeds for that key. A priority-only edit does not change that accounting configuration. An in-flight acquisition under an older accounting configuration must not republish a stale rejection after that invalidation.

For example, at 10:04:57 a node with no usable local tokens receives a quota denial with an earliest retry time of 10:05:00. Requests at 10:04:58 and 10:04:59 are rejected locally with approximately two seconds and one second remaining, respectively. At 10:05:00, the next request may attempt a new lease acquisition. The deadline is permission to check again, not a guarantee that capacity will be available: other nodes may have reserved it in the meantime.

Preserve the retry deadline associated with the original denial rather than restarting the original delay for every cache hit. If that deadline has already passed, do not reuse the rejection. Publication and expiry of cached rejections must work with the per-key acquisition coordination in section 4.4.1: waiting threads recheck the resulting lease or rejection, and only one thread per node and key attempts the next acquisition when eligible.

Consult each cached rejection only when its rule is reached in the normal evaluation order. A cached rejection from rule B must not skip rule A or restore tokens that A already consumed. Stop at the rejecting rule as required by section 4.1.3. Other keys and other nodes remain independent. The same behavior can avoid repeated storage operations when using the local strategy.

Cache only confirmed quota exhaustion, not storage exceptions, connection failures, or timeouts. Those failures continue to follow the domain's storage.failure.action policy; the separate availability-failure cooldown is described in section 4.4.9. Do not reuse a denial for a larger request cost to reject a smaller request: insufficient capacity for ten units does not establish insufficient capacity for one unit.

The local rejection cache is not yet implemented. Its deadline state must be coordinated with per-key lease acquisition in DefaultRateLimiterService. Verification criteria: cover reuse before the deadline, a new acquisition after the deadline, no deadline extension on repeated hits, decreasing retry-after values, local-token precedence, configuration and successful-refill invalidation including in-flight results, key isolation, normal multi-rule ordering, and storage failures not being cached as quota exhaustion.

#### 4.4.3 Cache Payload Quota Rejections by Cost and Retry Deadline

Extend local rejection caching to PAYLOAD_SIZE rules by retaining the cost of a temporarily rejected request together with its original retry deadline. A cached denial may reject another request for the same complete limiter key only when its byte cost is at least the rejected cost and the deadline has not passed. A smaller request must still be evaluated because it may fit the available allowance. When combining leases under section 4.4.5, also compare the additional units currently needed from storage with the minimum additional units that storage denied; the full request cost alone is not sufficient evidence for reusing a rejection.

For example, under a rule allowing 100 MB per five minutes, storage temporarily denies an 8 MB request with no usable local units and supplies a retry deadline three seconds away. During those three seconds, requests costing 8 MB or 12 MB may reuse that rejection locally while their additional storage requirement remains at least 8 MB. A 2 MB request cannot be rejected using that cached result; evaluate it normally, without assuming that it will succeed. If an 8 MB request can now reuse 4 MB locally, its 4 MB shortfall must not be rejected solely because an earlier 8 MB acquisition was denied.

Keep one rejection record per limiter key on each node, not a record for every rejected request or every payload size. The entry can contain minimumRejectedCostBytes, minimumRejectedAdditionalUnits, and retryNotBeforeMillis. All values describe the same confirmed denial; minimumRejectedAdditionalUnits is the minimum grant that storage actually refused, not the desired prefetch batch size. A later confirmed denial may replace the record, but do not independently combine the smallest costs from one denial with the latest deadline from another: that would claim a rejection interval that storage has not established.

Check usable local tokens first. If a new lease is needed and the cost exceeds the full configured allowance, return the distinct no-retry-after rejection from section 4.5.4 before considering a cached temporary denial. Otherwise, reuse the cache only when requestCost >= minimumRejectedCostBytes, the current additional units needed >= minimumRejectedAdditionalUnits, and the original retry deadline is still in the future. Report the remaining delay without extending the deadline on cache hits.

Use the same configuration invalidation, normal rule ordering, per-key acquisition coordination, and storage-failure exclusions as section 4.4.2. Invalidate the cached record after a successful refill for that key, and prevent an in-flight result from an older configuration from republishing a stale rejection. Expired entries can be removed; the next eligible request may acquire a lease, but the deadline does not guarantee that quota will be available. The policy applies to both local and Hazelcast storage.

Cache only confirmed temporary capacity shortages. Do not cache missing payload-size errors, storage failures, or the full-allowance rejection as a temporary rejection record. Known zero-cost requests remain governed by section 4.5.3. The rejecting rule consumes no units, while consumption from earlier rules remains unchanged under section 4.1.3.

The planned local rejection entry must be cost-aware, with publication and invalidation consistent with local lease coordination. Payload rejection caching is not yet implemented. Verification criteria: cover equal and larger costs reusing a denial, smaller costs and smaller storage shortfalls proceeding to normal evaluation, deadline expiry and non-extension, replacement of complete rejection records, configuration and successful-refill invalidation, valid local-token precedence, and full-allowance rejection taking precedence over a temporary cached result.

#### 4.4.4 Allow a Single Request to Exceed the Normal Lease Batch Size

maxLeaseUnits and maxLeasePercentage control normal lease batching, not an additional maximum request or payload size. When one eligible request needs more units than the normal batch, request enough units to cover that request. This exception must not increase the rule's total allowance or bypass the atomic available-quota check in storage.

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

RateLimitConfiguration.calculateRequestedUnits must retain the single-request exception and use the additional units needed when combining leases. Property comments and JavaDoc must describe these semantics. Verification criteria: cover both lease-size caps, requests below and above the normal batch, sufficient and insufficient available quota, partial local balances, and the full-allowance boundary.

#### 4.4.5 Combine Remaining Valid Units Across Local Leases

Retain and reuse remaining valid units when a request does not fit a single local lease. A request may consume units from multiple local leases for the same limiter key and compatible configuration. Consume units in earliest-expiry order. Do not discard a valid balance merely because it cannot cover the next request on its own.

For example, a node holds 4 MB of valid local units and the next request costs 6 MB. It needs at least 2 MB from a new lease, not another 6 MB. With a normal batch of 10 MB, it may request 10 MB but specify a minimum grant of 2 MB. If storage can grant only 2 MB, the request can still proceed using the existing 4 MB plus the new 2 MB, provided all units remain valid at consumption time.

Keep each contributing lease's original expiry. If the old 4 MB expires at 10:00:02 and a new lease expires at 10:00:05, combining their balances must not make the old units usable beyond 10:00:02. Retain per-lease remaining-unit and expiry metadata locally, removing exhausted or expired balances. This tracks leases, not individual request timestamps, and does not require shared lease IDs or returning reservations to Hazelcast.

Atomically check and consume the complete request cost across the eligible local balances. Never admit a request using expired units or permanently debit only part of its cost when the rule rejects it. A storage grant does not by itself guarantee admission: recheck the relevant balances and expiry after the acquisition returns. If older units expired during the call, the original shortfall calculation may no longer cover the request. Any newly granted units retain their own original expiry, and their shared reservations are not refunded.

Use the shortfall for both the minimum grant and the batch-size calculation in section 4.4.4. Keep the rejection cache aware of the denied additional-storage requirement as described in section 4.4.3. Normal rule ordering, no rollback of earlier rules, numeric-limit-change handling, and the distinct full-allowance rejection remain unchanged. Apply the same local pooling behavior with both storage strategies.

The per-key local pool must support multiple valid lease balances and atomic earliest-expiry consumption. Coordinate refills under section 4.4.1. Verification criteria: cover partial balances, grants smaller than the normal batch but sufficient for the shortfall, expiry during acquisition, separate lease expiries, failed refills without partial consumption, concurrent consumers, and cache reuse after the local shortfall changes. Protect units during refill as defined in section 4.4.6 and apply the wait bound in section 4.4.7.

#### 4.4.6 Hold Local Units for a Request Awaiting Refill

Temporarily reserve a request's contributing local units while it acquires the additional units needed from storage. Other threads must not consume those held units. This prevents a request's calculated shortfall from becoming insufficient merely because another thread spent the local contribution while the storage call was in progress.

For example, a 6 MB request holds 4 MB from existing local leases and acquires at least another 2 MB. During the acquisition, a different request for the same key cannot spend the held 4 MB. Any other unheld valid units remain available for normal local consumption, and different limiter keys remain independent.

A local hold is not consumption and does not create another reservation in Hazelcast: those units were already reserved when their leases were granted. Preserve the contributing leases and their original expiries. A hold does not extend validity; if its units expire during the call, they cannot contribute to admission. Exclude units held by other requests when calculating usable local balances, while accounting for the current request's own still-valid holds.

After a successful refill, atomically validate and consume the full cost from the held contribution and the new grant in earliest-expiry order. If the request finishes without that successful full-cost consumption, including rejection, failure, timeout, or cancellation, release only its still-valid, configuration-compatible held units back to the local pool. Expired units remain unusable, and units from an invalidated structural configuration must not reappear in the new pool. No units are returned to shared storage, and tokens already consumed from earlier matching rules are not restored.

Associate each local hold with its waiting attempt so completion and release happen at most once. A delayed callback is the local completion handler for the asynchronous acquisition, running after the caller has stopped waiting. It must not consume or release that hold again after the request has finished. Keep coordination local and scoped to the key; this does not introduce a distributed lock or shared lease-return protocol. Apply the total-wait bound from section 4.4.7 so a request cannot hold units indefinitely while waiting.

Lease pooling must provide locally owned hold state and atomic hold/commit/release operations. Verification criteria: cover competing consumers, unavailable held units, failed-refill release, expiry during refill, timeout and cancellation, structural invalidation, and callbacks racing with completion. Handling the newly granted lease itself when its result arrives after a timeout follows section 4.4.8.

#### 4.4.7 Bound the Total Wait for Lease Acquisition

Use a configurable, finite timeout for waiting to acquire the units needed for admission. The default total acquisition-wait budget is 1,000 milliseconds, configurable per Domibus domain. Include time waiting behind another thread's acquisition for the same key and time waiting for the request's own storage acquisition. Share one budget across all matching rules in an evaluation; do not restart it when moving from coordination to storage, rechecking a result, or continuing to a later rule after ALLOW. For example, after 700 milliseconds of coordination waiting, only 300 milliseconds remain for storage waiting under the default, not another full second. This bounds acquisition waiting, not the full duration of AS4 reception or message processing, and does not add waiting for future quota to replenish. Asynchronous Hazelcast submission with synchronous bounded waiting is defined in section 4.4.13.

When the wait budget expires without a completed successful acquisition, apply the domain's storage.failure.action policy: with REJECT, the default, do not admit the request; with ALLOW, record ALLOWED_UNVERIFIED for the affected rule and continue evaluating the remaining rules under section 4.1.4. A later rule can still consume usable local tokens or reject on confirmed quota exhaustion, but it does not receive a fresh waiting budget. Report a timeout distinctly from confirmed quota exhaustion. Do not store the timeout in the quota-rejection cache, invent a quota retry-after value, or let ALLOW override a definitive limit rejection that has already been obtained.

Release the request's temporary local holds as specified in section 4.4.6. The timeout does not extend lease expiries or undo reservations that storage may already have made. A timed-out caller does not prove that the storage operation was cancelled or that no lease was granted. Preserve per-key acquisition coordination while an operation is still outstanding; do not start overlapping acquisitions merely because a caller stopped waiting. Retain usable late grants as described in section 4.4.8.

Configure the timeout with the per-domain property domibus.rateLimiter.acquire.timeout.millis. Declare its 1,000-millisecond default in domibus-default.properties rather than a Java fallback, with normal overrides through domibus.properties and domain configuration. Track elapsed waiting against a monotonic deadline so wall-clock adjustments do not restart or extend the budget.

```properties
#Maximum total wait in milliseconds for lease acquisition, including per-key coordination and storage waiting.
domibus.rateLimiter.acquire.timeout.millis=1000
```

This property controls waiting for tokens, not the AS4 processing duration or the rate-limit window. It is separate from domibus.rateLimiter.storage.failure.cooldown.millis in section 4.4.9. The two defaults do not combine into a 1,100-millisecond waiting period: requests do not wait for a cooldown to finish.

Acquisition waiting must propagate one budget through local coordination and storage waiting, use a Domibus-specific timeout outcome, and apply the configured failure policy. Verification criteria: cover queueing plus storage time sharing the budget, no budget reset on wakeups, release of holds, both storage-failure actions, expiry during waiting, and an outstanding operation completing after its caller timed out.

Current implementation: domibus.rateLimiter.acquire.timeout.millis is shipped with default 1000, registered as cluster-aware domain metadata, and strictly read into DomainRateLimiterConfiguration. Values must be positive and representable as nanoseconds, at most 9223372036854 milliseconds; missing or invalid effective values are configuration errors. ConfiguredRateLimiterService creates one RateLimitAcquisitionBudget for the evaluation and passes it through every rule. A later rule gets no new wait after that deadline expires, but can still consume valid local tokens or reject an oversized cost. Hold release remains pending with lease pooling.

#### 4.4.8 Retain Valid Grants That Arrive After a Caller Times Out

A successful lease result arriving after the waiting caller has timed out may still be added to the local pool for subsequent requests. This is possible because the asynchronous acquisition and the caller's synchronous wait have separate lifetimes, as defined in section 4.4.13. Publish the grant only if it has not expired and remains compatible with the node's active accounting configuration. Preserve its original expiry; receiving a late result does not start a new lease lifetime.

A caller's wait timeout must not complete the shared acquisition exceptionally or cancel its completion tracking. Conversely, if the acquisition itself completes exceptionally, that completed operation cannot subsequently deliver a successful grant. Do not invent tokens from an uncertain result; any reservation already written remains counted until it ages out under section 4.2.6.

For example, an acquisition returns 20 units with an expiry of 10:00:05. The original caller times out at 10:00:01, but the result arrives at 10:00:02. If still configuration-compatible, the 20 units can serve later requests during their remaining three seconds of validity. If the result arrives at or after 10:00:05, discard it locally. A structural configuration change that invalidated the grant also prevents publication, even if its expiry is still in the future. A numeric-only limit reduction follows the existing-grant policy in section 4.3.2 rather than automatically discarding the grant.

The original caller's outcome remains final. Do not turn its rejection into acceptance, retrospectively debit a request admitted under storage.failure.action=ALLOW, or consume units on its behalf after timeout. Its temporary holds have already been released as required by section 4.4.6. Publishing the new grant must not resurrect or release those holds again.

Keep the acquisition tracked until it actually completes, publish its grant at most once, and coordinate publication with timeout handling, local consumers, and configuration invalidation. This requires local completion ownership, not a shared lease-return protocol. Discarding an expired or incompatible result does not refund Hazelcast: its reservations remain until they age out under the normal accounting policy. The same late-result policy applies to the local storage strategy if completion is delayed.

Acquisition coordination must separate caller completion from acquisition completion and provide once-only, expiry-aware, configuration-compatible publication of late grants. Verification criteria: cover results before and after expiry, structural invalidation, numeric limit reductions, both storage-failure actions, timeout/completion races, and no duplicate publication or hold release.

Current implementation separates caller waiting from acquisition ownership, retains a pending operation after timeout or interruption, and publishes a late grant at most once if its original expiry has not passed. Expired grants are discarded without refunds, and completed requests are never charged by callbacks. Publication belongs to the coordinator for the existing complete key. Full activation and invalidation, including structural A-to-B-to-A changes and disable/re-enable transitions, remain pending; key separation alone does not satisfy that lifecycle requirement.

#### 4.4.9 Use a Short Cooldown After a Storage Availability Failure

Use a configurable cooldown after an explicitly recognized storage-availability failure. The default is 100 milliseconds. Keep the cooldown locally per Domibus node and complete limiter key, including its domain, so one key's failure does not automatically prevent another key or another node from attempting acquisition. This reduces repeated calls to unavailable storage when failures return quickly.

Record a monotonic retry-not-before deadline from the observed failure. During the cooldown, do not start another storage acquisition for that key. Check valid local tokens first; requests covered by those tokens continue normally. If storage is still needed, apply the domain's current storage.failure.action immediately: REJECT refuses admission and ALLOW permits admission without verified quota. Do not sleep or queue requests until the cooldown ends.

For example, an acquisition fails at 10:00:00.000 and starts the default cooldown until 10:00:00.100. Requests at 10:00:00.020 and 10:00:00.080 make no new storage call for that key. They consume usable local units or follow the configured storage-failure action. Their arrival does not move the deadline. At or after 10:00:00.100, the next eligible request may attempt acquisition if no earlier operation is still outstanding. A newly observed availability failure may then start a new cooldown.

Keep this state separate from confirmed quota-exhaustion caching. The cooldown says nothing about how many tokens remain or when quota will replenish. Do not report its duration as a quota retry-after value, turn it into a confirmed quota rejection, or let ALLOW override an independently established quota rejection, invalid input, or a request that exceeds the full allowance. Invalid configuration and unexpected errors do not trigger this availability cooldown.

Cooldown expiry is permission for an eligible request to try again, not a background retry or a guarantee that storage has recovered. Continue enforcing the single-in-flight rule from section 4.4.1. A caller timing out while an operation remains outstanding does not create permission for another acquisition, even if a cooldown deadline has passed. A successful acquisition clears obsolete failure cooldown state, and stale callbacks must not recreate state for an invalidated configuration.

Configure the duration with the per-domain property domibus.rateLimiter.storage.failure.cooldown.millis. Declare its 100-millisecond default in domibus-default.properties rather than a Java fallback, with normal overrides through domibus.properties and domain configuration. Store one deadline per key rather than request history, clean up expired idle state safely, and preserve the original deadline on cooldown hits. The same local coordination policy can be used with either storage strategy when a classified availability failure occurs.

```properties
#Cooldown in milliseconds before this node may acquire another lease for the same key after a storage availability failure.
#Requests do not wait for the cooldown: use valid local tokens or apply storage.failure.action.
domibus.rateLimiter.storage.failure.cooldown.millis=100
```

This property limits repeated acquisition attempts after failures, whereas domibus.rateLimiter.acquire.timeout.millis limits how long a request waits for acquisition. Neither deadline permits an overlapping acquisition while the previous operation is still outstanding.

Availability-cooldown state must remain separate from local lease and rejection-cache state. Verification criteria: cover rapid failures, no storage calls before the deadline, no extension on hits, valid local-token precedence, both configured actions, key and node isolation, acquisition after expiry, success clearing the cooldown, and an outstanding acquisition preventing overlap.

The availability cooldown and its property are not yet implemented. Outstanding acquisitions already remain tracked independently of caller timeout, preventing overlapping refills while they are pending.

#### 4.4.10 Periodically Remove Only Idle Local Runtime State

Periodically clean up local runtime state for limiter keys that are no longer in use. A key is eligible for removal only when it has no valid lease balances, active request users or waiters, local holds, outstanding acquisition, or unexpired cached rejection or availability cooldown. Expired balances and deadlines may be pruned, but expiration of one component does not prove that the whole key is idle.

For example, a key whose last lease and cached deadlines have expired and which has no active users can be removed. A key whose lease is empty but whose acquisition is still running must remain tracked, even if every waiting caller has already timed out. Likewise, a key with an unexpired cached quota rejection must retain it so cleanup does not cause unnecessary storage calls.

Coordinate cleanup atomically with lookup, local consumption, acquisition startup and completion, and callback publication. Do not remove a coordinator that another thread can still use while a new coordinator for the same key is created. That race would allow two independent acquisitions or conflicting local pools for one key and violate section 4.4.1. A delayed completion must not attach its result to a replacement or invalidated state without the normal ownership and compatibility checks.

Cleanup concerns local lease and coordination state, not quota history. It must not delete Hazelcast reservations or refund discarded units. With the local storage strategy, InMemoryRateLimiterStorage also contains reservation history inside the JVM; those accounting entries are not disposable merely because the separate local lease pool is idle. Reservation cleanup must independently obey the retention horizon in section 4.6.2.

Run cleanup periodically without scanning every limiter key on each request. Preserve normal configuration invalidation, once-only late-grant publication, and the original expiry deadlines. This cleanup policy releases idle runtime objects; it is not a capacity policy that evicts live state when memory is tight. Cleanup scheduling remains to be defined; the no-aggregate-capacity-limit policy is defined in section 4.2.7.

Periodic cleanup must be lifecycle-managed, with safe ownership checks and no interference with the request hot path. Verification criteria: cover fully idle removal, valid leases and cached decisions being retained, active waiters and holds, timed-out callers with an outstanding operation, concurrent cleanup and acquisition startup, late callbacks, and local-storage reservations surviving local-pool removal.

Periodic cleanup is not yet implemented; the current coordinator map retains entries after their leases and acquisitions finish.

#### 4.4.11 Do Not Guarantee Quota Shares Between Nodes

Do not assign a guaranteed share of a shared rule's quota to each Domibus node or introduce a distributed fairness scheduler. Storage grants acquisitions against the available allowance as it processes them. A busier node can reserve more than a quieter node, and no particular node is guaranteed to obtain tokens before another. This is not a promise of cluster-wide FIFO ordering by request arrival time.

For example, a rule allows 100 requests and the normal lease batch is ten tokens. Node A can acquire ten, consume them, and acquire further batches while capacity remains. It is not restricted to ten tokens over the window merely because maxLeasePercentage is ten percent. If A reserves all 100 before B acquires a lease, B may be rejected until reservations expire, even if B previously used none of the quota.

The lease-size caps limit normal prefetch per acquisition, not a node's cumulative allowance. Smaller batches and short leases reduce some unused reservations, but they do not establish equal shares or guarantee freedom from starvation. The single-request batch exception in section 4.4.4 still applies to a larger eligible request. Existing local leases remain usable until their original expiry; do not reclaim them from one node to serve another.

This decision concerns competition for a Hazelcast-backed shared quota. With local storage, each node enforces its own independent configured allowance; no cluster-wide allocation or fairness mechanism is implied. Local single-in-flight coordination remains required with either strategy.

Storage must preserve atomic available-quota checks without node shares or a distributed scheduler. Verification criteria: cover repeated acquisitions by one node, another node encountering the remaining allowance, and batch caps not being treated as cumulative per-node quotas.

#### 4.4.12 Stop Cancelled Requests Without Refunding Shared Reservations

Request cancellation or thread interruption stops that request's rate limiter evaluation. Do not classify it as a storage-availability failure eligible for admission through storage.failure.action=ALLOW. An acquisition-wait timeout for an otherwise active request follows section 4.4.7; cancellation means the caller must stop, regardless of the configured storage-failure action.

Release only the cancelled attempt's still-valid, configuration-compatible local holds, following section 4.4.6. Do not refund shared reservations, extend lease validity, restore consumption from earlier matching rules, or disturb other requests using the same key. Preserve interruption through the appropriate Java and Domibus error boundary rather than swallowing it and continuing evaluation.

For example, a 6 MB request holds 4 MB locally while an acquisition asks storage for another 2 MB. If the request is cancelled before consuming its full cost:

| State | Handling |
| --- | --- |
| The request awaiting admission | Stop evaluation; ALLOW cannot turn cancellation into acceptance. |
| Its held 4 MB | Release back to the local pool only if still valid and configuration-compatible. This is not a Hazelcast refund. |
| The outstanding 2 MB acquisition | Keep tracking it until actual completion; cancellation of the caller does not prove that storage did not reserve the units. |
| A valid late 2 MB grant | Publish locally at most once for other requests, retaining its original expiry and compatibility checks. |
| An expired or incompatible late grant | Discard locally without refunding its shared reservation. |

Cancellation of one waiter does not cancel the shared acquisition needed by other waiters. Keep the per-key acquisition tracked even if all callers stop waiting, so a new request cannot start a competing acquisition merely because the original caller was cancelled. A late result must not restart the cancelled request or debit it retrospectively. The late-grant policy in section 4.4.8 applies to cancellation as well as timeout.

Coordinate cancellation with the attempt's once-only completion and hold ownership. If the current rule's full-cost debit has already completed before cancellation wins, keep that completed consumption; cancellation is not a rollback operation. Otherwise, no callback may subsequently commit that cancelled attempt's holds. Cancellation alone supplies no evidence of quota exhaustion or storage unavailability and must not populate either failure cache on that basis.

This core behavior applies when cancellation or interruption is actually signalled to the rate limiter. It does not assume that every HTTP client disconnect automatically interrupts Domibus processing; transport-specific propagation remains part of the later integrations.

Cancellation handling must separate request completion from acquisition completion and use the appropriate Domibus-specific cancellation boundary while preserving interruption. Verification criteria: cover cancellation before refill, during coordination and storage waiting, races with successful consumption, multiple waiters, once-only hold release, valid and expired late grants, and both storage-failure actions.

#### 4.4.13 Keep the Domibus Interface Synchronous and Acquire Hazelcast Leases Asynchronously

Keep RateLimiterService.tryConsume synchronous: Domibus callers receive a RateLimitDecision or a Domibus-specific error, not a future or callback contract. Internally, use IMap.submitToKey for Hazelcast lease acquisition and observe its completion through the per-key coordinator. Use native asynchronous submission rather than moving blocking executeOnKey calls into a Domibus worker pool. The in-memory storage strategy can perform its local mutation directly; it does not need a background task solely to resemble Hazelcast.

The reason for asynchronous acquisition is to let Domibus stop waiting for a slow Hazelcast result when its own acquisition budget expires. Direct executeOnKey has no per-call timeout argument. Do not change shared Hazelcast invocation timeout settings to implement a per-domain limiter deadline, because those settings also affect other users of the Hazelcast instance. See the [Hazelcast IMap API](https://docs.hazelcast.org/docs/5.6.0/javadoc/com/hazelcast/map/IMap.html).

This design does not make message processing fully nonblocking: a request without sufficient local units still waits within its remaining budget. It does not inherently reduce the number of Hazelcast acquisitions or guarantee higher throughput. Token leasing keeps the normal local-consumption path free of distributed calls, and per-key coordination avoids redundant concurrent refills. ALLOW deliberately favors continued processing over enforcing the affected rule's quota during an eligible storage failure; REJECT remains the default.

The acquisition lifecycle is:

1. Consume valid local units without contacting Hazelcast when they cover the request cost.
2. Otherwise, after normal validation and cached-outcome checks, wait for the acquisition already in progress for this key on this node if waiting budget remains. Start a new acquisition only if none is in progress. All callers share the resulting local balance, not independent copies of the grant.
3. Wait for coordinated completion within the remaining evaluation budget from section 4.4.7. On timeout, release the attempt's valid holds and apply REJECT or per-rule ALLOW. Do not cancel, forget, or replace a still-pending acquisition, and do not add a blind application retry.
4. When acquisition completes, publish a confirmed, unexpired, configuration-compatible grant once, preserving its original expiry. Waiting callers recheck and atomically consume their own costs. A completed caller is never resumed or charged retrospectively.
5. Discard expired or incompatible grants locally without refunds. An exceptional acquisition completion supplies no usable grant; classify the failure under section 4.2.5 and retain any uncertain shared reservation until normal aging.

For example, an administrator explicitly chooses availability during eligible failures:

```properties
#Total acquisition-wait budget across coordination, storage waiting, and matching rules.
domibus.rateLimiter.acquire.timeout.millis=1000
#Opt in to bypassing only a rule whose storage check fails; the default remains REJECT.
domibus.rateLimiter.storage.failure.action=ALLOW
```

Assume rule A needs a lease, rule B has valid local units, and a grant for A has an original expiry of 10:00:05:

| Time | Behavior |
| --- | --- |
| 10:00:00 | Start A's asynchronous acquisition; the request thread waits for its result. |
| 10:00:01 | The waiting budget expires. Record ALLOWED_UNVERIFIED for A, evaluate B using its local units, and continue message processing if no rule rejects. A's acquisition remains tracked. |
| 10:00:10 | A's successful result finally arrives. Its original expiry has passed, so discard the grant locally without changing the completed request or refunding shared reservations. |

If the result instead arrives at 10:00:02, its still-valid units can serve later requests until 10:00:05, as in section 4.4.8. Even if all original waiters have finished, keep the acquisition tracked until actual completion so subsequent requests cannot start overlapping refills. Hazelcast execution is not cancelled by a caller's waiting timeout; changing the waiting policy does not introduce a rollback guarantee.

HazelcastRateLimiterStorage now uses native submitToKey through RateLimiterStorage.acquireLeaseAsync. DefaultRateLimiterService keeps the public call synchronous with bounded waiting and one pending operation per complete key. ConfiguredRateLimiterService continues evaluating remaining rules under ALLOW after a classified failure or timeout, sharing the same deadline. Publication and consumption recheck original lease expiry. Pooling, holds, cached denials, availability cooldown, and full configuration invalidation remain pending as identified above. Verification must cover a result delayed beyond the waiting budget, both failure actions, continuation to a later accepting or rejecting rule, once-only publication with multiple waiters, and no new acquisition while the earlier one is pending.

### 4.5 Request Cost and Payload Size

#### 4.5.1 Calculate Request Cost per Matching Rule

Select the request cost separately for each matching rule using that rule's effective costType. A REQUEST_COUNT rule consumes one unit per message/request evaluated by that rule. A PAYLOAD_SIZE rule consumes the supplied payload size in bytes. When both types apply to the same message, do not pass one common numeric cost to all rules.

For example, a message with a 2,000-byte payload matches two rules:

| Rule cost type | Cost for this message | Meaning of one unit |
| --- | --- | --- |
| REQUEST_COUNT | 1 | One message/request. |
| PAYLOAD_SIZE | 2000 | One byte of payload. |

When quota verification is available, both rules must pass for the message to be admitted. An eligible storage failure under ALLOW bypasses only the affected check, as described in section 4.1.4. Their budgets are independent and must not be added together or treated as interchangeable units. Normal evaluation order and the no-rollback policy in section 4.1.3 still apply: a rule that passes consumes its own calculated cost even if a later rule rejects.

ConfiguredRateLimiterService should select the cost before invoking RateLimiterService for each ResolvedRateLimitRule. The core limiter and its local or Hazelcast storage continue to receive a numeric unit cost; they do not inspect message payloads or perform transport-specific size measurement. Submission, sending, and receiving integration points will supply the required size information when those integrations are implemented. The exact request-context API remains an implementation detail.

For PAYLOAD_SIZE rules, the configured limit, lease sizes in units, local remaining units, and shared reservations are all expressed in bytes. For REQUEST_COUNT rules, they are expressed in request counts. Byte-based rules therefore need suitable lease-size settings: a maxLeaseUnits value of 20 means 20 bytes, not 20 messages, for a PAYLOAD_SIZE rule. Per-rule lease sizing must be reviewed for the expected payload sizes so that leasing remains effective. The single-request exception to normal batch limits is defined in section 4.4.4.

Variable byte costs use the cost-aware rejection cache in section 4.4.3 rather than an unconditional per-key denial: a rejection for a large payload does not establish that a smaller payload cannot fit. The receiving metric for AS4 attachment payloads is defined in section 4.5.2, absence of attachments versus unavailable size is covered in section 4.5.3, and requests exceeding the entire allowance are covered in section 4.5.4. Measurement for other integration points remains a separate decision.

ConfiguredRateLimiterService must select request cost per rule, not apply one shared numeric cost to all matching rules. Verification criteria: cover a message matching both cost types, request-count rules always costing one, exact byte charging for payload-size rules, and consistent behavior with both storage strategies.

#### 4.5.2 Count Received Attachment Bytes Before AS4 Decompression

For incoming AS4 UserMessages, calculate PAYLOAD_SIZE as the sum of the payload attachment content sizes after AS4 decryption and MIME transfer decoding, but before AS4 decompression. A compressed attachment is charged for its compressed byte count, including its gzip framing, rather than for the size of its expanded business content. An uncompressed attachment is charged for its uncompressed content byte count because that is how its payload content was received.

Exclude the SOAP envelope, MIME headers and boundaries, MIME transfer-encoding overhead, HTTP/transport framing, and encryption overhead. This metric is received payload content size, not the complete HTTP message size or literal encrypted wire size. HTTP Content-Length is therefore not an appropriate substitute.

For example, if a message contains one attachment compressed from 10 MB to 1 MB and another uncompressed attachment of 2 MB, its PAYLOAD_SIZE cost is 3 MB expressed in bytes, not 12 MB. Compression changes the charge under this policy. The byte quota does not independently cap the amount of data produced by decompression; that remains a separate resource-protection concern.

Receiving integration must distinguish attachment content from persisted payload size. UserMessagePayloadServiceImpl.findPayloadInAttachment assigns the received attachment DataHandler to PartInfo; that assignment alone does not supply a measured received byte count. PayloadPersistenceImpl.saveIncomingFile wraps compressed input in GZIPInputStream, and saveIncomingPayload stores the resulting uncompressed copy count in PartInfo.length. Do not reuse or change PartInfo.length for the received-byte metric, and do not infer the received size from persisted file/BLOB sizes because recompression and storage encryption can change those sizes.

Capture the count as separate receiving metadata, for example receivedPayloadBytes, and supply it to the configured rate limiter as described in section 4.5.1. Prefer counting during an existing attachment receive/cache read at the correct post-decryption, pre-decompression stage, avoiding an additional full read solely to measure payload size. SOAPMessageBuilderInterceptor caches AttachmentDataSource attachments; the receiving integration must retain the measured lengths as application metadata, including for attachments already cached or replaced during security processing. The planned receive-path extension requires more than an attachment size-getter call.

The intended enforcement point is after the complete attachment counts are known but before AS4 decompression and persistence work. Measuring during persistence is possible but too late for that purpose. Exact totals require the attachment bytes to have been read, so this policy cannot prevent the network and any earlier security/cache processing costs already incurred for that message. Count each payload once, not every subsequent read of the same stream.

This decision covers receiving AS4 attachment payloads. Absence of attachments versus unavailable size is covered in section 4.5.3. Inline SOAP-body payloads, split-and-join accounting, and submission and sending measurement need separate decisions. In particular, the existing SOAP-body handling reserializes a DOM node, so its DataHandler length is not automatically the original received byte count.

The receiving pipeline must retain the separate byte counts. Verification criteria: cover compressed and uncompressed attachments, multiple payloads, encrypted messages, already-cached attachments, and repeated stream reads. Verify that the quota excludes packaging/encryption overhead, counts before AS4 decompression, and leaves PartInfo.length semantics unchanged. Runtime validation of this receiving integration remains pending.

#### 4.5.3 Distinguish Absent Attachments from Unavailable Payload Size

A PAYLOAD_SIZE rule must not reject an AS4 message solely because the message has no payload attachments. Confirmed absence of attachments means a known byte cost of zero for the attachment-based metric in section 4.5.2. If payload attachments are present but their complete size is unavailable at the rate-limit check, reject with a clear Domibus-specific error instead of silently skipping the rule or inventing a byte count.

| Payload attachment state | PAYLOAD_SIZE behavior |
| --- | --- |
| Confirmed no payload attachments | Zero cost; consume no byte quota and do not reject on this rule. |
| Attachments present and every size is known | Use the sum of their measured byte counts. A known zero total is distinct from an unknown total. |
| Attachments present but at least one size is unknown | Reject with a Domibus-specific error identifying the unavailable payload size. |

Receiving metadata must explicitly distinguish confirmed absence, known sizes, and unavailable sizes. Missing metadata or a failed measurement must not be interpreted as an empty attachment list or a zero-byte message. Do not charge only the known subset of attachments when another attachment's size is unavailable. Normal AS4 validation still applies; this policy does not make a malformed message or a missing required attachment valid.

Treat a known zero-byte cost as a no-consumption outcome for the PAYLOAD_SIZE rule, without acquiring a lease or consulting storage for that rule. Exhausted byte quota or unavailable rate-limiter storage must not turn this zero-cost evaluation into a rejection. Other applicable rules still run in their normal order: in particular, REQUEST_COUNT still charges one unit and may reject the same message. This is not unconditional admission of payload-free messages.

Unavailable size for an attached payload is missing required input, not temporary quota exhaustion or a storage failure. Report it distinctly and do not cache it as a quota rejection. The storage-failure action in section 4.2.4 must not bypass this error.

The receiving request context must represent attachment presence and size availability separately. Handle zero-cost payload-rule evaluations before the positive-cost leasing path in DefaultRateLimiterService; do not pass zero to a path requiring requestCost > 0 or substitute one token. Verification criteria: cover absent attachments, known sizes, a known zero total, a mix of known and unknown attachment sizes, missing metadata, concurrent request-count rules, exhausted byte quota, and unavailable storage.

#### 4.5.4 Reject Requests Exceeding the Full Allowance When a New Lease Is Needed

If a request needs a new lease and its cost exceeds the rule's entire configured allowance, return a distinct rejection indicating that the payload exceeds the configured allowance. This is not temporary quota exhaustion: even an empty reservation window cannot provide enough units. Do not call local or Hazelcast storage to acquire a lease that cannot fit under the active configuration.

For example, a PAYLOAD_SIZE rule allows 10 MB per five minutes, but the message costs 12 MB according to section 4.5.2. Without enough usable existing local units to cover that cost, reject the message without a retry-after value. Waiting for current reservations to expire cannot make a 12 MB request fit a 10 MB allowance. The request can become eligible only if its cost or the applicable configuration changes.

Preserve the existing-lease policy in section 4.3.2: check whether valid local leases can together cover the full cost before applying this new-lease rejection. Tokens granted under an earlier, higher limit remain usable until their original expiry. This decision must not introduce an unconditional maximum-message-size check that revokes those leases after a limit reduction.

Distinguish a cost greater than the full limit from a cost that fits the limit but exceeds the currently available capacity. The latter continues to use normal temporary quota rejection and retry-after handling. A cost exactly equal to the limit is eligible when sufficient capacity is available; do not reject it solely on its size.

Return the rule identity, request cost, and configured allowance so the caller can explain the rejection. Represent the absence of a retry-after explicitly; do not present it as zero seconds until an immediate retry or invent a wait duration. The condition is non-retryable under unchanged cost and configuration, not a permanently invalid AS4 message. Transport-specific error mapping remains part of the later integrations.

Do not use this result to block smaller requests for the same key through a key-wide temporary rejection cache. It is a confirmed limit decision, not a storage failure, so storage.failure.action=ALLOW must not override it. Normal rule order and earlier token consumption remain unchanged under section 4.1.3.

The pre-acquisition full-allowance check must follow the local-lease attempt. Use RateLimitDecision's COST_EXCEEDS_LIMIT outcome with an absent retryAfterMillis to distinguish this rejection from a temporary capacity shortage. Verification criteria: cover costs above and equal to the limit, absence of storage calls for impossible acquisitions, smaller subsequent requests, temporary capacity shortages, and valid leases granted before a limit reduction.

### 4.6 Reservation Accounting and Retention

#### 4.6.1 Retain Reservations Through Lease Expiry Plus the Window

Count every granted unit as reserved immediately and keep it counted until at least its original lease expiry plus the configured window duration. Bucket aggregation may conservatively keep units longer, but never release them earlier. This covers requests that consume tokens near the end of their lease rather than at the time the lease was granted. Apply the same retention with local and Hazelcast storage.

Reservation-time buckets alone do not provide this protection. For example, take a limit of 100 requests per 60 seconds, five-second buckets, and a five-second lease:

| Time in seconds | Counterexample if reservations were retained for the window alone |
| --- | --- |
| 4 | A node reserves 20 units in the bucket covering seconds 0 through 5, consumes one, and keeps 19 until the lease expires at second 9. |
| 8 | The node consumes the remaining 19 units locally. |
| 65 | With window-only retention, the original bucket no longer counts, allowing another 100 units to be reserved and consumed. |

The requests at seconds 8 and 65 total 119 within a 60-second interval. The original immediate consumption at second 4 is not needed for that counterexample. The issue is delayed local consumption, not a ring-buffer collision or a Hazelcast write race.

Under this policy, the original 20 units must count until at least second 69, calculated as lease expiry 9 plus window 60. At second 65, at most 80 new units are available if there is no other usage. Releasing the original reservation at second 69, or at a later conservative bucket boundary, cannot expose quota while a permitted consumption from that lease remains in the preceding 60-second window.

This deliberately retains some quota longer than necessary when tokens were consumed early or not consumed at all. That utilization cost is accepted in exchange for avoiding this timing overshoot without storing per-request timestamps, updating Hazelcast per request, or returning unused leases. Preserve aggregate bucket accounting using the fixed extra-bucket allowance specified in section 4.6.2.

Apply the longer horizon consistently to counting active reservations, ring-buffer sizing and slot reuse, retry-after calculations, rejection-cache deadlines, and entry cleanup. Merely keeping the map entry alive longer is insufficient if its bucket counters stop contributing too soon. Every counted bucket must remain representable until its obligations expire. Lowering the configured lease TTL must not shorten the retention owed to leases already granted with a longer original lifetime.

The existing policies for complete cluster restarts, structural configuration changes, mixed configurations, numeric limit reductions, and admission under storage.failure.action=ALLOW remain unchanged. Earlier rule consumption retained after a later rejection remains charged as required in section 4.1.3.

Reservation accounting and retry calculations must use the same lease-aware horizon, and storage expiration must be validated against it. Chapters 7 and 9 describe this accounting model. Verification criteria: cover late consumption, boundary buckets, ring wraparound, partial leases, unused grants, and TTL reductions.

#### 4.6.2 Use a Fixed Extra Bucket for the Accounting Horizon

Implement the lease-aware retention in section 4.6.1 by extending the accounting horizon by one bucket duration. The effective lifetime of every lease is already capped at bucketMillis, so one extra bucket provides a fixed allowance for delayed consumption. Do not add shared per-lease IDs or per-bucket lease-expiry metadata for this purpose.

```text
effectiveLeaseMillis = min(bucketMillis, leaseTtlMillis)
accountingHorizonMillis = windowMillis + bucketMillis
bucketCount = ceil(accountingHorizonMillis / bucketMillis) + 1
accountingMillis = max(nowMillis, lastUpdatedMillis)
currentEpoch = floor(accountingMillis / bucketMillis)
oldestAllowedEpoch = floor((accountingMillis - accountingHorizonMillis) / bucketMillis)
```

Count the reserved units in epochs from oldestAllowedEpoch through currentEpoch, inclusive. The extra slot in bucketCount protects the boundary bucket from premature ring-buffer reuse. The configured rate-limit window does not change; the reservation-counting horizon includes a separate allowance for leasing.

Caller timestamps can arrive out of order when concurrent requests reach storage, or differ between nodes. Use the latest reservation's accounting timestamp as a lower bound for counting, new reservations, and retry scanning. A successful reservation records this nondecreasing accountingMillis in lastUpdatedMillis; a rejection adds no reservation. This keeps already-recorded later buckets visible and prevents an older command from overwriting a newer ring slot. Backdated grants can consequently be retained longer, but their lease expiry still starts at the original command timestamp and is never extended by this adjustment.

For example, a one-unit allowance reserved at timestamp 5000 must reject a subsequent acquisition timestamped 4999, even though it lies in the preceding five-second bucket. With a 60-second window, that reservation releases at 75000, so the older caller receives a retry delay of 70001 milliseconds. Compute retry delay relative to the original caller timestamp by adding accountingMillis - nowMillis to the release delay calculated at accountingMillis, using overflow-safe arithmetic. This ordering guard does not provide a synchronized cluster clock or protection against arbitrary forward clock jumps.

A bucket stops contributing when the accounting timestamp reaches its end plus the accounting horizon:

```text
bucketEndMillis = (bucketEpoch + 1) * bucketMillis
reservationReleaseMillis = bucketEndMillis + accountingHorizonMillis
```

For a 60-second window and five-second buckets, the horizon is 65 seconds and the ring contains 14 slots instead of 13. A lease reserved at second 4 can expire at second 9. Its bucket ends at second 5 and stops counting at second 70: 5 + 65. This safely covers the required retention through second 69: lease expiry 9 + window 60. The extra second in this example comes from retaining the bucket as a whole.

The safety argument is that a reservation is made before its bucket ends and its lease lasts no longer than one bucket. Consequently, lease expiry plus the window cannot exceed bucket end plus bucket duration plus window. Retaining the full bucket to that latter boundary covers all of its grants without knowing their individual consumption times.

This can keep capacity reserved longer than necessary, particularly for leases shorter than bucketMillis or tokens consumed immediately. That conservative utilization cost is accepted. Continue using bucketMillis for the allowance when leaseTtlMillis is reduced, so older leases retain their original protection. A bucket-duration or window change remains a structural change under section 4.3.3; do not reinterpret old slots using new dimensions.

Use this horizon in reservation sums, slot cleanup, and retry calculations, and make map TTL and max-idle expiration cover the full rounded retention. Releasing a bucket may make some capacity available, not necessarily enough for a particular request or still available after another node acquires it. This decision introduces no per-request shared writes and applies equally to local storage.

RateLimiterClusterState and acquisition/retry logic apply the same horizon, using overflow-safe boundary arithmetic with Domibus-specific validation errors. Chapters 7 and 9 use this horizon for their formulas and command description. Verification criteria: cover exact and non-divisible windows, the second-4/second-70 example, ring wraparound, early and late consumption, short leases, and TTL reductions.

#### 4.6.3 Bound the Number of Buckets per Accounting State

Impose a configurable maximum bucket count with a default of 10,000 buckets per RateLimiterClusterState. Validate the effective count before allocating the epoch and reservation arrays, using the lease-aware formula in section 4.6.2:

```text
accountingHorizonMillis = windowMillis + bucketMillis
bucketCount = ceil(accountingHorizonMillis / bucketMillis) + 1
require bucketCount <= configuredMaximumBucketCount
```

Use overflow-safe arithmetic and report an invalid or excessive count through a Domibus-specific configuration error. Do not rely on allocation failure, silently truncate the ring, or automatically increase the bucket duration: those alternatives either arrive too late or change the configured accounting behavior. Apply validation during candidate configuration construction and defensively before state allocation, for both local and Hazelcast storage. An invalid live replacement follows the last-valid-configuration policy in section 4.3.6.

For example, a five-minute window with five-second buckets needs 62 slots and is comfortably below the default. A 24-hour window with one-millisecond buckets needs 86,400,002 slots and must be rejected under the default maximum. Its two long arrays alone would require about 1.38 GB before object and serialization overhead. At 10,000 slots, the two arrays contain 160,000 bytes, approximately 156 KiB, before overhead.

This bounds one accounting state, not the total number of keys or total memory consumption. Shared backup copies, serialization buffers, local lease pools, coordinators, and multiple active rules or domains require additional memory. A maximum of 10,000 slots is a safety ceiling, not a recommended bucket count for every rule; normal configurations should use materially fewer slots when sufficient.

Configure the ceiling with the per-domain property domibus.rateLimiter.max.buckets, applying the same maximum to every rule in that domain without per-rule overrides. Declare its positive default in domibus-default.properties and use normal domibus.properties and domain overrides, not a Java fallback:

```properties
#Maximum number of aggregation buckets per rate limiter accounting state, for every rule in this domain.
#Bounds one state's arrays, not total cache memory; individual rules cannot override this ceiling.
domibus.rateLimiter.max.buckets=10000
```

The bound must not cause active reservations to be evicted or quota history to be reset. Validate each rule against the effective domain ceiling. An invalid live edit, including a ceiling reduction that makes the replacement configuration invalid, retains the last valid configuration under section 4.3.6. Section 4.2.7 separately specifies that there is no aggregate key-count or cache-memory ceiling; that decision leaves this per-state bucket limit unchanged.

RateLimitConfiguration validates maxBuckets, the lease-aware horizon, and the precomputed ring count. State allocation must use a validated count within the configured ceiling; an Integer.MAX_VALUE check alone is not a practical allocation bound. Verification criteria: cover the exact maximum, one slot over, non-divisible windows, extreme long values, both storage strategies, and preservation of the last valid configuration.

#### 4.6.4 Calculate Retry Delay for the Denied Minimum Grant

Calculate a temporary quota rejection's retry delay from the earliest bucket-release boundary at which cumulative expiration could make enough capacity available for the denied minimumUnits. Do not return only the first occupied bucket's expiration when it would release too few units. Use the minimum additional units required by the request, not the larger desired prefetch batch.

For example, a rule allows 10 MB, its active shared reservations total 9 MB, and a request with no usable local tokens needs a 5 MB grant. Two MB of reservations expire after two seconds and another two MB after four seconds. Assuming no other acquisitions or configuration changes:

| Time | Reservations still counted | Available capacity | Can storage grant the required 5 MB? |
| --- | --- | --- | --- |
| Now | 9 MB | 1 MB | No. |
| After two seconds | 7 MB | 3 MB | No. |
| After four seconds | 5 MB | 5 MB | Yes. |

Return four seconds, not two. These times refer to shared reservation release under the lease-aware horizon in section 4.6.2, not expiration of a node's local lease. If the normal prefetch batch is 8 MB, the retry calculation still targets the required 5 MB: a partial batch large enough to cover the request is sufficient.

Inspect the existing active buckets in release-time order and accumulate their expiring reservations until the remaining reservation sum leaves at least minimumUnits below the configured limit. Include any reservations exceeding a recently reduced limit; treating current availability as zero must not hide that excess from the calculation. Use the same accounting timestamp, overflow-safe arithmetic, and bucket-release boundaries as normal reservation counting. No per-request timestamps, additional shared data, or separate Hazelcast calls are required.

Reject the current request immediately rather than waiting for that boundary. The retry delay informs callers and the local rejection-cache deadline under sections 4.4.2 and 4.4.3. Repeated cache hits report the remaining delay without extending it, and smaller costs or storage shortfalls still require the existing cost-aware checks.

This is an estimate for the denied minimum grant, not a reservation of future capacity or a promise that a later request will succeed. Other nodes can acquire the released capacity first. Local lease contributions can expire, changing the units needed on retry, and configuration changes require reevaluation and cache invalidation. Recheck the request normally at retry time. Requests exceeding the full allowance when a new lease is needed receive the no-retry outcome in section 4.5.4 instead.

RateLimiterClusterState.calculateRetryAfterMillis must use the configured limit and denied minimumUnits and accumulate bucket releases under the lease-aware horizon. Verification criteria: cover the example, a prefetch batch larger than the required grant, limits reduced below existing reservations, exact boundaries, local-balance expiry, and cost-aware rejection-cache reuse.

### 4.7 Operational Visibility

#### 4.7.1 Metrics per server and rolling windows

Use the existing Dropwizard registry to collect metrics in memory on each Domibus server. For each domain and direction (`submission`, `sending`, `receiving`), always record overall metrics and register metrics for each observed combination of configured tracking fields, such as party, service and action. Expose them through the existing authenticated monitoring interface with appropriate access controls. An external monitoring platform can retain the samples it collects. Metric updates do not require a Hazelcast write.

Record request and rejection totals since server startup, counts over the configured rolling window, current usage, remaining quota and the time spent checking limits. A window such as `15min` always covers the preceding 15 minutes; it does not reset on quarter-hour boundaries. Support minutes, hours and days (for example, `15min`, `3h`, `1d`), with a default per direction and overrides per composite key.

Count overall message outcomes independently of individual rule checks: a message may pass rule A and be rejected by B. Distinguish verified admission, quota rejection, admission without verified quota under `ALLOW`, storage failures and timeouts. Use only configured dimensions and finite outcome categories for metric names; exclude message IDs and payload contents.

**Restart behavior:** Domibus does not checkpoint metrics to the database or restore them on startup. A restarted server counts only new observations, including for threshold alerts based on those counts. Identify the rolling window as incomplete until a full window has elapsed. For example, two minutes after restart, a 15-minute count covers only those two minutes. Other servers retain their own observations.

Resetting metrics neither resets quota nor restores tokens. With Hazelcast, surviving members can still hold reservations made before a server restarted, including unused prefetched tokens. Subtracting that server's observed requests from the configured limit does not give the remaining cluster quota. The scope and units of the remaining-quota gauge and of cluster threshold evaluation still need to be defined.

#### 4.7.2 Threshold alerts and diagnostic logging

Support a default alert threshold per direction (0–100%) and an override per composite key. For a single-server rule allowing 20 requests in five minutes, a 70% threshold is reached at 14 requests in that quota window. Use the existing Domibus alert system for log or email delivery. When an alert becomes eligible again and whether several servers may alert for the same key remain open decisions.

Keep routine quota rejections at debug level. Rate-limit warnings for storage failures and unverified admissions while continuing to count each outcome. Diagnostic warning suppression is separate from the configured quota threshold.

Verification criteria: check overall and per-key counts, mixed rule outcomes, rolling-window expiry, and that a restart leaves a partial observation window without changing enforcement on surviving cluster members. Check threshold overrides, log/email delivery, protected metric access and that repeated warnings do not suppress counts.

## 5. Hazelcast Storage Key

Use a readable string, not a hash. The complete accounting key is produced by `RateLimitKey.toStorageKey(RateLimitConfiguration)` and is used by both Hazelcast and local storage:

```text
tenant=<domain>;type=rateLimiter;direction=<direction>;<dimension>=<value>...;rule=<ruleName>;windowMillis=<window>;bucketMillis=<bucket>;costType=<costType>
```

For the receiving rule described in chapter 15:

```text
tenant=default;type=rateLimiter;direction=receiving;partyFrom=domibus-blue;service=bdx:noprocess;action=TC1Leg1;rule=receivingPartyServiceAction;windowMillis=300000;bucketMillis=5000;costType=REQUEST_COUNT
```

A global rule uses `global=true` instead of matching dimensions:

```text
tenant=default;type=rateLimiter;direction=receiving;global=true;rule=receivingGlobal;windowMillis=300000;bucketMillis=5000;costType=REQUEST_COUNT
```

The parts have distinct responsibilities:

| Part | Purpose |
| --- | --- |
| tenant | Isolates the Domibus domain. |
| direction | Separates submission, sending, and receiving accounting. |
| Dimensions | Identify the traffic combination matched by the specific rule. |
| rule | Separates named rules, even when their dimensions are identical. |
| windowMillis, bucketMillis, costType | Separate incompatible time layouts and accounting units. |

The numeric limit and priority are deliberately absent. Changing only the limit or priority must continue using the same reservation history; priority-only changes must also preserve valid leases. Lease sizing, lease TTL, description, and enabled state are also excluded; changing these settings must not create fresh shared quota.

The no-argument `toStorageKey()` produces only the base key. Storage must use the overload with the configuration so the rule and accounting fields are present. No `configHash` is needed in the key or state.

Key construction trims values and escapes `%`, `;`, and `=` as `%25`, `%3B`, and `%3D`. Colons remain readable, for example `bdx:noprocess`. This is reversible separator encoding, not hashing.

The current builder preserves dimension insertion order. Canonical ordering of equivalent match expressions remains required so merely reordering attributes cannot change accounting identity. Also, readable structural fields alone do not implement fresh accounting when settings change from A to B and later back to A; the activation lifecycle must handle that requirement from section 4.3.3. These pending behaviors must not be inferred from the key format alone.

## 6. Cluster State Value

The stored value contains aggregate reservations, not request timestamps or individual lease records. Its fields are:

```java
class RateLimiterClusterState implements Serializable {
    long windowMillis;
    long bucketMillis;
    long[] bucketEpochs;
    long[] reservedUnits;
    long lastUpdatedMillis;
}
```

| Field | Meaning |
| --- | --- |
| windowMillis | Configured rate-limit window, for example 300000 for five minutes. |
| bucketMillis | Aggregation duration, for example 5000. It also bounds the effective local lease lifetime. |
| bucketEpochs | Time labels for reusable ring-buffer slots. Initially each slot has the unused marker Long.MIN_VALUE. |
| reservedUnits | Parallel array of reserved request units or bytes. Includes every granted unit, whether consumed locally or left unused. |
| lastUpdatedMillis | Nondecreasing accounting timestamp of the latest reservation. Bounds accounting from below when a caller timestamp is older and prevents backwards ring-slot reuse. It is not a per-request activity log. |

For five-minute windows and five-second buckets, each array contains 62 slots, calculated in chapter 7. There is one such state per complete storage key. With Hazelcast storage it lives in the distributed map, with configured backup replication. Nodes separately hold their remaining lease balances; they do not maintain an authoritative private copy of the shared ring. With local storage, the same state class lives in the node's in-memory storage map.

The numeric limit is supplied by the acquisition configuration, not persisted as a state field. Priority is neither an acquisition-configuration field nor a state field; it belongs only to RateLimiterRule and changes evaluation order without resetting this history. `matches(configuration)` validates the window, bucket duration, and array layout. It does not compare a configuration hash or reset history for a numeric-limit change. The complete storage key separates rule identities and cost types.

## 7. Buckets, Epochs, and Ring Buffer

A bucket aggregates reservations made during one time interval. With five-second buckets and times measured from a bucket boundary, seconds 10 through just before 15 share one bucket; second 15 starts the next one.

```java
long accountingMillis = Math.max(nowMillis, lastUpdatedMillis);
long bucketEpoch = Math.floorDiv(accountingMillis, bucketMillis);
int slot = (int) Math.floorMod(bucketEpoch, (long) bucketCount);
```

Integer division labels the time interval; modulo maps that label to a fixed array position. With five-second buckets:

| nowMillis | bucketEpoch | Interval represented |
| --- | --- | --- |
| 12000 | 2 | [10000, 15000) milliseconds |
| 14999 | 2 | [10000, 15000) milliseconds |
| 15000 | 3 | [15000, 20000) milliseconds |
| 322000 | 64 | [320000, 325000) milliseconds |

Epochs are used at runtime both to select slots and to decide whether their values still count. A ring buffer reuses positions but does not automatically erase them when time passes. Before recording a reservation:

```java
if (state.bucketEpochs[slot] != bucketEpoch) {
    state.bucketEpochs[slot] = bucketEpoch;
    state.reservedUnits[slot] = 0;
}
state.reservedUnits[slot] += grantedUnits;
```

Until a slot is reused, it may retain an old epoch and amount. Such stale amounts are ignored by the counting bounds; their mere presence in the array does not consume quota.

### 7.1 Lease-Aware Horizon and Ring Capacity

The ring must retain reservations long enough to cover delayed local consumption as well as the configured sliding window. Use the same formula as sections 4.6.1 and 4.6.2:

```text
H = windowMillis + bucketMillis
bucketCount = ceil(H / bucketMillis) + 1
```

The extra bucket in `H` covers the permitted lease lifetime. The final `+1` in the count serves a different purpose: it lets the ring hold both the oldest boundary bucket and the current bucket without overwriting a still-counted slot.

Compute ceiling division using quotient and remainder after validating positive durations and an overflow-safe horizon:

```java
long horizonBuckets = H / bucketMillis;
if (H % bucketMillis != 0) {
    horizonBuckets++;
}
// Check before adding the boundary slot, which could otherwise overflow.
if (horizonBuckets >= Integer.MAX_VALUE) {
    throw new DomibusRateLimitException("Bucket count exceeds array capacity");
}
int count = (int) horizonBuckets + 1;
if (count > maxBuckets) {
    throw new DomibusRateLimitException("Bucket count exceeds domain maxBuckets");
}
```

`RateLimitConfiguration` precomputes and validates this count, and `RateLimiterClusterState` uses the validated array size. The configuration must reject invalid or excessive values with a Domibus-specific exception.

| Window | Bucket | Accounting horizon H | Ring slots |
| --- | --- | --- | --- |
| 60 seconds | 5 seconds | 65 seconds | 14 |
| 300 seconds | 5 seconds | 305 seconds | 62 |
| 300 seconds | 10 seconds | 310 seconds | 32 |
| 305 seconds | 10 seconds | 315 seconds | 33 |

Ceiling division matters in the last example: 31 whole buckets cover only 310 of the required 315 seconds; ceiling gives 32, then the boundary slot gives 33.

For a 60-second window with five-second buckets, at second 70 the counted epochs are 1 through 14 inclusive. With only 13 slots, epochs 1 and 14 would both map to slot 1, losing still-relevant history. With 14 slots they occupy different positions. At second 75, epoch 1 has expired and its slot can safely be reused by epoch 15.

### 7.2 Which Buckets Count Now?

Compute the oldest allowed epoch from the lease-aware horizon, not from the window alone:

```text
accountingMillis = max(nowMillis, lastUpdatedMillis)
currentEpoch = floor(accountingMillis / bucketMillis)
oldestAllowedEpoch = floor((accountingMillis - H) / bucketMillis)
reservedInWindow = sum(reservedUnits[i] where
                       oldestAllowedEpoch <= bucketEpochs[i] <= currentEpoch)
```

These are mathematical formulas; the state implementation uses overflow-safe boundary arithmetic. Both ends of the epoch interval are inclusive. Individual request times are not available, so the oldest partly overlapping bucket is counted in full. The result is a conservative reservation total, not an exact count of requests actually processed.

For a five-minute window with five-second buckets, at second 322:

```text
H = 300 + 5 = 305 seconds
currentEpoch = floor(322 / 5) = 64
oldestAllowedEpoch = floor((322 - 305) / 5) = 3
```

Epoch 3 represents reservations made in [15, 20) seconds and still counts. It leaves accounting at second 325, when `oldestAllowedEpoch` becomes 4. In general a bucket stops counting at `bucketEnd + H`. This protects tokens reserved near its end and consumed near their lease expiry without recording those individual consumption times.

The same bounds apply to reservation sums, safe slot reuse, and the cumulative retry-delay calculation in section 4.6.4. Map TTL is separate cleanup and must not remove any still-counted bucket.

## 8. Token Leasing

A lease reserves capacity in storage before requests consume it locally. Hazelcast records the complete grant immediately, so another node cannot acquire those same units.

- A valid local balance avoids a shared call for that rule.
- Reservations represent committed capacity, not a count of completed requests.
- Used and unused units remain reserved until their bucket leaves the lease-aware horizon.
- Local lease expiry removes permission to consume leftover units; it does not refund them.
- No lease-return protocol or per-request shared write is needed. Repeated acquisition commands are not made idempotent by this design.

Local storage uses the same accounting command with independent quota per node.

## 9. Pseudo-Code

The request flow describes the complete target synchronous API with asynchronous Hazelcast acquisition from section 4.4.13. Per-key coordination, bounded waiting, cancellation, and expiry-aware publication are implemented, as are the shared storage command and lease-aware bucket accounting. Pooling, holds, cached outcomes, availability cooldown, idle cleanup, and full active-configuration invalidation in this flow remain pending. The current service uses one local lease and the full request cost as the acquisition minimum.

### Request Hot Path

```text
Synchronous tryConsume for one resolved rule:
    Use the current evaluation's monotonic waiting deadline.
    Atomically consume valid local units if they cover the complete cost.
    Otherwise apply validation, confirmed rejection, and failure-cooldown checks.
    If no waiting budget remains, report an acquisition timeout without a new submission.
    Protect any valid local contribution with an attempt-owned hold.
    If this node is already acquiring tokens for this key:
        Use that existing operation; do not send another request to Hazelcast.
    Otherwise:
        Register and start one acquisition under per-key coordination.
    Wait for coordinated completion using only the remaining budget.
    On wait timeout:
        Release this attempt's still-valid holds once.
        Keep the acquisition tracked; do not cancel it or retry blindly.
        Report a Domibus-specific acquisition timeout.
    On completion:
        Recheck the published outcome, active configuration, and lease expiries.
        Atomically consume the complete cost, or follow the resulting denial/error.
        Any further waiting uses the same deadline, not a fresh budget.
    On denial, failure, or cancellation before consumption:
        Release only this attempt's still-valid, compatible holds once.

Configured rule evaluation:
    Evaluate all matching rules in their defined order, stopping at rejection.
    Catch only classified eligible failures and acquisition-wait timeouts.
    Under REJECT, stop admission with the corresponding Domibus error.
    Under ALLOW, record ALLOWED_UNVERIFIED and evaluate the next matching rule.
    Never refund a completed debit from an earlier rule.

Acquisition completion handler, independent of any one caller:
    Publish a confirmed, usable grant to the local pool at most once.
    Discard expired or incompatible grants without refunds or fabricated quota denials.
    For a confirmed denial, publish only a still-compatible quota-denial outcome.
    For an exceptional completion, classify and report the failure.
    Clear only this acquisition's pending ownership and notify waiters atomically.
    Never resume or charge an already completed request.
```

### Submit a Hazelcast Acquisition

The example below shows the implemented native asynchronous submission mechanism in RateLimiterStorage.acquireLeaseAsync. It omits the adapter's submission and completion failure classification for readability and leaves the public RateLimiterService contract synchronous.

The caller builds the complete readable `storageKey` using `key.toStorageKey(configuration)`. Storage receives that string, as it does today. The per-key coordinator invokes this helper only when it owns a new acquisition; requests that already have sufficient local units do not invoke it.

```java
CompletionStage<RateLimitLeaseResult> acquireLeaseAsync(
        String storageKey, RateLimitConfiguration configuration,
        long requestedUnits, long minimumUnits, long nowMillis) {
    mapConfiguration.validateRetention(configuration);
    return map.submitToKey(
        storageKey,
        new AcquireRateLimitLeaseEntryProcessor(
            configuration, requestedUnits, minimumUnits, nowMillis)
    );
}
```

This helper submits the owner-side reservation command and returns its completion stage; it does not itself coordinate callers, enforce their waiting budget, or install local tokens. The surrounding coordinator must:

- Register one pending acquisition per node and complete key before submission, so concurrent requests use that same operation.
- Observe completion once and publish a still-valid and compatible grant into the node's shared local balance. Clear only that acquisition's pending ownership and notify waiters atomically. Handle submission failures and exceptional completions through the classified error policy; late completion must not resume or charge a completed request.
- Bound each caller's wait by the remaining evaluation budget. A caller timeout must not cancel or exceptionally complete the shared stage, forget the pending acquisition, or permit an overlapping refill. Recheck the grant's original expiry at publication and consumption.

`RateLimiterStorage.acquireLeaseAsync` returns CompletionStage<RateLimitLeaseResult>. Hazelcast submits through `map.submitToKey`; local storage runs its atomic map mutation directly and returns a completed stage. DefaultRateLimiterService owns pending acquisition state and completion publication, while each caller owns its bounded wait. The complete target flow above still includes pending pooling, cache, and configuration-lifecycle work; the asynchronous storage contract does not supply those capabilities on its own.

### EntryProcessor and Atomic Reservation

Hazelcast locates the entry using the complete key passed to the map operation and invokes the processor on its owner. The processor delegates to the shared accounting command:

```java
public RateLimitLeaseResult process(
        Map.Entry<String, RateLimiterClusterState> entry) {
    AcquireRateLimitLeaseCommand.LeaseUpdate update =
        new AcquireRateLimitLeaseCommand(
            configuration, requestedUnits, minimumUnits, nowMillis)
            .execute(entry.getValue());
    entry.setValue(update.getState());
    return update.getResult();
}
```

`AcquireRateLimitLeaseCommand.execute` performs these steps atomically under the storage implementation's per-entry operation:

1. Create state if absent or structurally incompatible. A numeric-limit change does not invalidate compatible state.
2. Sum reservations using the lease-aware horizon at max(nowMillis, state.lastUpdatedMillis).
3. Calculate `available = configuration.getLimit() - reservedInWindow`. This may be negative after a limit reduction.
4. If `available < minimumUnits`, return a quota rejection without reserving anything. Calculate the retry delay from enough cumulative bucket releases to cover that minimum, relative to the original nowMillis.
5. Otherwise grant `min(requestedUnits, available)`, reserve the entire grant in the accounting bucket, and record the nondecreasing accounting timestamp.
6. Return the granted units, remaining unreserved capacity, and `configuration.calculateLeaseExpiryMillis(nowMillis)`, retaining the original command timestamp for lease expiry.

`requestedUnits` is the preferred batch; `minimumUnits` is the smallest useful grant. With 12 available, a preferred batch of 20, and a minimum of 5, storage grants 12. With only 4 available, it rejects and reserves nothing. Once local pooling is implemented, the minimum is the additional shortfall after protecting usable local units, not necessarily the full request cost.

The command itself does not provide synchronization. Local storage runs it inside `ConcurrentHashMap.compute`; Hazelcast runs it inside the entry processor. No read-then-write pair outside that atomic operation may replace it.

## 10. Lease Expiry

The configurable expiry calculation is:

```java
long expiresAtMillis = nowMillis
        + Math.min(configuration.getBucketMillis(),
                   configuration.getLeaseTtlMillis());
```

`leaseTtlMillis` is the administrator's maximum local lease lifetime. A lease is also capped at one bucket duration so its possible late consumption fits the accounting horizon. The expiry is exclusive: at `nowMillis >= expiresAtMillis`, leftover units cannot be consumed.

| Bucket duration | Configured lease TTL | Effective lifetime |
| --- | --- | --- |
| 5 seconds | 5 seconds | 5 seconds |
| 5 seconds | 1 minute | 5 seconds |
| 5 seconds | 1 second | 1 second |

The lifetime starts from the acquisition command's timestamp, not from the response's arrival. A delayed result does not receive a renewed lease; discard it if already expired.

If a node leases five units and uses only two before expiry, the remaining three are lost locally. All five remain reserved until their bucket's release boundary, which safely covers original lease expiry plus the window. This can temporarily under-use quota but avoids admitting another request against capacity that could have been consumed late.

## 11. Configuration Guidance

Configuration is per Domibus domain and is read through DomibusPropertyProvider. Defaults come from `domibus-default.properties`; administrators override them through the normal Domibus property mechanism, including `domibus.properties`. Do not invent separate Java fallback values.

### Shipped Configuration Properties

| Property | Default | Purpose |
| --- | --- | --- |
| domibus.rateLimiter.enabled | false | Enables rule evaluation for the domain. Transport hooks still require integration. |
| domibus.rateLimiter.storage | local | `local` gives independent quotas per node, including in a cluster; `hazelcast` shares quota across nodes. |
| domibus.rateLimiter.storage.failure.action | REJECT | `REJECT` or per-rule `ALLOW` for classified storage failures and acquisition-wait timeouts, as implemented in section 4.1.4. |
| domibus.rateLimiter.acquire.timeout.millis | 1000 | One monotonic acquisition-wait budget across coordination, storage, and matching rules. Positive integer, at most 9223372036854; section 4.4.7. |
| domibus.rateLimiter.max.buckets | 10000 | Maximum slots per accounting state, with no per-rule override. Not an aggregate memory limit. |
| domibus.rateLimiter.default.priority | 100 | Java signed-int evaluation priority inherited by rules without an override; lower first, including negative values and zero. Equal priorities use specific-before-global, then alphabetical ruleName order. |
| domibus.rateLimiter.default.costType | REQUEST_COUNT | One unit per request. `PAYLOAD_SIZE` uses bytes to limit data volume. |
| domibus.rateLimiter.default.window.millis | 300000 | Window inherited by a rule without an explicit window. |
| domibus.rateLimiter.default.bucket.millis | 5000 | Bucket duration inherited by a rule without an explicit duration. |
| domibus.rateLimiter.default.max.lease.units | 20 | Normal prefetch batch cap in the rule's units; one request needing more units can require a larger grant. |
| domibus.rateLimiter.default.max.lease.percentage | 10 | Normal prefetch batch cap as a percentage of the allowance. |
| domibus.rateLimiter.default.lease.ttl.millis | 5000 | Maximum local lease lifetime, additionally capped at the bucket duration. |
| domibus.rateLimiter.hazelcast.map.name | domibus.rateLimiter.state | Dedicated shared reservation map. |
| domibus.rateLimiter.hazelcast.map.ttlSeconds | 3600 | Entry TTL; zero disables it. Must satisfy section 14.8 for every rule sharing the map. |
| domibus.rateLimiter.hazelcast.map.maxIdleSeconds | 3600 | Idle expiration; zero disables it. Must independently satisfy section 14.8. |
| domibus.rateLimiter.hazelcast.map.backupCount | 1 | Required number of synchronous backups; not an optional durability switch. |

The rule-level overrides for the seven `default.*` properties are `domibus.rateLimiter.rule.<name>.priority`, `.costType`, `.window.millis`, `.bucket.millis`, `.max.lease.units`, `.max.lease.percentage`, and `.lease.ttl.millis`. Omitted rule-level values inherit the effective domain defaults. Priority overrides are optional and commented in shipped files, so the shared property-backed priority of 100 applies unless an administrator overrides it; do not supply a Java fallback. The supplied global rules already contain explicit window, bucket, and lease settings in the defaults file, so changing a shared default alone does not replace those explicit values. Override the corresponding global rule properties when changing them.

Each enabled rule also needs its named base property, `.enabled`, `.direction`, and positive numeric `.limit`. A specific rule requires `.match`; the three built-in global rules must omit it. There is no comma-separated rule registry or separate scope property.

Disabled rules are skipped before requiring algorithm settings; do not fabricate a direction or configuration to represent a disabled rule. This does not relax validation of enabled rules or permit an enabled domain with no enabled rules.

Shipped deployment examples in domibus.properties must remain commented out under the established Rate Limiting section, with a comment for every property and a Hazelcast cluster subsection. The defaults file must contain an active domibus.rateLimiter.default.priority=100 assignment, but its rule-specific priority examples must remain commented optional overrides. The active assignments in this document are illustrative configurations, not a requirement to enable deployment templates by default. Priority validation and ordering follow section 4.1.2, and priority-only reloads preserve quota and valid leases under section 4.3.3.

### Required Properties Pending Implementation

| Property | Required default | Purpose |
| --- | --- | --- |
| domibus.rateLimiter.storage.failure.cooldown.millis | 100 | Node-local, per-key availability cooldown; callers do not wait for it; section 4.4.9. |

The cooldown property remains part of the required design and is not yet an available tuning control. Its property metadata, default, and runtime behavior remain to be added. The acquisition timeout is already shipped and listed above.

## 12. Design Rationale

| Topic | Explanation |
| --- | --- |
| Bucket counters instead of individual timestamps | Fixed arrays bound memory per key independently of request volume. Total memory still depends on key count, replication, and local coordination state. |
| Multiple buckets | Old reservations can age out progressively instead of resetting one fixed-window counter all at once. Counting the oldest partial bucket is conservative. |
| bucketEpoch | Labels a time slice using floor division; it is used both for slot selection and for deciding whether that slot still counts. |
| Stale bucket data | Slots are reused lazily. An expired label causes its amount to be ignored, then reset when that slot is reused. |
| Lease-aware horizon | Covers the latest permitted local consumption without reporting each consumption to Hazelcast. |
| Readable complete keys | Identify domain, direction, matched values, named rule, and accounting layout directly without a separate hash lookup. |
| EntryProcessor entry access | Hazelcast supplies the entry for the submitted key. The processor receives its command fields through serialization. |
| No return of unused units | Avoids tracking and deduplicating shared returns or reconciling uncertain operations. Reservations expire naturally. |
| Async acquisition behind synchronous RateLimiterService | Enables bounded caller waiting and one owner for completion and late grants, without changing shared Hazelcast invocation settings. Callers still wait synchronously within their budget. |

## 13. EntryProcessor Allocation and Serialization

Creating a new `AcquireRateLimitLeaseEntryProcessor` is expected per lease acquisition, not per admitted request. If valid local units cover the full cost, Domibus creates no processor and makes no Hazelcast call.

The serializable command carries only these immutable inputs:

| Field | Type | Purpose |
| --- | --- | --- |
| configuration | RateLimitConfiguration | Rule ID, allowance, accounting parameters, and lease controls. No priority or configuration hash. |
| requestedUnits | long | Preferred grant size. |
| minimumUnits | long | Smallest useful grant for this acquisition. |
| nowMillis | long | Accounting timestamp used by the reservation command and original lease expiry. |

It must not carry Spring services, DomibusPropertyProvider, a Clock bean, or other runtime collaborators. RateLimitConfiguration is already serializable; a separate RateLimitConfigSnapshot type is not used.

With fully consumed five-unit grants, 100 one-unit requests for the same key need about 20 acquisitions. That estimate assumes no unused expiry, quota denial, or additional matching keys. Leasing provides the reduction; changing the object-allocation pattern does not remove network calls. Per-key acquisition coordination lets concurrent waiters share one pending operation and its grant rather than submitting overlapping refills.

## 14. Configuration Examples and Hazelcast Map Creation

### 14.1 Configuration Layers

- Domain settings select enablement, storage strategy, failure action, acquisition timeout, and the bucket ceiling.
- Named rules select direction, matching conditions, priority, allowance, cost type, window, buckets, and lease controls.
- Hazelcast map settings govern shared reservation storage, expiration, and backups. All domains sharing one map must agree on those settings.

Lease sizing and lease TTL belong to rule configuration and work with both storage strategies. A specific rule adds a constraint alongside matching global rules; it does not override or replace them.

The examples use property names understood by the configuration provider. They do not imply that submission, sending, or receiving admission hooks have already been integrated. Choose values for the expected traffic rather than treating the sample allowances as production recommendations.

### 14.2 Global Limits

These example overrides configure 200 submissions, 1000 sending attempts, and 1000 received requests per minute. The shipped global windows are five minutes; the explicit rule overrides below change them to one minute.

```properties
#Enable rate limiter evaluation for this domain.
domibus.rateLimiter.enabled=true
#Share reservation quota across Domibus nodes.
domibus.rateLimiter.storage=hazelcast
#Reject when required quota cannot be verified after an eligible storage failure.
domibus.rateLimiter.storage.failure.action=REJECT
#Default evaluation priority inherited by rules without an override; lower values run first.
domibus.rateLimiter.default.priority=100
#Count requests unless a rule supplies another cost type.
domibus.rateLimiter.default.costType=REQUEST_COUNT

#Built-in rule for C1-to-C2 backend submissions.
domibus.rateLimiter.rule.submissionGlobal=Global backend submission rate limit
#Enable this rule.
domibus.rateLimiter.rule.submissionGlobal.enabled=true
#Use the submission context.
domibus.rateLimiter.rule.submissionGlobal.direction=submission
#Optional priority override; leave commented to inherit domibus.rateLimiter.default.priority.
#domibus.rateLimiter.rule.submissionGlobal.priority=100
#Allow at most 200 request units during its window.
domibus.rateLimiter.rule.submissionGlobal.limit=200
#Override this global rule's window to one minute.
domibus.rateLimiter.rule.submissionGlobal.window.millis=60000

#Built-in rule for C2-to-C3 outgoing sending attempts.
domibus.rateLimiter.rule.sendingGlobal=Global sending rate limit
#Enable this rule.
domibus.rateLimiter.rule.sendingGlobal.enabled=true
#Dispatcher attempts belong to sending, not a separate direction.
domibus.rateLimiter.rule.sendingGlobal.direction=sending
#Optional priority override; leave commented to inherit domibus.rateLimiter.default.priority.
#domibus.rateLimiter.rule.sendingGlobal.priority=100
#Allow at most 1000 request units during its window.
domibus.rateLimiter.rule.sendingGlobal.limit=1000
#Override this global rule's window to one minute.
domibus.rateLimiter.rule.sendingGlobal.window.millis=60000

#Built-in rule for incoming AS4 requests.
domibus.rateLimiter.rule.receivingGlobal=Global receiving rate limit
#Enable this rule.
domibus.rateLimiter.rule.receivingGlobal.enabled=true
#Use the receiving context.
domibus.rateLimiter.rule.receivingGlobal.direction=receiving
#Optional priority override; leave commented to inherit domibus.rateLimiter.default.priority.
#domibus.rateLimiter.rule.receivingGlobal.priority=100
#Allow at most 1000 request units during its window.
domibus.rateLimiter.rule.receivingGlobal.limit=1000
#Override this global rule's window to one minute.
domibus.rateLimiter.rule.receivingGlobal.window.millis=60000
```

Do not add a match expression to these built-in global rules. Existing explicit bucket and lease settings continue to apply unless overridden.

### 14.3 Additional Specific Rules

Define each rule through its own base property and unique name, not a separate enumeration of rule IDs. For example:

```properties
#Specific rule for outgoing traffic to a particular party.
domibus.rateLimiter.rule.sendingParty=Sending rate limit for domibus-green
#Enable this specific rule.
domibus.rateLimiter.rule.sendingParty.enabled=true
#Evaluate only sending requests.
domibus.rateLimiter.rule.sendingParty.direction=sending
#Require an exact match on the supplied partyTo attribute.
domibus.rateLimiter.rule.sendingParty.match=[partyTo=domibus-green]
#Allow 50 request units per window.
domibus.rateLimiter.rule.sendingParty.limit=50
#Use request-count accounting regardless of the shared default.
domibus.rateLimiter.rule.sendingParty.costType=REQUEST_COUNT
#Use a five-minute window.
domibus.rateLimiter.rule.sendingParty.window.millis=300000

#Another unique rule may match a narrower combination.
domibus.rateLimiter.rule.sendingPartyService=Sending rate limit for one party and service
#Enable this specific rule too.
domibus.rateLimiter.rule.sendingPartyService.enabled=true
#Evaluate only sending requests.
domibus.rateLimiter.rule.sendingPartyService.direction=sending
#Both exact comparisons must match; the pipe means AND, not OR.
domibus.rateLimiter.rule.sendingPartyService.match=[partyTo=domibus-green|service=bdx:noprocess]
#Allow 20 request units per window.
domibus.rateLimiter.rule.sendingPartyService.limit=20
#Use request-count accounting.
domibus.rateLimiter.rule.sendingPartyService.costType=REQUEST_COUNT
#Use a five-minute window.
domibus.rateLimiter.rule.sendingPartyService.window.millis=300000
```

A sending request matching both examples is checked against both and the enabled sendingGlobal rule. With no priority overrides, all inherit 100: sendingParty precedes sendingPartyService alphabetically despite its higher numeric limit (50 versus 20), and sendingGlobal follows both because it is global. Explicit priority overrides can change that order. A confirmed rejection stops evaluation; earlier completed debits remain. A storage failure bypassed under the required ALLOW policy skips only that rule's quota verification, not the others.

### 14.4 Payload-Size Limits

```properties
#Specific receiving rule limiting attachment data volume.
domibus.rateLimiter.rule.receivingPartyPayload=Receiving byte quota for domibus-blue
#Enable this rule.
domibus.rateLimiter.rule.receivingPartyPayload.enabled=true
#Evaluate only receiving requests.
domibus.rateLimiter.rule.receivingPartyPayload.direction=receiving
#Require this partyFrom value.
domibus.rateLimiter.rule.receivingPartyPayload.match=[partyFrom=domibus-blue]
#Account in bytes, not requests or kilobytes.
domibus.rateLimiter.rule.receivingPartyPayload.costType=PAYLOAD_SIZE
#Allow 250000000 bytes, which is 250 decimal MB.
domibus.rateLimiter.rule.receivingPartyPayload.limit=250000000
#Apply the byte allowance over five minutes.
domibus.rateLimiter.rule.receivingPartyPayload.window.millis=300000
#Prefetch at most 10000000 bytes normally; a larger request can need a larger grant.
domibus.rateLimiter.rule.receivingPartyPayload.max.lease.units=10000000
```

Receiving integration must supply the complete attachment byte count at the point defined in section 4.5.2, before AS4 decompression. Confirmed absence of attachments costs zero; attached payloads with unavailable size cause an input error. These measurement and zero-cost integration behaviors remain pending. A separate REQUEST_COUNT rule still charges one unit for the same message.

### 14.5 Token Leasing Properties

These shared defaults can be overridden individually on a named rule:

```properties
#Normal prefetch cap, expressed in the rule's units.
domibus.rateLimiter.default.max.lease.units=20
#Normal prefetch cap as a percentage of the rule's allowance.
domibus.rateLimiter.default.max.lease.percentage=10
#Maximum local lease lifetime; also capped by bucket duration.
domibus.rateLimiter.default.lease.ttl.millis=5000
```

For a positive additional requirement, the sizing calculation is:

```text
percentageUnits = max(1, floor(limit * maxLeasePercentage / 100))
normalBatch = min(maxLeaseUnits, percentageUnits)
requestedUnits = max(additionalUnitsNeeded, normalBatch)
```

The implementation uses overflow-safe percentage arithmetic. The normal batch limits are prefetch controls, not a maximum request size: a large single request may require more. Storage must grant at least the minimum useful amount, but may grant less than the preferred batch when available capacity is smaller.

| Allowance | maxLeaseUnits | maxLeasePercentage | Additional units needed | Preferred batch |
| --- | --- | --- | --- | --- |
| 50 | 20 | 10 | 1 | 5 |
| 1000 | 20 | 10 | 1 | 20 |
| 1000 | 50 | 5 | 1 | 50 |
| 25 | 20 | 10 | 1 | 2 |
| 1000 | 20 | 10 | 80 | 80 |

The current service passes the full request cost because it does not yet pool an insufficient local balance with a new grant. The required pooling design instead passes the protected balance's additional shortfall, as defined in section 4.4.

### 14.6 Hazelcast Map Strategy

Use one dedicated map, `domibus.rateLimiter.state` by default, and one entry per complete readable accounting key. Do not create a separate map per rule or composite value. Chapter 5 gives the complete key format.

- The map key separates domain, direction, rule, matched dimensions, and accounting layout.
- Configure one synchronous backup and no asynchronous backups.
- Disable capacity eviction and near cache. Shared decisions must use the owner-side reservation state.
- TTL and max-idle are cleanup policies, not quota-window definitions. Neither may erase reservations that still count.

One synchronous backup can preserve reservation history after a member departs while a healthy replica survives. It does not persist history across a full cluster loss; the fresh-quota policy in section 4.2.1 still applies.

### 14.7 Hazelcast Map Creation

Resolve these settings through the domain property provider:

```properties
#Use one dedicated shared map for rate limiter state.
domibus.rateLimiter.hazelcast.map.name=domibus.rateLimiter.state
#Retain entries for 3600 seconds after a write; validate against every applicable rule.
domibus.rateLimiter.hazelcast.map.ttlSeconds=3600
#Expire idle entries after 3600 seconds; validate this independently of TTL.
domibus.rateLimiter.hazelcast.map.maxIdleSeconds=3600
#Keep one synchronous backup; this setting must be 1.
domibus.rateLimiter.hazelcast.map.backupCount=1
```

Use the existing embedded Hazelcast instance and the implemented configuration provider and factory:

```java
RateLimiterHazelcastMapConfiguration settings =
    new RateLimiterHazelcastMapConfigurationProvider(domibusPropertyProvider)
        .getConfiguration(domain);

for (RateLimiterRule rule : enabledRules) {
    settings.validateRetention(rule.getConfiguration());
}

IMap<String, RateLimiterClusterState> stateMap =
    new RateLimiterHazelcastMapFactory(hazelcastInstance)
        .createRateLimiterMap(settings);
```

This shows the map-creation building blocks, not completed application lifecycle wiring. `HazelcastRateLimiterStorage` already opens its map through the same factory when constructed with the instance and settings. Do not create another Hazelcast instance for each domain, rule, or acquisition.

The factory configures a new dedicated map before opening it. For an existing map configuration, including a wildcard match, it validates synchronous backups, absence of asynchronous backups, no capacity eviction or custom eviction comparator, no near cache, and the expected expiration settings. It rejects incompatible settings with a Domibus-specific error instead of silently reconfiguring a live map.

All domains sharing the map must agree on its map settings, and retention must cover all their rules. Local storage neither creates this map nor requires Hazelcast settings.

### 14.8 TTL Guidance

Set the Hazelcast map TTL to cover the longest lease-aware reservation retention among all rules using the map. Under section 4.6.2, this includes the accounting horizon of windowMillis + bucketMillis and the conservative rounding to the reservation bucket's end. Do not size expiration using only the window or a currently shortened lease TTL. For example, with a 10-minute window and five-second buckets, retention can extend to 10 minutes and 10 seconds from the start of a reservation bucket. A 15-minute map TTL provides sufficient retention for those settings; it is not a universal default for every rule.

Apply the same retention requirement to any enabled max-idle timeout. Validate expiration settings against all rules and domains sharing the map, including bucket-boundary retention and local lease lifetime. The 3600-second values in the example are illustrative and must not be used for rules whose reservations need to be retained longer. An entry may be removed only when none of its reservations still counts toward a quota.

The implementation requires each finite setting to be at least ceil((windowMillis + 2 * bucketMillis) / 1000) + 1 seconds, allowing an extra second for Hazelcast's record timestamp precision. Thus, five-minute windows with five-second buckets require 311 seconds, and ten-minute windows with five-second buckets require 611 seconds. Zero disables the respective expiration policy. Validation runs when reading enabled Hazelcast rules and before shared acquisitions, using overflow-safe arithmetic and Domibus-specific errors. Local-only configuration does not require Hazelcast settings. Hazelcast's expiration behavior is described in [Managing Map Memory](https://docs.hazelcast.com/hazelcast/5.6/data-structures/managing-map-memory).

#### Why Two Bucket Durations?

The two allowances serve different purposes; they do not give an individual token two lease periods:

- **One bucket for leasing:** a reserved token may be consumed later, up to `min(bucketMillis, leaseTtlMillis)` after reservation. The accounting horizon is therefore `H = windowMillis + bucketMillis`.
- **One bucket for aggregation:** individual reservation timestamps are not stored, so all reservations in a bucket remain counted until `bucketEnd + H`. For a reservation at the bucket's start, reaching that end adds another full bucket duration.

For a 300-second window and 5-second buckets, with time zero at a bucket boundary and a lease TTL allowing 5 seconds:

| Time | Meaning |
| --- | --- |
| From 0s to just before 5s | Reservations belong to the same bucket. |
| Just before 10s | Tokens reserved near the bucket's end may still be consumed. |
| Just before 310s | The 300-second window after that late consumption is still covered. |
| 310s | The whole bucket stops counting, including reservations made at 0s. |

The longest retention from a reservation timestamp is consequently `5 + 5 + 300 = 310` seconds, or `windowMillis + 2 * bucketMillis`. Converting to whole seconds with ceiling division and adding the Hazelcast precision margin gives 311 seconds. Shorter leases do not reduce this conservative bound.

Deleting the map entry earlier could erase reservations still counted by the limiter and give a fresh quota prematurely. Conversely, a longer map TTL does not make expired buckets count longer: quota accounting and map-entry cleanup are separate. Both TTL and max-idle must independently satisfy the minimum or be disabled, because either policy can expire the entry.

## 15. Readable Composite Keys in Hazelcast

This example follows one specific rule from its domain properties to its shared entry. The key uses readable values with separator escaping, not a composite-value hash or a configuration hash. There is no configurable hashed-key mode.

### 15.1 Composite Rule in domibus.properties

```properties
#A specific rule has a unique name; more rules may be defined with other names.
domibus.rateLimiter.rule.receivingPartyServiceAction=Incoming AS4 quota for a party, service, and action
#Enable this rule.
domibus.rateLimiter.rule.receivingPartyServiceAction.enabled=true
#Apply only to incoming AS4 receiving requests.
domibus.rateLimiter.rule.receivingPartyServiceAction.direction=receiving
#Optional priority override: uncomment to run at 10 before a global rule inheriting 100.
#domibus.rateLimiter.rule.receivingPartyServiceAction.priority=10
#Required for a specific rule: bracketed name=value pairs separated by a pipe.
#All comparisons must match exactly; the pipe means AND. Values cannot contain a pipe.
#Attribute names refer to values supplied by the enforcement context.
domibus.rateLimiter.rule.receivingPartyServiceAction.match=[partyFrom=domibus-blue|service=bdx:noprocess|action=TC1Leg1]
#Allow 25 request units during the configured window.
domibus.rateLimiter.rule.receivingPartyServiceAction.limit=25
#Count requests, independently of the shared default cost type.
domibus.rateLimiter.rule.receivingPartyServiceAction.costType=REQUEST_COUNT
#Optional rule override: use a five-minute window.
domibus.rateLimiter.rule.receivingPartyServiceAction.window.millis=300000
#Optional rule override: aggregate reservations in five-second buckets.
domibus.rateLimiter.rule.receivingPartyServiceAction.bucket.millis=5000
#Optional rule override: normal prefetch cap of 20 units.
domibus.rateLimiter.rule.receivingPartyServiceAction.max.lease.units=20
#Optional rule override: also cap normal prefetch at 10 percent of the allowance.
domibus.rateLimiter.rule.receivingPartyServiceAction.max.lease.percentage=10
#Optional rule override: permit local consumption for at most five seconds.
domibus.rateLimiter.rule.receivingPartyServiceAction.lease.ttl.millis=5000
```

Omitting any optional override uses the corresponding effective domain default. The priority override is commented, so this rule inherits 100 unless explicitly overridden; section 15.6 enables the priority-10 override for its worked example. For this 25-unit allowance, the percentage cap makes the normal request-count batch two units, not 20. The rule does not replace the global receiving rule.

### 15.2 Parsed Rule and Runtime Key

The provider creates a RateLimiterRule with the description, enabled flag, RECEIVING direction, three match conditions, and effective priority (100 as printed, or 10 with the optional override enabled). Priority stays on RateLimiterRule; its RateLimitConfiguration contains:

| Setting | Effective value |
| --- | --- |
| ruleId | receivingPartyServiceAction |
| limit | 25 |
| windowMillis | 300000 |
| bucketMillis | 5000 |
| costType | REQUEST_COUNT |
| maxLeaseUnits | 20 |
| maxLeasePercentage | 10 |
| leaseTtlMillis | 5000 |
| maxBuckets | Effective domain ceiling, 10000 by default |
| Derived accounting horizon and slot count | 305000 milliseconds and 62 slots |

On a matching request, ResolvedRateLimitRule pairs that configuration with a RateLimitKey for the domain, receiving direction, and matched dimensions. RateLimitConfiguration itself does not contain the request key.

### 15.3 Hazelcast Map Configuration

Use the shared map selected by:

```properties
#Name of the dedicated reservation map shared by the configured rules.
domibus.rateLimiter.hazelcast.map.name=domibus.rateLimiter.state
```

The specific rule is an entry in this map, not a new map. Factory and retention requirements remain those in sections 14.7 and 14.8.

### 15.4 Complete Readable Key

For domain `default`, the current key builder with the dimensions supplied in the example's order produces:

```text
tenant=default;type=rateLimiter;direction=receiving;partyFrom=domibus-blue;service=bdx:noprocess;action=TC1Leg1;rule=receivingPartyServiceAction;windowMillis=300000;bucketMillis=5000;costType=REQUEST_COUNT
```

Always include the configuration-derived suffix by calling `key.toStorageKey(configuration)`. Otherwise two named rules with identical dimensions could address the same base entry.

Separator encoding remains human-readable: a dimension value `a;b=c%done` becomes `a%3Bb%3Dc%25done`. Trimming and the builder's fixed `UNKNOWN` placeholder for missing direct API dimension values do not make missing mandatory match-property values valid. The property provider requires nonblank name/value pairs; there is no administrator-configured UNKNOWN substitution.

Chapter 5 distinguishes the current insertion-order key generation from the required canonical ordering and structural-reactivation lifecycle.

### 15.5 Hazelcast Entry

Conceptually, the map entry contains:

```text
domibus.rateLimiter.state[
  "tenant=default;type=rateLimiter;direction=receiving;partyFrom=domibus-blue;service=bdx:noprocess;action=TC1Leg1;rule=receivingPartyServiceAction;windowMillis=300000;bucketMillis=5000;costType=REQUEST_COUNT"
] = RateLimiterClusterState {
    windowMillis = 300000;
    bucketMillis = 5000;
    bucketEpochs = [... 62 epoch labels ...];
    reservedUnits = [... 62 reservation totals ...];
    lastUpdatedMillis = ...;
}
```

The value contains no limit, priority, or configHash. The acquisition command supplies the current allowance of 25 and applies it to the retained aggregate reservations; it does not carry priority. Changing only the allowance or priority continues using this same entry.

An acquisition runs the entry processor atomically for this complete key using submitToKey and a local completion owner. Consuming an already valid local grant does not update this entry.

### 15.6 Multiple Runtime Entries

Multiple rules use the same Hazelcast map, but each rule has its own quota accounting entry. An entry is a complete storage key mapped to one RateLimiterClusterState. The buckets are arrays inside that value; they are not separate map entries.

Consider these two enabled rules in the default domain, with the optional priority-10 override in section 15.1 uncommented and the global rule inheriting the default priority of 100:

| Rule | Priority | Applies to | Quota | Buckets inside its state |
| --- | --- | --- | --- | --- |
| receivingGlobal, from section 14.2 | 100 (inherited) | All receiving messages | 1,000 requests per minute | 14 slots, each representing 5 seconds |
| receivingPartyServiceAction, from section 15.1 | 10 (explicit override) | Receiving messages with partyFrom=domibus-blue, service=bdx:noprocess, and action=TC1Leg1 | 25 requests per 5 minutes | 62 slots, each representing 5 seconds |

After both rules have acquired tokens, the map contains two independent states:

```text
domibus.rateLimiter.state
    global rule's complete key   -> RateLimiterClusterState for the global quota
    specific rule's complete key -> RateLimiterClusterState for the specific quota
```

These labels stand for the full readable keys, not literal map keys. For example, section 15.4 gives the specific rule's complete key, including the domain, direction, matched attributes, rule name, window, bucket size, and cost type.

**One Message Can Consume From Both Quotas**

When the core evaluates a receiving message with those three matching attributes, it checks the specific rule at priority 10 first and the global rule at priority 100 second. If the optional specific override remains commented, both inherit 100 and the specific rule still runs first by the tie-breaker; this is not an unconditional specific-first policy. Acceptance normally consumes one token from each rule. This is still one message: it counts toward two independent limits, which are not added together.

For this example, both rules use max.lease.units=20, max.lease.percentage=10, and lease.ttl.millis=5000. With a request cost of one, their ordinary lease sizes are:

- Specific rule: min(20, floor(25 * 10 / 100)) = 2 tokens.
- Global rule: min(20, floor(1000 * 10 / 100)) = 20 tokens.

Assume sequential requests on the same node and service instance, initially empty shared states and local leases, no other traffic, unchanged configuration, and successful acquisitions. All four requests below arrive and consume their tokens before the applicable leases expire.

| After request | Specific tokens reserved in Hazelcast | Global tokens reserved in Hazelcast | Specific tokens left locally | Global tokens left locally |
| --- | --- | --- | --- | --- |
| 1: matches both rules | 2 | 20 | 1 | 19 |
| 2: matches both rules | 2 | 20 | 0 | 18 |
| 3: matches both rules | 4 | 20 | 1 | 17 |
| 4: different party; matches only the global rule | 4 | 20 | 1 | 16 |

Here is what updates the map:

1. Request 1 acquires two separate leases: 2 tokens from the specific entry and 20 from the global entry. It consumes one token from each local lease.
2. Request 2 uses the remaining local tokens. It makes no Hazelcast acquisition and changes neither shared reservation total.
3. Request 3 finds the specific local lease empty and acquires another 2 tokens, increasing that entry's reservations from 2 to 4. The global lease still has tokens, so its shared total stays at 20 and its expiry is not extended.
4. Request 4 does not match the specific rule. It consumes only a global local token, without a Hazelcast acquisition. It does not create a new entry for the different party merely because the party value changed.

The Hazelcast numbers are reserved tokens, not processed-message counts or remaining quota. Consuming a local token does not subtract it from Hazelcast: the reservation remains until its bucket ages out. In the final row, three messages have consumed from the specific quota and four from the global quota, but Hazelcast has reserved 4 and 20 tokens respectively.

**Priority-Only Reload Preserves Quota**

After request 4, change only receivingGlobal.priority to 0 and reload successfully before any lease or reservation expires, with no concurrent requests. The global rule now runs before the priority-10 specific rule. Both complete storage keys and states remain unchanged: 4 specific and 20 global tokens are reserved, and the node still holds 1 specific and 16 global tokens with their original expiries. New-grant capacity remains 21 and 980 respectively, not fresh allowances of 25 and 1000. The next matching request can consume one token from each existing lease in the new order without a Hazelcast acquisition. Priority-only reloads must not discard those leases or reset either quota.

**Other Nodes Share the Same Entries**

Another node evaluating the same rules in the same domain uses these same two Hazelcast entries, with its own local leases. Its acquisitions add to the shared reservation totals. There is no extra shared entry per node, request, or bucket. A different complete accounting key, such as another domain or another configured specific rule, has separate accounting.

A confirmed quota rejection stops evaluation, and earlier completed debits are retained. In the original priority-10/100 order, if the specific rule accepts but the global rule rejects, the specific token is not refunded. With global priority 0 instead, if the global rule accepts and the specific rule then rejects, the global token is not refunded; repeated rejected attempts can consume global capacity needed by other traffic. Under the required ALLOW storage-failure policy, an eligible storage failure bypasses only the affected rule; evaluation must still check the other applicable rule.

## 16. Future Transport Integrations

These proposals remain outside the core implementation. Enabling limiter configuration does not install transport admission checks. Each adapter needs separately designed and tested metadata extraction, trust boundaries, outcome mapping, and retry behavior; no transport or alert properties are introduced here.

### 16.1 Admission Boundaries

| Direction | Proposed boundary and integration responsibility |
| --- | --- |
| SUBMISSION | Common C1-to-C2 backend submission boundary, shared by default and custom plugins. Supply authenticated backend identity and destination/collaboration context. Define plugin-specific rejection handling, including JMS reply/error and redelivery behavior. Submission is distinct from outgoing AS4 sending. |
| SENDING | Check the destination and collaboration details before each outgoing AS4 attempt, including retries. If quota is temporarily exhausted, throw an exception before contacting C3. The existing send failure handler counts the attempt and sets the message to `WAITING_FOR_RETRY` if eligible, or `SEND_FAILURE` otherwise. The retry worker picks up eligible messages according to the configured P-Mode retry schedule. Once the limiter grants admission, a later transport failure leaves the quota debit in place. |
| RECEIVING | At C3 once metadata needed by applicable rules is available and trusted, potentially through a CXF interceptor. Select and test the exact phase and response mapping. Earlier rejection can avoid subsequent processing, but verified security identity and complete payload measurements require prior work; not every check can precede significant resource consumption. |

### 16.2 Attribute Sources and Trust

The core accepts caller-supplied attributes; it does not extract AS4 fields or enforce direction-specific attribute whitelists. Adapters must validate and normalize inputs consistently before exact matching.

| Candidate attribute | Source or trust requirement |
| --- | --- |
| authenticatedUser | Authenticated backend identity, not raw credentials. |
| finalRecipient, originalSender | AS4 message properties. |
| partyTo, partyFrom | AS4 PartyInfo. |
| service, action | AS4 CollaborationInfo. |
| mpc | The AS4 UserMessage attribute. |
| processingType | Domibus processing context, not an AS4 XML field. |
| senderIP | Transport peer or validated trusted-proxy information. |
| x509Certificate | An agreed identifier from the verified signing certificate, not an unverified header claim. |

Neither partyTo nor finalRecipient inherently identifies a physical access point; AP-specific policies require an explicit adapter identity decision. Missing attributes must not be fabricated to satisfy matching. Payload size remains a separate cost: receiving follows section 4.5; submission and sending measurement require separate decisions.

### 16.3 Responses and Operational Extensions

Adapters must translate the outcomes and errors in section 4.1.5 without silently dropping messages or implying a predefined HTTP, JMS, or AS4 response. Where disclosure is appropriate, explain the limiting rule, units, and window while preserving the distinction between temporary exhaustion, oversized cost, and unverified admission.

All three directions use the shared metrics and threshold alerts described in section 4.7. Historical views, if needed, use data collected by an external monitoring platform.
