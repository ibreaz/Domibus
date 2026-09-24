# Feasibility and value of replacing Dropwizard with OpenTelemetry

This section answers the last objective of the PoC: is it feasible to replace
the Dropwizard metrics currently implemented in Domibus with OpenTelemetry
(OTEL), and is it worth doing. It builds on the previous sections and does not
repeat them: the end-to-end visualization (objective 1) and the categories of
telemetry (objective 3) are the evidence for the value; the performance
measurements (objective 2) are the missing input for the final decision.

## What Dropwizard provides today

As documented in the administration guide (Domibus statistics), Dropwizard
gives administrators:

- JVM figures: memory, garbage collection, thread pools.
- The number of messages in the JMS queues, refreshed periodically.
- Timers and counters on a documented list of operations (for example the
  deletion of batches of user messages, signal messages, receipts and error
  logs). A timer gives the number of executions, the average duration and the
  slow percentiles (p95, p99).
- Three ways to read them: the `/domibus/metrics` page, JMX (off by
  default and discouraged in production by the administration guide), and a
  periodic dump in the log file.
- A health check page under the same address, which is empty: Domibus
  registers no health checks.

All of these are aggregated figures per operation. None of them refers to a
particular user message.

## Feasibility

### The replacement is possible, the export is optional

Dropwizard can be replaced entirely and OTEL would become the only instrumentation. What stays optional is the export.
Some users will not want to run a collector and a monitoring tool (Elastic or
another) next to Domibus, and the design accounts for that:

- Domibus is instrumented with OTEL in all cases, but nothing is exported
  until the user enables it (by attaching the agent or configuring the SDK).
  When it is not enabled, the instrumentation does nothing; its cost is
  expected to be negligible and is measured in objective 2.
- Traces and logs via OTEL only exist for users who run a receiving tool.
- The `/domibus/metrics` page stays, for all users, fed by Domibus code from
  the same measurements that feed the OTEL metrics. Whether it keeps exactly
  the content it has today is still to be decided: the counts are available
  as they are, but the averages and percentiles need code of their own (see
  below) and a simpler page may be preferred. This is one of the open points
  listed at the end of this section.
- Metrics can also be exposed on a page in a standard text format (Prometheus
  format), readable by any tool or a person. That page shows the raw counts,
  not averages or percentiles. Whether it covers the current uses of JMX is
  one of the open points listed at the end of this section.

### Every element has an OTEL equivalent

| Dropwizard today | With OTEL |
|---|---|
| JVM memory, garbage collection, threads | Exported by the Java agent; already visible in the PoC without Domibus code |
| JMS queue counts | Converted to an OTEL gauge; Domibus keeps computing the value, only the export changes |
| Timers and counters on operations | Converted to OTEL histograms and counters. Example: the timer `deleteMessages` on the deletion of user messages becomes the histogram `deleteMessages.duration` (the number executions per duration bucket) and the counter `deleteMessages.count` (how many executions) |
| `/domibus/metrics` page, JMX, log dump | The page stays, fed by Domibus code instead of Dropwizard (see below); OTEL export is added next to it; JMX: the use cases are to be identified and their replacement verified, for example by exposing the metrics in Prometheus format (see open points); the log dump is dropped unless a user asks for it |
| Health check page | Empty today; dropped without loss. Health can be watched instead through alerts defined in the monitoring tool on the OTEL data |

### The operations list does not change

In the code, each operation to measure is marked with an annotation that
carries its name (`deleteMessages` on the deletion of user messages, and so on). The table in the Administration Guide section on Metrics is that list. One
central piece of code handles the annotations and feeds Dropwizard. The replacement
changes only that central piece; the annotations and their names stay, so the
documented list stays valid and plugins that use the same marks are not
affected.

### The possible piece of new code: averages and percentiles

Dropwizard keeps in memory a sample of recent individual durations of each
operation, and computes the average and the percentiles (p95, p99) from it,
inside Domibus. An OTEL histogram works differently: it does not keep the
individual durations; on each execution it adds one to the range the duration
falls into ("0-10 ms: 120 executions, 10-50 ms: 340, 50-100 ms: 12, ...") and
exports those counts. The monitoring tool computes averages and percentiles
from the counts, for any time range and any filter.

