# Impact on message exchange performance (DRAFT - measurements not yet done)

This section will hold the measurements of objective 2. The points below were
collected while working on the other objectives and are the inputs for the
measurement plan; the numbers are still missing.

## What has to be measured

- Same load of user messages run twice on the same environment: without the OTEL
  agent, and with the agent and all three signals (traces, metrics, logs)
  exported. Compare throughput (user messages per second) and latency per user
  message (average and slow tail). The run without the agent is also the
  state of users who do not enable OTEL: it shows the cost, expected to be
  negligible, of the instrumentation present in Domibus when nothing is
  exported.
- A third run with only traces and metrics, logs not exported, to isolate the
  cost of log shipping (see below).

## Sampling of traces

If the performance impact under high volume is significant then tracing can be configured to record only a fraction of
the user messages (for example 1 in 10) to limit the overhead in Domibus and
the storage in Elastic. This is called sampling. In the PoC every user message
was recorded.

Consequences to document with the measurements:

- With sampling on, any count or distribution computed from traces (the
  latency histograms, the "user messages in processing" chart, the slowest 5%)
  becomes an estimate, since it is based on the recorded fraction only. Rare
  slow user messages may not be recorded at all.
- Metrics are not affected: they are running totals updated for every user
  message and exported at a fixed interval, so they stay exact at any volume.
  This is the reason to convert the existing Dropwizard timers to OTEL metrics
  instead of relying only on traces.

## Log volume

If the performance test shows that exporting logs has a high impact under high
volume, the first action is to reduce what is shipped. In the demo window (12
minutes) about 139,000 Domibus log lines were exported, of which about 114,000
at debug level. Log lines outnumber trace records by far, so the cost of this
signal depends mostly on the log levels enabled, not on the number of user
messages exchanged.

Possible actions:

- Lower the log level for the loggers that produce the debug volume (the
  Domibus loggers and the security libraries used for signing and encryption).
  In the PoC they were at debug level, which is not the level used in
  production. This reduces the exported volume and the volume written to the
  log file at the same time.
- Export only from a given level upwards (for example info and above) while
  keeping debug in the log file. This keeps the full detail on disk for
  troubleshooting and ships only the lines worth searching centrally. The
  filter is a configuration change in the logging configuration or in the
  agent settings, not a code change.
- Do not export the log lines carrying the security and business markers if
  they are not needed centrally. Today they go to the exporter without any
  filter, as a side effect of the appender being attached at the root of the
  logging configuration.
- As a last resort, disable the log signal entirely and keep only traces and
  metrics. The trace id can be added to the log file format with a small
  change to the log pattern, so a log line can still be found from a trace by
  searching the file.
