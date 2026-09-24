# Categories of telemetry that can be exploited

OpenTelemetry (OTEL) collects three kinds of data, called signals: traces, metrics
and logs. They answer different questions and are exploited in different ways.
This section goes through each of them, says what the proof of concept (PoC)
exercised, and lists the concrete uses found for Domibus.

A fourth topic runs through all three: the business context attached to the data.
A duration is only useful if we know which user message, which party and which
domain it belongs to. OTEL lets us attach that context as attributes, and most of
the value shown below comes from it.

## Where the data comes from

OTEL data has two sources, and the PoC used both:

- Instrumentation by the Java agent. An agent attached to the application
  server records every HTTP request received and sent, every JMS message
  produced and consumed, every database call, and the usual JVM figures
  (memory, garbage collection, CPU). The work here was to attach and configure
  the agent on WebLogic and to route its output to the collector.
- Instrumentation added in Domibus. The PoC added recording points at the
  steps that matter for a user message: reception of an incoming user message,
  validation, PMode resolution, certificate verification, signing, sending over
  HTTP, saving in the database, dispatch on the internal queues, and delivery
  to the backend plugin. Each point is stamped with the message id, the domain,
  the sending and receiving party, and an exchange id (C2 user message id).

The data is pushed to an OTEL collector and stored in Elastic, where Kibana is
used to build the dashboards shown in the demo. Any other tool that accepts
OTEL data (Grafana, Jaeger, commercial monitoring products) could be used
instead without changing anything in Domibus.

Everything in this section is optional. Nothing is exported until the user
enables OTEL, and the traces and logs described below only exist for users who
run a collector and a monitoring tool next to Domibus. Users who do not, keep
the figures Domibus shows today (see the feasibility section).

## Traces: the story of one user message

A trace is the complete, timed record of everything that happened to one user
message, across threads, queues and, when propagation works, across systems.
This is the signal the PoC invested in most, and the one Dropwizard has no
equivalent for.

Uses demonstrated in the PoC:

- Follow one user message end to end: from the moment it is received at C3,
  through the internal queues, to its delivery to the STI, and back for the
  reply. The dashboard shows each stage of the exchange with its duration.
- Tell "slow" apart from "waiting". Because the start and end of each stage are
  recorded, the time a user message spent sitting in a queue is visible
  separately from the time spent processing it. This is the question that using 
  only aggregated Dropwizard metrics cannot answer.
- Find the slowest user messages and open them. The "slowest 5%" table lists
  the individual user messages in the slow tail, with a link to their full
  trace. With Dropwizard we only get the p95 value, with no way to know which
  user messages are behind it.
- Slice by business context. Since every recording point carries the message
  id, domain and parties, any view can be filtered per party or per domain:
  "is party X slower than the others", "how long do the replies from party Y
  take".
- See Domibus and the STI in one picture. The dashboard joins the Domibus stages with the turnaround
  time of the STI, so the total latency and its
  split between the two systems are shown on one row.
- Errors in context. When a step fails, the exception is recorded on the trace
  of that user message, next to everything that happened before it.

Limits found:

- On WebLogic, the agent reports every JMS queue as a temporary queue instead
  of its real name. This looks like a WebLogic limitation. The queue can still
  be identified from the recording points added in Domibus, but the raw agent
  data must be read with this in mind.

### Linking Domibus and STI traces without changing STI

The OpenTelemetry agent carries the trace id inside the JMS messages exchanged
with the STI, in both directions. Once the agent is attached to both systems,
one delivery attempt of a user message shows up as a single trace, from
reception at C3 through the STI processing to the replies. No code change is
needed on STI side. The trace breaks when a message is sent again or parked
and picked up later: send retries on C2 or C3, and PULL replies. So
the trace id identifies one delivery attempt, while the exchange id (the C2
user message id) groups all attempts of the same business message. Domibus
already puts the exchange id on its own stages. The STI can supply it through a
single agent setting that copies selected JMS message properties onto its data.
The OpenTelemetry collector then copies the C2 message id into the same field
Domibus uses for the exchange id, so the STI stage appears on the same
dashboard row without any change in STI or in the dashboards.

## Metrics: counts and durations over time

