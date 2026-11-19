# Feasibility and value of replacing Dropwizard with OpenTelemetry

Conclusion: Dropwizard will be removed from Domibus and OpenTelemetry (OTEL)
becomes the only instrumentation. In a first phase Domibus does not produce
metrics of its own: the statistics Dropwizard gives today (number of
executions, average duration, slow percentiles) are obtained from the traces,
which stays exact as long as no sampling is needed. The `/domibus/metrics`
page, JMX and the `statistic.log` file are therefore no longer needed and are
removed together with Dropwizard. If metrics are needed in the future, they
can be added with OTEL with relatively little effort.

This section answers the last objective of the PoC: is it feasible to replace
the Dropwizard metrics currently implemented in Domibus with OTEL, and is it
worth doing. Both answers are yes. It builds on the previous sections and does
not repeat them: the end-to-end visualization (objective 1) and the categories
of telemetry (objective 3) are the evidence for the value. The performance
measurements (objective 2) do not change the decision to remove Dropwizard;
they tell whether sampling is needed, and therefore whether metrics have to be
added (see "Recommendation").

## What Dropwizard provides today

As documented in the administration guide (Domibus statistics), Dropwizard
gives administrators:

- JVM figures: memory, garbage collection, thread pools. Off by default.
- The number of messages in the JMS queues, refreshed periodically. Off by
  default.
- Timers and counters on a documented list of operations (for example the
  deletion of batches of user messages, signal messages, receipts and error
  logs). A timer gives the number of executions, the average duration and the
  slow percentiles (p95, p99).
- Three ways to read them: the `/domibus/metrics` page, JMX (off by default
  and discouraged in production by the administration guide), and a periodic
  dump in the `statistic.log` file (off by default).
- A health check page under the same address, which is empty: Domibus
  registers no health checks.

All of these are aggregated figures per operation. None of them refers to a
particular user message. With the default configuration, only the timers and
counters on the `/domibus/metrics` page are active.

## Feasibility

### Dropwizard is removed together with its outputs

Dropwizard is removed entirely and OTEL becomes the only instrumentation:

- Domibus is instrumented with OTEL tracing in all cases, but nothing is
  exported until the user enables it (by attaching the agent or configuring
  the SDK). When it is not enabled, the instrumentation does nothing; its cost
  is expected to be negligible and is measured in objective 2.
- The `/domibus/metrics` page, JMX and `statistic.log` are removed. The
  statistics are read in the monitoring tool (Elastic or another), computed
  from the traces.
- Consequence: in the first phase, the statistics are only available to the
  users who export the traces to a collector and a monitoring tool. Users who
  do not run one no longer have the figures of the `/domibus/metrics` page.
  If this turns out to be a need, metrics are added as described below.

### Every element has an OTEL equivalent or is dropped

| Dropwizard today | With OTEL, first phase |
|---|---|
| JVM memory, garbage collection, threads | Exported as metrics by the Java agent, without Domibus code; already visible in the PoC |
| JMS queue counts | Not exported. The number of messages per queue stays visible in the JMS monitoring page of the admin console. An OTEL gauge can be added later if needed |
| Timers and counters on operations | Each execution of a measured operation is recorded as a span carrying the operation name and its duration. The monitoring tool computes the number of executions, the average and the percentiles from these spans. Example: each execution of `deleteMessages` on the deletion of user messages becomes one span named `deleteMessages` |
| `/domibus/metrics` page | Removed; the statistics are read in the monitoring tool |
| JMX | Removed |
| `statistic.log` | Removed |
| Health check page | Empty today; removed without loss. Health can be watched instead through alerts defined in the monitoring tool on the OTEL data |

### The operations list does not change

In the code, each operation to measure is marked with an annotation that
carries its name (`deleteMessages` on the deletion of user messages, and so
on). The table in the Administration Guide section on Metrics is that list.
One central piece of code handles the annotations and feeds Dropwizard.
Removing Dropwizard changes only that central piece; the annotations and their names stay, 
so the documented list stays valid and plugins that use the same marks are not affected. The same central
piece is also the place where metrics would be added later.

### Statistics from traces: exact as long as there is no sampling

Without sampling, every execution of a measured operation is recorded as a
span with its exact duration. The monitoring tool computes the count, the
average and the percentiles from all the individual durations, for any time
range and any filter (domain, party). This is more precise than Dropwizard,
which computes its percentiles inside Domibus from a limited sample of recent
durations.

With sampling, only a fraction of the executions is recorded, and the figures
computed from traces become estimates. This is the case in which metrics
become necessary (objective 2, "Sampling of traces").

### Metrics later, if needed

Metrics are added if one of these needs appears:

- sampling has to be turned on because of the volume (objective 2), and exact
  counts and percentiles are still required;
- users need the statistics without a monitoring tool for the traces;
- a value read at a moment in time has to be exported, such as the number of
  messages in the JMS queues.

