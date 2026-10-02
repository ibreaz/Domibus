# Domibus Resource Consumption Issue and Throttling Proposal

## Problem Statement

In Domibus, a critical issue arises when individual users send and/or receive a high volume of requests. This behavior leads to excessive resource consumption, which negatively impacts the performance and availability of the system for other users. Specifically:

- **Resource Overload**: A single user's high request volume can monopolize system resources such as CPU, memory, and network bandwidth.

- **Degraded Quality of Service (QoS)**: Other users experience slower response times, timeouts, or service unavailability due to the resource contention caused by the heavy requester.

- **System Scalability Concerns**: Without controls, the system struggles to handle peak loads efficiently, risking instability during high-traffic scenarios.

This uncontrolled resource consumption undermines the fairness and reliability of Domibus, particularly in multi-user environments where equitable access is essential.

## Proposed Solution: Throttling Mechanism

To address this issue and ensure consistent quality of service, a **throttling mechanism** must be implemented. Throttling will limit the rate at which a user can send or receive requests, preventing any single user from overwhelming the system.

The proposed throttling solution includes the following components:

- Rate Limiting

- User Identification for Rate Limiting

- User Notifications and Transparency

Rate limiting is applied at both the infrastructure and application levels, a Service Provider Interface (SPI) approach is used for flexible storage of request counts, and observability is provided through Dropwizard metrics.

### 1. Rate Limiting

- **Definition**: Restrict the number of requests a user can make within a defined time period (e.g., requests per minute).

- **Implementation Overview**:

    - Assign a maximum request quota per user with a specified time period (e.g., 50 requests per 5 minutes).

    - Assign a maximum request quota for the number of requests that Domibus acting as C2 can send to a C3.

    - Track each user's/AP request count using a sliding window.

    - Reject requests that exceed the quota, returning or logging an appropriate error message (e.g., HTTP 429 Too Many Requests).

- **Benefits**:

    - Prevents resource monopolization by high-volume users.

    - Ensures fair resource allocation across all users.

    - Protects Domibus thread pools from slow-transmitting APs.

#### Rate Limiting Approaches

Domibus can be deployed in a cluster environment, and rate limiting can be implemented at two levels: a **default rate limiter** at the reverse proxy/Web Application Firewall (WAF) and a **specific rate limiter** in the Domibus application for fine-grained control based on individual AS4 message metadata keys.

Rate limiting is applied at system boundaries to ensure early enforcement. Request counts are stored using an SPI approach, with observability provided through Dropwizard metrics.

##### Default Rate Limiting at Reverse Proxy/WAF

- **Description**: A generic rate limiter is implemented at the reverse proxy (e.g., NGINX) or WAF to enforce broad request limits for all incoming traffic to Domibus.

- **Implementation**:

    - Configure the reverse proxy/WAF to limit requests based on coarse-grained criteria, such as client IP address and API endpoint (e.g., /domibus/services/msh).

    - Use built-in rate limiting modules (e.g., NGINX’s limit\_req module) to restrict requests to a defined rate (e.g., 1000 requests/5min per IP).

    - Store request counts in memory or a shared cache (e.g., distributed cache for cluster deployments) to track usage across multiple proxy instances.

    - Return HTTP 429 responses when limits are exceeded.

- **Advantages**:

    - Provides a first line of defense against excessive traffic before requests reach the Domibus application.

    - Reduces load on Domibus servers by filtering out abusive requests early.

    - Simple to configure and maintain, as it leverages existing infrastructure.

- **Challenges**:

    - Lacks granularity, as it cannot differentiate users based on AS4-specific metadata.

- **Use Case**: Ideal for protecting Domibus from generic DDoS attacks or broad overuse, ensuring basic resource availability.

##### Specific Rate Limiting in Domibus

- **Description**: A fine-grained rate limiter is implemented within the Domibus application to enforce limits based on individual keys derived from AS4 message metadata, applied at system boundaries. The rate limiter is configurable globally and per key via domibus.properties, with time periods specified for each limit, request counts stored using an SPI approach, and observability provided through Dropwizard metrics.