A metric is a running total kept inside the application - how many times
something happened, how long it took, how much of something is in use -
exported at a fixed interval. This is what Dropwizard provides today.

OTEL has four kinds of metrics, each suited to one kind of question:

- Counter: a total that only goes up, such as the number of user messages
  received since start-up. Rates ("per minute") are derived from it by the
  monitoring tool.
- Up-down counter: a total that can go up and down, such as the number of
  user messages currently being processed.
- Gauge: a value read at the moment of export rather than accumulated, such as
  the number of messages waiting in a JMS queue or the memory in use.
- Histogram: the distribution of a measured value, such as the duration of an
  operation. It records how many measurements fell in each range, from which
  the monitoring tool computes averages and percentiles (p95, p99). This is
  the equivalent of a Dropwizard timer.

What the PoC showed:

- The numbers Dropwizard gives us (count of calls, distribution of durations,
  slow percentiles) can be reproduced in the dashboards by aggregating traces:
  the latency distribution panels for incoming, outgoing and backend sections, and
  the "user messages in processing per second" chart, are all computed this
  way. For example, the chart "Evolution of number of messages in processing per second" performs a count distinct on the user_message_id present in the OpenTelemetry transactions at any given moment.
- The agent adds metrics Domibus does not produce today: HTTP request rates
  and durations (server and client side), JVM memory, garbage collection, CPU
  and class loading, and process CPU. JMS and database activity are recorded
  as steps inside the traces, not as metrics.

What the PoC did not do:

- The existing Dropwizard timers and counters were not converted to OTEL
  metrics. This is the mechanical part of a replacement and is covered in the
  feasibility section.

Why keep metrics next to traces: metrics answer "how many today, what is the
real p99" with exact totals; traces answer "what happened to this one user
message". Both are needed. The relation between the two under high volume is
discussed in the performance section.

## Logs: the existing log lines, linked to the rest

The PoC added an OTEL appender to the Domibus logging configuration (logback).
Through it, every log line is sent to the same store as the traces, stamped
with the trace id and span id of the user message being processed at that
moment.

What the PoC showed:

- In the demo window (12 minutes) about 139,000 Domibus log lines were
  collected, 99% of them with a trace id. From any stage in a trace one can
  open the log lines written during that stage, and from a log line one can
  open the trace of the user message it belongs to. Today this is done by
  searching the log files by message id by hand.
- The log explorer in Kibana gives the split per log level over time and
  full-text search across all the collected lines.

Limits found:

- The number of log lines shipped is much higher than the number of trace
  records, especially at debug level. The log level to use with OTEL in
  production is discussed in the performance section.

### Two ways to link the log lines to the traces

The link between a log line and its trace only needs the trace id on the log
line. There are two ways to get it there:

- Ship the log lines through the OTEL appender, as done in the PoC. The lines
  travel with the traces through the OTEL collector, and the trace id and span
  id arrive as separate fields, with no parsing needed.
- Keep the existing collection of the log files and add the trace id and span
  id to the format of the log lines. The OTEL agent already makes them
  available to the logging configuration, so this is a one-line change in
  that configuration, with no Domibus code. The existing collection only has
  to extract the new field and store it under the same name as the trace id
  of the traces, so that the monitoring tool can link the two.

The first way suits a user with no log collection in place, the second one a
user who already has one. In both cases the log file on disk stays as it is.

## Summary

| Category | Exploited in the PoC | Main value for Domibus |
|---|---|---|
| Traces | Yes, extensively | Timeline of one user message; queue time vs. processing time; list of the slowest user messages with access to their trace; Domibus and STI timings on the same row |
| Metrics | Partly: derived from traces, plus the agent's JVM and HTTP metrics | Exact counts and percentiles; replaces Dropwizard once the existing timers are converted |
| Logs | Yes, through an OTEL appender in the logging configuration | Every log line linked to the trace of its user message, through the OTEL appender or through the trace id added to the existing log files |
| Business context (attributes) | Yes | Makes every view filterable by user message, domain and party; the base of all the above |

The categories with proven value today are traces, the business context
attached to them, and the link from logs to traces. Metrics are needed for
exactness and continuity with what Dropwizard gives; converting the existing
timers is the remaining piece of work.