The change is contained: the central piece of code that handles the
annotations also feeds OTEL counters and histograms. Example: the operation
`deleteMessages` gets the histogram `deleteMessages.duration` (the number of
executions per duration range) and the counter `deleteMessages.count` (how
many executions). The agent already exports metrics, so no new library or
export channel is needed. The monitoring tool computes averages and
percentiles from the histogram. Only if a page inside Domibus has to show
averages and percentiles again would extra code be needed to compute them,
since an OTEL histogram keeps counts per duration range, not the individual
durations.

### What the PoC validated and what is an estimate

- Validated: the figures Dropwizard produces can be obtained from traces.
  The latency distributions, the count of user messages in processing and the
  slow tail are shown in the PoC dashboards. The JVM figures are exported by
  the agent.
- Validated: OTEL runs on WebLogic with the agent, and WildFly ships OTEL
  support out of the box. Tomcat was tested with the same agent.
- Open: the measured operations were not turned into spans in the PoC. It is
  a contained change in one place of the code, with the operations list
  untouched. The risk is low.
- Estimate: adding metrics later was not done in the PoC. The effort is
  expected to be small for the reasons given above.

Feasibility conclusion: removing Dropwizard and replacing it with OTEL is
feasible with a limited and low-risk change. Administrators keep the
operations list and get the same statistics, computed from the traces in the
monitoring tool. The outputs that are removed (`/domibus/metrics`, JMX,
`statistic.log`) can be replaced by OTEL metrics if a need appears.

## Value

The removal of Dropwizard is justified on its own: one instrumentation
instead of two, a standard export, and less code to maintain in Domibus (see
the maintenance argument below). The larger value is in what OTEL adds, shown
in objectives 1 and 3. It materializes for the users who enable OTEL and run a
monitoring tool, which in the first phase is also where the statistics are
read:

- The view per user message: where each user message spent its time, stage
  by stage, including the time waiting in queues. Dropwizard alone cannot give
  this.
- The slowest user messages as a list one can open, instead of a p99 value
  with nothing behind it.
- Alerts defined in the monitoring tool on the same data, for example on slow
  deliveries or a rising error rate, instead of someone watching the figures.
- The business context on every figure: domain, sending and receiving party,
  user message id. Any view can be filtered per party.
- Domibus and the STI system in one picture, with the total latency split
  between the two.
- Log lines linked to the trace of their user message. This is not automatic
  and was not done in the PoC; it is a small configuration change in the log
  format and in the Logstash parsing (objective 3, "Logs").
- One standard export that every major monitoring product accepts. Dropwizard
  has its own format that each product needs a bridge for, and its JMX and
  page outputs are meant to be read by a person, not by a tool.

The maintenance argument: Domibus currently carries Dropwizard plus its own
servlet, reporters (JMX and `statistic.log`) and JMS queue scheduler. All of
them are removed. The JVM figures are handled by the agent and the export by
the collector, leaving less code in Domibus.

## Recommendation

Feasibility is confirmed and the value is demonstrated. Dropwizard is removed
from Domibus and replaced with OTEL tracing; metrics are added only if needed.

First phase:

1. Add tracing on the user message flow, following the recording points of
   the PoC, and record each execution of the measured operations as a span
   carrying the operation name.
2. Link the log lines to the traces: add the trace id to the format of the log
   lines and extend the Logstash parsing to extract it into the same field as
   the trace id of the traces (see objective 3, "Logs"). The log lines keep
   being collected by Logstash and are not sent through OTEL. This was not
   done in the PoC; it needs no Domibus code.
3. Remove Dropwizard and its outputs: the `/domibus/metrics` page, JMX,
   `statistic.log`, the servlet, the reporters and the JMS queue scheduler.
   The statistics are read in the monitoring tool, computed from the traces.

Later, only if needed: add OTEL metrics on the same operations, fed by the
same central piece of code (see "Metrics later, if needed").

The removal of Dropwizard does not depend on the results of objective 2: the
performance tests showed no notable difference with or without Dropwizard
(see objective 2). The performance measurements determine whether sampling is
needed to keep the overhead of tracing acceptable. The log level is not part
of this decision: it does not change the traces, and the log lines are
collected by Logstash, outside OTEL. Without sampling, the first phase is complete: the statistics
computed from the traces are exact. With sampling, metrics have to be added
to keep exact counts and percentiles.

Important note: this is a Domibus-only change. It works without any change
at the trading partners: the Domibus stages are recorded and exported on
their own. Partners, such as the STI, can add OTEL
instrumentation using a no-code approach to enable following the messaging
flow across different environments. This is optional and independent of
Domibus but recommended for better traceability. How the Domibus and STI
traces are linked, and where the link breaks, is described in objective 3
("Linking Domibus and STI traces without changing STI").
