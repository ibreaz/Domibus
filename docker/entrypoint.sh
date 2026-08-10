#!/bin/bash
set -e

echo "========================================"
echo "Domibus + REST Plugin Test Container"
echo "Database: H2 (file-based for testing)"
echo "========================================"

# Verify H2 configuration
echo "Using H2 database at: /domibus/data/domibus"
echo "Config location: $DOMIBUS_CONFIG_LOCATION"
echo "REST Plugin: Pre-installed in WAR"

echo "========================================"
echo "Starting Domibus..."
echo "========================================"

# Start Tomcat (foreground)
exec "$@"