- **Implementation**:

    - **Configuration**:

        - **Global Configuration**:

            - Define global rate limits in domibus.properties for sending and receiving sides, including time periods.

                - C1(STI) to C2(Tapas) domibus.sending.rateLimiter=50req/5min (e.g., 50 requests per 5 minutes for all sending keys).

                    - This rate limiter blocks any user for submitting messages to Domibus from a default plugin or custom plugin if the total number of requests submitted by all users is bigger than 50 requests submitted in the last 5 minutes.

                - C2(Tapas) to C3 domibus.dispatcher.rateLimiter=10req/1min

                    - Similar rate limiter as explained above applied when Domibus (C2) is sending UserMessages to third-party Access Points.

                - C3(Tapas) from Economic Operators domibus.receiving.rateLimiter=50req/5min (e.g., 50 requests per 5 minutes for all receiving keys).

                    - Similar rate limiter as explained above applied for the receiving side, when Domibus receives UserMessages from third-party Access Points.

            - Parse the format &lt;count&gt;req/&lt;duration&gt;&lt;unit&gt; (e.g., 50req/5min, 100req/60sec) to extract count and time period (supporting units like sec, min, hour).

        - **Key-Specific Overrides**:

            - Override global limits and track counts with composite keys (e.g., partyTo:EO1\|service:svc1\|action:act1) using a semicolon-separated format in domibus.properties, with time periods:

            - For sending side:

                - C1(STI) to C2(Tapas)  domibus.sending.rateLimiter.composite= \[partyTo:EO1\|service:svc1\|action:act1=20req/5min;partyTo:EO2\|service:svc2\|action:act2=10req/1min\] (e.g., PartyTo EO1 and service with value svc1 and action with value act1 limited to 20 requests per 5 minutes).

                    - Similar overrides as described above for authenticatedUser, finalRecipient, action and payloadSize (total size of submitted payloads).

                - C2(Tapas) to C3 domibus.dispatcher.rateLimiter.composite=\[partyTo:EO1\|service:svc1\|action:act1=20req/5min;partyTo:EO2\|service:svc2\|action:act2=10req/1min\] (e.g., PartyTo EO1 and service with value svc1 and action with value act1 limited to 20 requests per 5 minutes).

                    - Similar overrides for finalRecipient, action and payloadSize (total size of sent UserMessage payloads).

            - For receiving side:

                - C3(Tapas) from Economic Operators  domibus.receiving.rateLimiter.composite= \[partyFrom:EO1\|service:svc1\|action:act1=30req/5min;partyFrom:EO2\|service:svc2\|action:act2=15req/1min\]. See above how to interpret the configuration.

                    - Similar overrides for senderIP, originalSender, action, x509Certificate and payloadSize (total size of received UserMessage payloads).

            - Parse these properties at startup to build a rate limit configuration for each key type, storing count and time period in seconds).

        - **Fallback**: If a key is not specified in the override configuration, apply the global limit (e.g., 50req/5min).

        - **SPI Configuration**:

            - Define the rate limiter storage implementation in domibus.properties:

                - domibus.rateLimiter.storage.spi=inMemory (default, uses in-memory cache storage per server).

                - domibus.rateLimiter.storage.spi=distributedCache (uses the Domibus Hazelcast distributed cache as the cluster-aware quota reservation store).

                - **Hazelcast distributed cache storage with token leasing:**

                - When domibus.rateLimiter.storage.spi=distributedCache and domibus.deployment.clustered=true, Domibus should use the existing Hazelcast distributed cache as the authoritative quota reservation store for cluster-wide rate limits.

                - Domibus should not update Hazelcast for every request. Each cluster node obtains a short-lived token lease for a rate-limiter key and consumes those leased tokens locally until the lease is exhausted or expires.

                - Lease acquisition must be atomic in Hazelcast and submitted asynchronously using IMap.submitToKey with an EntryProcessor on the limiter key. The EntryProcessor checks the current window, reserves up to the requested number of tokens, and returns the granted lease and retry-after value. RateLimiterService remains synchronous for Domibus callers, with a configurable acquisition-wait budget independent of shared Hazelcast timeout settings.

                - On acquisition-wait timeout, domibus.rateLimiter.storage.failure.action=REJECT prevents admission by default; ALLOW bypasses only the affected rule and continues evaluating the remaining rules. Keep one pending acquisition per node and key even after a caller times out. A valid late grant may serve subsequent requests, but must not change or retrospectively charge a completed request. Expired or uncertain grants are not refunded. Detailed waiting and completion requirements are defined in section 4.4.13 of the technical design.

                - The Hazelcast value should store compact window state rather than individual request timestamps: window start, bucket counters or reserved token count, limit, lease expiry, and optional payload-size cost. This keeps serialization and network traffic bounded.

                - Lease size should be adaptive and configurable, for example domibus.rateLimiter.storage.distributed.lease.maxTokens and domibus.rateLimiter.storage.distributed.lease.maxPercent. Smaller leases give stricter fairness; larger leases reduce Hazelcast traffic.

                - If a node stops before using all leased tokens, the unused tokens remain reserved until the lease or window expires. This favours strict protection over perfect quota utilisation and avoids overshooting the cluster-wide limit.

                - In-memory storage continues to consume from local state directly; token leasing is only needed for the distributed Hazelcast implementation.

    - **SPI for Request Count Storage**:

        - **Description**: Implement a Service Provider Interface (SPI) to abstract the storage of request counts, allowing flexible switching between in-memory cache and distributed cache implementations.

        - **Request**: A request is counted according to the context in which it occurs:

            - For C1-to-C2 communication, a request is counted when C1 sends a message to C2 for dispatch, for example when STI sends a message to Domibus C2 through the JMS queue.

            - For C2-to-C3 communication, a request is counted for each attempt to send the message to C3, whether the attempt succeeds or fails.

            - When C3 (TAPAS) receives AS4 messages from Economic Operators, a request is counted whenever the receipt of the message is attempted, regardless of whether the message is received successfully or the reception fails.

        - **Default Implementation**:

            - Use an in-memory cache storage mechanism to track request counts per server.

            - The sliding window algorithm tracks requests within a continuous, moving time window (e.g., the last 5 minutes from the current time). It tracks requests by storing timestamps for each request. Each server maintains its own counters, simplifying deployment by avoiding external dependencies. In this case the rate limiter applies for each server, independent from the rate limiters from other servers from the cluster.

            - Configure the cache entries with expiration based on the time period specified in domibus.properties (e.g., 5 minutes for 50req/5min). Entries with a timestamp older than the window duration (e.g., &gt;5 minutes old) will be removed from the cache Suitable for any deployment where it is not important to track the requests across a cluster of servers.

        - **Deployment**:

            - For in-memory cache (default): No additional setup required, reducing deployment complexity.

            - For distributed cache: configure the Domibus distributed cache, for more details see Domibus Admin Guide.

        - **Recommendation**:

            - Start with the in-memory cache approach to minimize complexity.

            - Transition to a distributed cache for cluster deployments requiring consistent quotas across servers. Using a distributed cache may introduce a performance penalty due to network latency when persisting tracking data to the external cache.

            - For the Hazelcast implementation, mitigate this penalty with token leasing so Hazelcast is contacted only when a node needs to reserve a new batch of tokens for a limiter key.

    - **Observability**:

        - **Description**: Integrate rate limiter metrics using the existing Dropwizard Metrics library already used by Domibus to provide runtime visibility into rate limiter values and behavior. These metrics can be accessed via an exposed HTTP endpoint (e.g., /metrics) provided by Dropwizard Metrics, with appropriate authentication and access controls. Additionally, metrics can be periodically exported to observability solutions like ELK, Prometheus, or Grafana used for centralised monitoring and analysis.

          Additionally send alerts when specific, configurable thresholds (e.g. 70%) are reached.

        - **Implementation**:

            - Use Dropwizard’s MetricRegistry to register metrics for the rate limiter, leveraging existing Domibus integrations for consistency.

            - Define the following metrics for both sending and receiving sides:

                - **Counter Metrics**:

                    - domibus.sending.rateLimiter.&lt;compositeKey&gt;.requests (e.g., domibus.rateLimiter. partyTo:EO1\|service:svc1\|action:act1.requests): Total number of requests processed for a specific composite key.

                    - domibus.sending.rateLimiter.&lt;compositeKey&gt;.requests.timeWindow.&lt;timeWindowConfiguration&gt; (e.g., domibus.rateLimiter.partyTo:EO1\|service:svc1\|action:act1.requests.15min): Total number of requests processed for a specific composite key during the last configured time window (e.g., processed in the last 15 minutes). Domibus will programmatically reset the counter based on the configured time window. Only one counter per time window can be configured for a composite key. &lt;timeWindowConfiguration&gt; supports time units in minutes, hours, and days, using case-sensitive abbreviations like ‘15min’, ‘3h’, or ‘1d’.

                      The time window counters are periodically saved in the database for each server (e.g., every minute) so that the time window counter value will be restored when the server restarts. In a clustered environment, counters are server specific. A global rate-limiting configuration can be defined (e.g., domibus.sending.rateLimiter.default.requests.timeWindow) to set a default time window for all composite keys. If a specific time window counter is configured for a composite key, it overrides the global default.

                    - domibus.sending.rateLimiter.&lt;compositeKey&gt;.rejections (e.g., domibus.rateLimiter. partyTo:EO1\|service:svc1\|action:act1.rejections): Total number of requests rejected due to exceeding the quota for a specific composite key.

                    - domibus.sending.rateLimiter.&lt;compositeKey&gt;.rejections.timeWindow.&lt;timeWindowConfiguration&gt;: Similar to above.

                - **Gauge Metrics**:

                    - domibus.sending.rateLimiter.&lt;compositeKey&gt;.currentCount (e.g., domibus.rateLimiter. partyTo:EO1\|service:svc1\|action:act1.currentCount): Current request count within the time window for a specific composite key.

                    - domibus.sending.rateLimiter.&lt;compositeKey&gt;.remainingQuota (e.g., domibus.rateLimiter. partyTo:EO1\|service:svc1\|action:act1.remainingQuota): Remaining requests allowed within the time window for a specific composite key (calculated as quota minus current count).

                - **Timer Metrics**:

                    - domibus.sending.rateLimiter.&lt;compositeKey&gt;.processingTime (e.g., domibus.rateLimiter. partyTo:EO1\|service:svc1\|action:act1.processingTime): Time taken to process rate limiting checks for a specific composite key, to monitor performance impact.

                - Similar metrics will be created for domibus.**receiving**.rateLimiter.&lt;compositeKey&gt;… and  domibus.**dispatcher**.rateLimiter.&lt;compositeKey&gt;…, respectively.

                - Global metrics are generated irrespective of whether specific metrics with composite keys are created.

            - **Composite Key Types**: Metrics can be applied for the following keys (authenticatedUser, finalRecipient, partyTo, service, action for sending; senderIP, originalSender, partyFrom, service, action, x509Certificate for receiving).

            - **Dynamic Metrics**:

                - Register metrics dynamically for each composite key encountered at runtime (e.g., new PartyTo values like EO4, service svc1 and action act1 trigger new metrics like domibus.rateLimiter. partyTo:EO4\|service:svc1\|action:act1.requests).

            - **Metric Collection**:

                - Increment counters and update timers during rate limiting checks in the submission service (sending) and CXF interceptor (receiving).

                - Integrate with Domibus’s existing Dropwizard Metrics setup.

            - **Example Metrics**:

                - For partyTo:EO1\|service:svc1\|action:act1 with 20req/5min:

                    - domibus.rateLimiter. partyTo:EO1\|service:svc1\|action:act1.requests: 15 (total requests processed).

                    - domibus.rateLimiter. partyTo:EO1\|service:svc1\|action:act1.rejections: 2 (requests rejected).

                    - domibus.rateLimiter. partyTo:EO1\|service:svc1\|action:act1.currentCount: 13 (current requests in 5-minute window).

                    - domibus.rateLimiter. partyTo:EO1\|service:svc1\|action:act1.remainingQuota: 7 (remaining requests allowed).

                    - domibus.rateLimiter. partyTo:EO1\|service:svc1\|action:act1.processingTime: 0.5ms (average check time).

            - **Rate Limiter Alerts**:

                - To allow operational measures to be taken before messages start to be rejected, alerts will also be triggered when rate limiter alert thresholds are reached for configured rate limiters.

                - **Alert Configuration:** The following alert configurations are supported:

                    - domibus.alert.sending.default.threshold=&lt;percentage&gt;: Sets a global threshold (in percentage, 0–100) for all rate limiters configured for sending messages from a backend C1 (e.g. STI) to Domibus (C2). Applies unless overridden by a composite key-specific threshold.

                    - domibus.alert.sending.&lt;compositeKey&gt;.threshold=&lt;percentage&gt;: Defines a specific threshold (in percentage, 0–100) for a composite key, overriding the global threshold.

                  For example, with a rate limiter configured as domibus.sending.rateLimiter.composite=\[partyTo:EO1\|service:svc1\|action:act1=20req/5min\] (allowing 20 requests per 5 minutes) and an alert set at domibus.alert.sending.partyTo:EO1\|service:svc1\|action:act1.threshold=70, an alert is triggered when 14 or more messages (70% of 20) are sent from a backend C1 (e.g., STI) to Domibus (C2) within the last 5 minutes.

                - Alert Delivery:

                    - Alerts in Domibus can be configured via the alert system to either write to logs or send an email. Observability dashboards implemented in, e.g., ELK, Prometheus, or Grafana, can complement this mechanism via continuous metrics export combined with tool-specific alerts.

                - Other Rate Limiters:

                    - Similar configurations are supported for domibus.dispatcher.rateLimiter and domibus.receiving.rateLimiter, with global and composite key-specific thresholds following the same naming conventions (e.g., domibus.alert.dispatcher.default.threshold, domibus.alert.receiving.&lt;compositeKey&gt;.threshold).

            - **Benefits**:

                - Provides runtime visibility into rate limiter activity, enabling administrators to monitor usage, detect bottlenecks, and adjust quotas.

                - Leverages existing Dropwizard infrastructure, minimizing additional dependencies.

                - Supports troubleshooting (e.g., identifying frequently rejected keys) and capacity planning.

    - **Sending Side (Outgoing AS4 UserMessage)**:

        - Apply rate limiting in the **Domibus core** when a user submits a message for sending from a default plugin or custom plugin. Fine-grained limiter for messages sent to third-party APs, preventing thread exhaustion from slow/unresponsive APs.

        - **Rate limiter when submitting messages to Domibus:** Use composite keys for rate limiting when user submits message to Domibus for sending, each tracked separately with its own quota and time period. The following values are available for creating composite tracking keys:

            - **Authenticated User**: The user ID or credentials of the authenticated sender (e.g., from HTTP Basic Auth)

            - **FinalRecipient**: Extracted from eb:Messaging/eb:UserMessage/eb:MessageProperties/eb:Property/@name="finalRecipient"

            - **PartyTo**: Extracted from eb:Messaging/eb:UserMessage/eb:PartyInfo/eb:To/eb:PartyId

            - **Service**: Extracted from eb:Messaging/eb:UserMessage/eb:CollaborationInfo/eb:Service

            - **Action**: Extracted from eb:Messaging/eb:UserMessage/eb:CollaborationInfo/eb:Action.

            - **Mpc**: Extracted from eb:Messaging/eb:UserMessage/@mpc

            - **ProcessingType**: Extracted from Extracted from eb:Messaging/eb:UserMessage/ProcessingType

            - **PayloadSize:** Total size of UserMessage payloads

            - **Implementation:**

                - If any key’s quota is exceeded, reject the submission with an error, specifying which key and time period triggered the limit (HTTP 429 for http-based plugins e.g., the WS Plugin, or an error with the code 429 for non-http plugins. Reporting the error is specific to the plugin. E.g., for the JMS plugin, Domibus will not process the messages from the JMS queue and it will reply with an error with code 429 on the JMS reply queue to inform C1).

        - **Rate limiter for messages to be sent to third party APs:** Use composite keys for each third-party AP for rate limiting when Domibus acting as C2 submits message to third-party Access Points, each tracked separately with its own quota and time period.

            - Global Limit in domibus.properties

                - domibus.dispatcher.rateLimiter=10req/1min (per AP)

                    - This applies to all requests sent from Domibus (C2) to third-party Access Points, regardless of any rate limiter defined by composite keys, and acts as a maximum cap for all requests.

            - Receiver AP Specific Overrides:

                - domibus.dispatcher.rateLimiter.composite=\[ partyTo:EO1\|service:svc1\|action:act1=5req/1min; partyTo:EO2\|service:svc2\|action:act2=8req/1min\]

                - other keys extracted from the AS4 UserMessage to use for rate limiting: FinalRecipient, Service, Action, Mpc (see above more details how these values are extracted from the UserMessage)

                - PayloadSize: Total size of UserMessage payloads

            - Enforcement Point: In Domibus core when Domibus acting as C2 sends AS4 messages to third party Access Points acting as C3.

            - Implementation:

                - Track the request counts per receiver AP and optionally for the additional composite keys

                - Check the request count of all applicable rate limiter configurations and if exceeded Domibus does not attempt to send the message to the third-party AP. The current attempt to send the message is considered a failure and the message status goes to WAITING\_FOR\_RETRY.

            - Advantages:

                - Caps threads for slow APs.

                - Granular control per AP/PartyTo including other PMode values.

                - Consistent with inbound limiter.

        - For each key, normalize the value (e.g., handle nulls by assigning UNKNOWN, trim whitespace) and retrieve its quota and time period from the configuration (global and override).

        - Use the configured SPI implementation (in-memory or distributed cache) to check each key’s request count against its quota within the specified time period.

        - Record metrics using Dropwizard:

            - Increment requests counter(s) for each processed request.

            - Increment rejections counter(s) for rejected requests.

            - Update processingTime timer(s) for each check.

            - Expose currentCount and remainingQuota gauges via SPI’s getCount.

        - If any key’s quota is exceeded, reject the submission with an error (e.g., EBMS:0004 error code or an error message containing 429 error code), specifying which key and time period triggered the limit.

        - **Boundary Enforcement**: Applying the limiter in the Domibus core when submitting messages ensures that the rate limiting functionaliy is available to all Domibus plugins including a custom one.

    - **Receiving Side (Incoming AS4 UserMessage)**:

        - Apply rate limiting as soon as the AS4 UserMessage is available, ideally in a **CXF interceptor**.

        - Use composite keys for rate limiting using the following available tracking keys:

            - **Sender IP**: The IP address of the client sending the AS4 message, obtained from the HTTP request or TCP connection

            - **OriginalSender**: Extracted from eb:Messaging/eb:UserMessage/eb:MessageProperties/eb:Property/@name="originalSender"

            - **PartyFrom**: Extracted from eb:Messaging/eb:UserMessage/eb:PartyInfo/eb:From/eb:PartyId

            - **Service**: Extracted from eb:Messaging/eb:UserMessage/eb:CollaborationInfo/eb:Service

            - **Action**: Extracted from eb:Messaging/eb:UserMessage/eb:CollaborationInfo/eb:Action

            - **X.509 Certificate**: The subject or thumbprint of the X.509 certificate used to sign the incoming AS4 UserMessage, extracted from the WS-Security header

            - **PayloadSize**: The total size of received UserMessage payloads

        - Normalize each key value similarly to the sending side and retrieve its quota and time period from the configuration.

        - Use the configured SPI implementation to check each key’s request count against its quota within the specified time period.

        - Record metrics using Dropwizard, similar to the sending side.

        - If any key’s quota is exceeded, reject the message with an AS4 error (e.g., EBMS:0004) or drop it early, indicating the limiting key and time period in the logs and in the EBMS error sent to the third party Accesss Point.

        - **Boundary Enforcement**: Applying the limiter in a CXF interceptor ensures early processing before significant resources are consumed (e.g., before message persistence or business logic execution).

    - **Storage**:

        - **In-Memory (Default)**: Use in-memory cache storage to store request counts per server, with expiration based on the configured time period (e.g., 5 minutes for 50req/5min).

        - Distributed cache: Use the Hazelcast-backed Domibus distributed cache to store cluster-wide token reservations, not per-request counters.

        - The storage key should include tenant, direction, rate-limiter rule identifier, and normalized composite key, for example tenant:&lt;tenant\_id&gt;:rateLimiter:&lt;direction&gt;:&lt;rule\_id&gt;:&lt;composite\_key\_hash&gt;.

        - Each node keeps the active lease in local memory and decrements it on each accepted request. Hazelcast is updated only during lease acquisition or expiry/reset, keeping the request hot path local for most requests.

        - Keys should be prefixed to distinguish types (e.g., rate:auth\_user:&lt;value&gt;) and tenant IDs for multi-tenancy (e.g., tenant:&lt;tenant\_id&gt;:rate:party\_to:&lt;value&gt;). Set expiration based on the time period.

