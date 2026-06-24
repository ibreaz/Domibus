This folder contains dashboards exported from Kibana v 8.19.12

Eg.
curl -sk -u elastic:changeme \
-X POST "https://localhost:5601/api/saved_objects/_export" \
-H "kbn-xsrf: true" -H "Content-Type: application/json" \
-d '{"objects":[{"type":"dashboard","id":"77092076-6ff5-4e12-b650-f4eab59488dd"}],"includeReferencesDeep":true}' \
-o Core/Domibus-MSH/src/main/resources/kibana_dashboards/dashboards.ndjson

To restore it on another instance:

curl -sk -u elastic:changeme \
-X POST "https://localhost:5601/api/saved_objects/_import?overwrite=true" \
-H "kbn-xsrf: true" \
--form file=@Core/Domibus-MSH/src/main/resources/kibana_dashboards/dashboards.ndjson
