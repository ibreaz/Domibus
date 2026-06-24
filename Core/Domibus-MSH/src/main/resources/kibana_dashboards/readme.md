This folder contains dashboards exported from Kibana v 8.19.12.

The commands below are run from the repository root. Adjust the host,
credentials (`elastic:changeme`) and dashboard id to your environment.

## Export (backup a dashboard with all its dependencies)

`includeReferencesDeep` pulls in everything the dashboard needs (data views,
etc.). Panels added "by value" (ES|QL, Lens) are stored inside the dashboard
object itself, so they travel with it automatically.

    curl -sk -u elastic:changeme \
    -X POST "https://localhost:5601/api/saved_objects/_export" \
    -H "kbn-xsrf: true" -H "Content-Type: application/json" \
    -d '{"objects":[{"type":"dashboard","id":"77092076-6ff5-4e12-b650-f4eab59488dd"}],"includeReferencesDeep":true}' \
    -o Core/Domibus-MSH/src/main/resources/kibana_dashboards/dashboards.ndjson

The last line of the resulting `.ndjson` is an export summary, e.g.
`{"exportedCount":2,"missingRefCount":0,...}`. A `missingRefCount` of 0 means
the backup is self-contained.

## Restore (import on another instance)

    curl -sk -u elastic:changeme \
    -X POST "https://localhost:5601/api/saved_objects/_import?overwrite=true" \
    -H "kbn-xsrf: true" \
    --form file=@Core/Domibus-MSH/src/main/resources/kibana_dashboards/dashboards.ndjson

## Current contents (`dashboards.ndjson`)

- `dashboard` `77092076-6ff5-4e12-b650-f4eab59488dd` — "Slowest 5% -
  Outgoing_user_message + ReceiveMessage" (two by-value panels: ES|QL + Lens)
- `index-pattern` `apm_static_data_view_id_default` — the APM data view the
  panels query (the dashboard's only external reference)