Since the OTEL export is optional, Domibus cannot rely on a monitoring tool to
compute these figures. If the `/domibus/metrics` page keeps its averages and
percentiles, the code that computes them is the one piece that has to be
written to replace what Dropwizard did; a small sliding sample of durations
per operation, the same principle Dropwizard uses, is one way to do it. If the
page is simplified to the counts, no such code is needed. Either way the OTEL
histogram is fed from the same measurement, so users with a monitoring tool
get the full figures.

### What the PoC validated and what is an estimate

- Validated: the figures Dropwizard produces can be obtained from OTEL data.
  The latency distributions, the count of user messages in processing and the
  slow tail are shown in the PoC dashboards. The JVM figures are exported by
  the agent.
- Validated: OTEL runs on WebLogic with the agent, and WildFly ships OTEL
  support out of the box. Tomcat was tested with the same agent.
- Open: the conversion of the existing timers and counters was not done in
  the PoC. It is a contained change in one place of the code, with the
  operations list untouched, plus the percentile computation described above
  if the page keeps it. The risk is low: the operations and their counts stay,
  and what the page shows beyond them is a decision to take, not a technical
  obstacle.

Feasibility conclusion: replacing Dropwizard with OTEL is feasible with a
limited and low-risk change, and without loss of what administrators have
today.

## Value

Replacing Dropwizard only to obtain the same figures would not be worth a
change. The value is in what OTEL adds, shown in objectives 1 and 3. It
materializes for the users who enable OTEL and run a monitoring tool; the
others keep what they have today, unchanged:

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
- Log lines linked to the trace of their user message.
- One standard export that every major monitoring product accepts. Dropwizard
  has its own format that each product needs a bridge for, and its JMX and
  page outputs are meant to be read by a person, not by a tool.

There is also a maintenance argument: Domibus currently carries Dropwizard
plus its own servlet, reporters and JMS queue scheduler. With OTEL, the JVM
part is handled by the agent and the export by the collector, leaving less
code in Domibus.

## Recommendation

Feasibility is confirmed and the value is demonstrated. The recommendation is
to replace Dropwizard with OTEL in two steps:

1. Convert the existing timers, counters and queue gauges to OTEL metrics,
   and keep the `/domibus/metrics` page, fed by Domibus code. Whether the
   page keeps its averages and percentiles or is simplified to the counts is
   an open point (see below). The operations list and the counts stay the
   same for administrators, whether they enable OTEL or not.
2. Add tracing on the user message flow, following the recording points of the
   PoC, and put the trace id on the log lines, either through the OTEL
   appender or in the existing log files (see objective 3, "Two ways to link
   the log lines to the traces"). This is where the value listed above comes
   from.

The decision to proceed should wait for the results of objective 2. The
performance measurements determine the sampling rate and the log level that
keep the overhead acceptable, and therefore which of the PoC dashboards stay
exact in production. If the overhead of step 2 turned out to be too high,
step 1 alone would still be a sound change: exact metrics, standard export,
less code, and the door open for tracing later.

Important note: this is a Domibus-only change. Both steps work
without any change at the trading partners: the Domibus stages are recorded
and exported on their own. Partners, such as the STI mock in this PoC, can add OTEL instrumentation 
using a no-code approach to enable following the messaging flow across different environments.
This is optional and independent of Domibus but recommended for better traceability.
How the Domibus and STI traces are linked, and where the link breaks, is described in
objective 3 ("Linking Domibus and STI traces without changing STI").

Open points to close before implementation:

- Decide what the `/domibus/metrics` page keeps: the same content as today
  (which needs Domibus code for the averages and percentiles) or a simpler
  page with the counts only. How the percentiles are computed, if kept, is
  part of this decision.
- Identify the use cases for JMX with Dropwizard today and verify how they can
  be replaced, for example by exposing the metrics in Prometheus format.