##### Comparison of Rate Limiting Approaches

| **Aspect** | **Reverse Proxy/WAF** | **Domibus Application** |
| --- | --- | --- |
| **Granularity** | **Coarse (e.g., IP-based)** | **Fine (individual AS4 metadata keys)** |
| **Enforcement Point** | **Before reaching Domibus** | **At submission (sending) or CXF (receiving)** |
| **Resource Efficiency** | **Filters requests early** | **Rejects after minimal processing** |
| **Complexity** | **Low (leverages existing tools)** | **Higher (requires AS4 metadata parsing, SPI, metrics)** |
| **Configuration** | **Proxy/WAF config files** | **domibus.properties (global, per-key, SPI, time periods)** |
| **Observability** | **Proxy/WAF-specific** | **Dropwizard metrics for runtime visibility** |
| **Use Case** | **Broad DDoS protection** | **Metadata-specific QoS enforcement** |

##### Recommendation

- **Combined Approach**: Use both rate limiters for optimal protection. The reverse proxy/WAF provides a coarse-grained shield against excessive traffic, while the Domibus application enforces fine-grained limits based on individual AS4 metadata keys with configurable quotas and time periods.

- **Cluster Deployments**: Start with the default in-memory SPI for simplicity, transitioning to a distributed cache for cluster-aware rate limiting as needed.

