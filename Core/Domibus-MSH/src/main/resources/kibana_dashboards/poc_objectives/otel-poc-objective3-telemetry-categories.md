# Categories of telemetry that can be exploited

OpenTelemetry (OTEL) collects three kinds of data, called signals: traces, metrics
and logs. They answer different questions and are exploited in different ways.
This section goes through each of them, says what the proof of concept (PoC)
exercised, and lists the concrete uses found for Domibus. For Domibus, OTEL is
used for traces (and the agent's own metrics); the log lines are not sent
through OTEL but keep being collected by Logstash. Linking them to the traces
was not done in the PoC and can be added with little effort (see "Logs").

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
enables OTEL, and the traces described below only exist for users who run a
collector and a monitoring tool next to Domibus. In a first phase this
is also where the statistics of Domibus are read: Dropwizard is removed
together with the `/domibus/metrics` page, JMX and `statistic.log`, and the
same statistics are computed from the traces (see the feasibility section).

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

Main findings of the analysis of the propagation over JMS:

- The trace id is created by the agent on C3 when the user message arrives
  over HTTP, since C2 sends no trace context. One agent setting on C3 is
  needed so that the HTTP reception and the processing in Domibus, which runs
  on a WebLogic work manager thread, stay in the same trace.
- The trace id travels in a single JMS message property, `traceparent`,
  written and read by the agent. No application code is involved, in Domibus
  or in the STI.
- The exchange id is not carried in the JMS messages. Each side computes it
  from the business ids it already has (the user message id, or the
  `messageId` and `refToMessageId` properties of the JMS messages).
- The trace stops at the systems without an agent: C2 and the UUMDS PDP
  receive the trace context over HTTP but do not record anything.

The detailed flow is in `analysis/trace-propagation-over-jms.md`: where the
trace id is created, the JMS message property that carries it on each queue,
the points where the exchange id is set, and the fields where these values are
stored. Raw JMS messages captured during one exchange are kept next to it as
evidence.

## Metrics: counts and durations over time

A metric is a running total kept inside the application - how many times
something happened, how long it took, how much of something is in use -
exported at a fixed interval. This is what Dropwizard provides today.

In a first phase Domibus does not produce metrics of its own once Dropwizard
is removed: the same statistics are computed from the traces, as shown below.
The kinds of metrics are described here because they are the way to add
metrics later, if needed (see the feasibility section).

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

- The operations measured today by the Dropwizard timers and counters (for
  example the deletion of user messages) were not recorded as spans. This is
  the mechanical part of removing Dropwizard and is covered in the feasibility
  section.

When metrics become necessary: as long as every user message is traced, the
traces give exact counts and percentiles, and they also answer "what happened
to this one user message". If sampling has to be turned on because of the
volume, the figures computed from traces become estimates, and OTEL metrics
have to be added to keep exact totals. This is discussed in the performance
section.

## Logs: the existing log lines, not yet linked to the traces

The log lines are not instrumented with OTEL. They are written to the log
files and collected by Logstash, as today. The link between a log line and the
trace of the user message being processed when the line was written is not
automatic: Logstash does not know about the traces, and the format of the
Domibus log lines contains the message id and the domain, but no trace id.
This link was not made in the PoC. Today, the log lines of a user message are
found by searching on its message id.

The link can be added with relatively little effort, without Domibus code:

- Add the trace id and span id to the format of the log lines. The OTEL agent
  already makes them available to the logging configuration (logback), so
  this is a one-line change in that configuration. The log file on disk keeps
  its content, with one more field per line.
- Extend the Logstash parsing to extract the new field and store it under the
  same name as the trace id of the traces, so that the monitoring tool (Kibana
  or another) can open the log lines of a trace and the trace of a log line.

The log level has no influence on the traces. The spans are created by the
agent and by the recording points added in Domibus whatever the log level is;
the log level only decides how many log lines are written. Once the trace id
is in the format, every line written during the processing of a user message
carries it, at any level.

Sending the log lines through an OTEL appender in the logging configuration
was also tested, but it was not needed in the end.

## Summary

| Category | Exploited in the PoC | Main value for Domibus |
|---|---|---|
| Traces | Yes, extensively | Timeline of one user message; queue time vs. processing time; list of the slowest user messages with access to their trace; Domibus and STI timings on the same row |
| Metrics | Partly: derived from traces, plus the agent's JVM and HTTP metrics | Not needed from Domibus in a first phase: the statistics Dropwizard gives today come from the traces, exact as long as there is no sampling; JVM and HTTP metrics come from the agent; Domibus metrics can be added later with OTEL if needed |
| Logs | No: collected by Logstash as today, not linked to the traces | Every log line linked to the trace of its user message, once the trace id is added to the format of the log lines and extracted by Logstash (not done in the PoC, small configuration change) |
| Business context (attributes) | Yes | Makes every view filterable by user message, domain and party; the base of all the above |

The categories with proven value today are traces and the business context
attached to them. The link from log lines to traces is a small addition still
to be made. Traces also take over the
statistics of Dropwizard, which is removed from Domibus; recording the
operations measured today as spans is the remaining piece of work. Metrics
produced by Domibus are not needed in a first phase and can be added with
OTEL if sampling or another need requires them.