- **Boundary Enforcement**: Applying rate limiting at the submission boundary (sending) and CXF interceptor (receiving) ensures compatibility with all plugins.

- **Configuration Flexibility**: Using domibus.properties for global, per-key, and SPI configuration with time periods (e.g., 50req/5min) provides a balance of simplicity and customization, with the in-memory default reducing initial setup complexity.

- **Observability**: Leverage Dropwizard Metrics to monitor rate limiter activity at runtime, ensuring administrators can track usage and performance effectively.

### 2. Request/Response Identification for Rate Limiting

- **Definition**: Accurately identify users sending or receiving requests to apply rate limiting correctly, using composite keys derived from AS4 message metadata and other identifiers.

- **Implementation**:

    - **Sending Side (Outgoing AS4 UserMessage when submitting to Domibus)**:

        - The following keys can be tracked:

            - Authenticated user ID

            - eb:Messaging/eb:UserMessage/eb:MessageProperties/eb:Property/@name="finalRecipient"

            - eb:Messaging/eb:UserMessage/eb:PartyInfo/eb:To/eb:PartyId

            - eb:Messaging/eb:UserMessage/eb:CollaborationInfo/eb:Service

            - eb:Messaging/eb:UserMessage/eb:CollaborationInfo/eb:Action

            - eb:Messaging/eb:UserMessage/@mpc

            - eb:Messaging/eb:UserMessage/ProcessingType

        - Extract metadata during message submission in the Domibus core.

        - Normalize each key (e.g., replace nulls with UNKNOWN, trim whitespace).

    - **Sending Side (Outgoing AS4 UserMessage when Domibus submits AS4 UserMessage to third party Access Point)**:

        - Track individual keys:

            - All keys specified above under “**Sending Side (Outgoing AS4 UserMessage when submitting to Domibus)**” except for the Authenticated User Id.

    - **Receiving Side (Incoming AS4 UserMessage)**:

        - The following keys can be tracked:

            - Sender IP address

            - eb:Messaging/eb:UserMessage/eb:MessageProperties/eb:Property/@name="originalSender"

            - eb:Messaging/eb:UserMessage/eb:PartyInfo/eb:From/eb:PartyId

            - eb:Messaging/eb:UserMessage/eb:CollaborationInfo/eb:Service

            - eb:Messaging/eb:UserMessage/eb:CollaborationInfo/eb:Action

            - X.509 certificate subject or thumbprint (from WS-Security header)

            - eb:Messaging/eb:UserMessage/@mpc

        - Extract metadata in a CXF interceptor (e.g., PRE\_PROTOCOL phase).

        - Normalize similarly to the sending side.

    - **Storage**: Use the configured SPI (in-memory or distributed cache) to store composite keys alongside request counts, with prefixes to distinguish types and expiration based on configured time periods.

    - **Metrics**: Record Dropwizard metrics for each key to track usage and rejections at runtime.

- **Benefits**:

    - Enables targeted rate limiting for composite metadata dimensions (e.g., per Service and PartyFrom) with custom time periods.

    - Enhances security by incorporating certificate-based identification for incoming messages.

    - Aligns with AS4 standards for reliable metadata extraction.

    - Provides runtime visibility through Dropwizard metrics.

### 3. User Notifications and Transparency

- **Definition**: Inform users when they approach or exceed their request limits.

- **Implementation**:

    - In Domibus, send AS4 error messages (e.g., EBMS:0004) or API responses with quota details, specifying the limiting key and time period (e.g., “PartyTo EO1 quota exceeded: 20req/5min”).

    - Expose Dropwizard metrics via existing Domibus monitoring endpoints to provide runtime quota information.

    - Document throttling policies, including domibus.properties configuration with time periods and metric usage, in the Domibus user guide.

    - Send alerts when specific thresholds are reached

- **Benefits**:

    - Encourages users to optimize request patterns.

    - Reduces frustration by setting clear expectations.

    - Enhances monitoring with runtime metrics.

## Expected Outcomes

By implementing this dual-layer throttling mechanism, Domibus will achieve:

- **Improved Fairness**: Equitable resource distribution, with coarse protection at the proxy and fine-grained control using individual AS4 metadata keys with configurable quotas and time periods.

- **Enhanced Stability**: Reduced risk of overload, ensuring performance during peak usage.

- **Better User Experience**: Faster responses and higher availability, improving satisfaction.

- **Scalability**: A resilient system capable of handling increased demand without compromising QoS.

- **Plugin Compatibility**: Seamless integration with all Domibus plugins, including custom ones, due to boundary enforcement.

- **Configuration Flexibility**: Easy customization via domibus.properties for global and per-key quotas with time periods, supported by a flexible SPI for storage.

- **Observability**: Runtime visibility into rate limiter activity through Dropwizard metrics, enabling proactive monitoring and tuning.

## Conclusion

The absence of throttling in Domibus allows high-volume users to degrade performance, impacting QoS. By implementing a **default rate limiter** at the reverse proxy/WAF for broad protection and a **specific rate limiter** in Domibus for composite key-based control (using authenticated user, finalRecipient, PartyTo, Service, Action for sending; and sender IP, originalSender, PartyFrom, Service, Action, X.509 certificate for receiving), applied at the submission boundary (sending) and CXF interceptor (receiving), with quotas and time periods configurable via domibus.properties (e.g., 50req/5min), request counts stored via an SPI (in-memory cache default, distributed cache for clusters), and observability provided through Dropwizard metrics, Domibus can ensure fair resource usage, maintain stability, support all plugins, and enable runtime monitoring. The in-memory SPI reduces initial complexity, with an easy upgrade to distributed cache for cluster deployments. Immediate action is recommended to design and deploy this dual-layer enhancement.
