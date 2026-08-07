#!/bin/bash
set -e

echo "Preparing Domibus H2 database..."

ensure_domain_keystores() {
    local cfg_root="/domibus/conf/domibus/domains"
    local default_ks_dir="$cfg_root/default/keystores"
    local red_ks_dir="$cfg_root/red/keystores"

    local default_keystore="$default_ks_dir/default-gateway_keystore.jks"
    local default_truststore="$default_ks_dir/default-gateway_truststore.jks"
    local red_keystore="$red_ks_dir/red-gateway_keystore.jks"
    local red_truststore="$red_ks_dir/red-gateway_truststore.jks"

    local store_pass="test123"
    local key_pass="test123"
    local store_type="JKS"

    mkdir -p "$default_ks_dir" "$red_ks_dir"

    if [ ! -f "$default_keystore" ]; then
        echo "Generating default domain keystore..."
        keytool -genkeypair -noprompt \
            -alias blue_gw \
            -keyalg RSA \
            -keysize 2048 \
            -sigalg SHA256withRSA \
            -validity 3650 \
            -dname "CN=blue_gw, OU=Domibus, O=eDelivery, L=Brussels, ST=Brussels, C=BE" \
            -keystore "$default_keystore" \
            -storetype "$store_type" \
            -storepass "$store_pass" \
            -keypass "$key_pass"
    fi

    if [ ! -f "$red_keystore" ]; then
        echo "Generating red domain keystore..."
        keytool -genkeypair -noprompt \
            -alias red_gw \
            -keyalg RSA \
            -keysize 2048 \
            -sigalg SHA256withRSA \
            -validity 3650 \
            -dname "CN=red_gw, OU=Domibus, O=eDelivery, L=Brussels, ST=Brussels, C=BE" \
            -keystore "$red_keystore" \
            -storetype "$store_type" \
            -storepass "$store_pass" \
            -keypass "$key_pass"
    fi

    local tmp_default_cert="/tmp/default-gw.cer"
    local tmp_red_cert="/tmp/red-gw.cer"

    keytool -exportcert -rfc \
        -alias blue_gw \
        -keystore "$default_keystore" \
        -storepass "$store_pass" \
        -file "$tmp_default_cert" >/dev/null

    keytool -exportcert -rfc \
        -alias red_gw \
        -keystore "$red_keystore" \
        -storepass "$store_pass" \
        -file "$tmp_red_cert" >/dev/null

        if ! keytool -list -keystore "$default_truststore" -storetype "$store_type" -storepass "$store_pass" -alias red_gw >/dev/null 2>&1; then
        echo "Updating default domain truststore with red certificate..."
        keytool -importcert -noprompt \
            -alias red_gw \
            -file "$tmp_red_cert" \
            -keystore "$default_truststore" \
            -storetype "$store_type" \
            -storepass "$store_pass" >/dev/null
    fi

        if ! keytool -list -keystore "$red_truststore" -storetype "$store_type" -storepass "$store_pass" -alias blue_gw >/dev/null 2>&1; then
        echo "Updating red domain truststore with default certificate..."
        keytool -importcert -noprompt \
            -alias blue_gw \
            -file "$tmp_default_cert" \
            -keystore "$red_truststore" \
            -storetype "$store_type" \
            -storepass "$store_pass" >/dev/null
    fi

    rm -f "$tmp_default_cert" "$tmp_red_cert"
}

ensure_domain_keystores

H2_URL="jdbc:h2:file:/domibus/conf/domibus/work/domibus_h2_database;MODE=MySQL;DB_CLOSE_DELAY=-1;CASE_INSENSITIVE_IDENTIFIERS=TRUE;NON_KEYWORDS=DAY,VALUE;DATABASE_TO_LOWER=TRUE;DEFAULT_LOCK_TIMEOUT=3000"
H2_CMD=(java -cp /usr/local/tomcat/lib/h2-2.2.224.jar org.h2.tools.Shell -url "$H2_URL" -user sa -password "")

echo "Preparing H2 schemas for multi-tenancy..."
"${H2_CMD[@]}" -sql "CREATE SCHEMA IF NOT EXISTS general_schema; CREATE SCHEMA IF NOT EXISTS domibus; CREATE SCHEMA IF NOT EXISTS red_schema;"

echo "Checking if Domibus DB is already initialized..."
DB_INIT_COUNT=$("${H2_CMD[@]}" -sql "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE UPPER(TABLE_SCHEMA)='DOMIBUS' AND UPPER(TABLE_NAME)='TB_USER';" \
    | awk '/^[0-9]+$/ {v=$1} END {print v+0}')

if [ "$DB_INIT_COUNT" -eq 0 ]; then
    echo "Domibus tables not found. Running H2 initialization scripts from domibus-msh-db jar..."

    TMP_INIT_DIR="/tmp/domibus-db-init"
    rm -rf "$TMP_INIT_DIR"
    mkdir -p "$TMP_INIT_DIR"
    cd "$TMP_INIT_DIR"

    DB_JAR_PATH=$(jar tf /usr/local/tomcat/webapps/domibus.war | grep -E '^WEB-INF/lib/domibus-msh-db-.*\.jar$' | head -n1)
    if [ -z "$DB_JAR_PATH" ]; then
        echo "ERROR: Could not locate domibus-msh-db jar inside domibus.war"
        exit 1
    fi

    jar xf /usr/local/tomcat/webapps/domibus.war "$DB_JAR_PATH"
    jar xf "$DB_JAR_PATH" test-sql-scripts/domibus-h2-multi-tenancy.sql test-sql-scripts/domibus-h2-multi-tenancy-data.sql test-sql-scripts/domibus-h2.sql test-sql-scripts/domibus-h2-data.sql

    GENERAL_SQL="$TMP_INIT_DIR/test-sql-scripts/domibus-h2-multi-tenancy.sql"
    GENERAL_DATA_SQL="$TMP_INIT_DIR/test-sql-scripts/domibus-h2-multi-tenancy-data.sql"
    DOMAIN_SQL="$TMP_INIT_DIR/test-sql-scripts/domibus-h2.sql"
    DOMAIN_DATA_SQL="$TMP_INIT_DIR/test-sql-scripts/domibus-h2-data.sql"

    "${H2_CMD[@]}" -sql "SET SCHEMA general_schema; RUNSCRIPT FROM '$GENERAL_SQL'; RUNSCRIPT FROM '$GENERAL_DATA_SQL';"
    "${H2_CMD[@]}" -sql "SET SCHEMA domibus; RUNSCRIPT FROM '$DOMAIN_SQL'; RUNSCRIPT FROM '$DOMAIN_DATA_SQL';"
    "${H2_CMD[@]}" -sql "SET SCHEMA red_schema; RUNSCRIPT FROM '$DOMAIN_SQL'; RUNSCRIPT FROM '$DOMAIN_DATA_SQL';"

    echo "Domibus H2 initialization scripts executed successfully."
else
    echo "Domibus DB already initialized (TB_USER exists). Skipping schema/data init."
fi

echo "Ensuring REST plugin tables exist in domibus and red_schema..."
"${H2_CMD[@]}" -sql "SET SCHEMA domibus; \
CREATE TABLE IF NOT EXISTS REST_PLUGIN_TB_MESSAGE ( \
ID_PK BIGINT AUTO_INCREMENT PRIMARY KEY, \
MESSAGE_ID VARCHAR(255) NOT NULL UNIQUE, \
MSH_ROLE VARCHAR(20) DEFAULT 'SENDING' NOT NULL, \
MESSAGE_ENTITY_ID BIGINT, \
REST_STATUS VARCHAR(50), \
AUTO_SEND BOOLEAN DEFAULT TRUE, \
VERSION INT DEFAULT 0 NOT NULL, \
CREATION_TIME TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL, \
MODIFICATION_TIME TIMESTAMP, \
SENT_TIME TIMESTAMP, \
SUBMISSION_READY_TIME TIMESTAMP, \
CREATED_BY VARCHAR(255), \
MODIFIED_BY VARCHAR(255)); \
CREATE TABLE IF NOT EXISTS REST_PLUGIN_TB_ATTACHMENT ( \
ID_PK BIGINT AUTO_INCREMENT PRIMARY KEY, \
MESSAGE_FK BIGINT NOT NULL, \
CONTENT_ID VARCHAR(255) NOT NULL, \
CONTENT_TYPE VARCHAR(255), \
CONTENT_STATUS VARCHAR(50), \
CONTENT_STATUS_DETAIL VARCHAR(1024), \
CONTENT_REF VARCHAR(1024), \
FILENAME VARCHAR(512), \
CONTENT_SIZE BIGINT, \
UPLOAD_START_TIME TIMESTAMP, \
UPLOAD_COMPLETE_TIME TIMESTAMP, \
DOWNLOAD_START_TIME TIMESTAMP, \
DOWNLOAD_COMPLETE_TIME TIMESTAMP, \
DOWNLOADED_BY_USER VARCHAR(255), \
CONSTRAINT FK_REST_ATTACHMENT_MESSAGE FOREIGN KEY (MESSAGE_FK) REFERENCES REST_PLUGIN_TB_MESSAGE(ID_PK) ON DELETE CASCADE);"

"${H2_CMD[@]}" -sql "SET SCHEMA domibus; \
ALTER TABLE REST_PLUGIN_TB_MESSAGE ADD COLUMN IF NOT EXISTS MSH_ROLE VARCHAR(20) DEFAULT 'SENDING' NOT NULL; \
ALTER TABLE REST_PLUGIN_TB_MESSAGE ADD COLUMN IF NOT EXISTS VERSION INT DEFAULT 0 NOT NULL; \
ALTER TABLE REST_PLUGIN_TB_MESSAGE ADD COLUMN IF NOT EXISTS SUBMISSION_READY_TIME TIMESTAMP; \
ALTER TABLE REST_PLUGIN_TB_ATTACHMENT ADD COLUMN IF NOT EXISTS FILENAME VARCHAR(512); \
ALTER TABLE REST_PLUGIN_TB_ATTACHMENT ADD COLUMN IF NOT EXISTS CONTENT_SIZE BIGINT; \
ALTER TABLE REST_PLUGIN_TB_ATTACHMENT ADD COLUMN IF NOT EXISTS DOWNLOADED_BY_USER VARCHAR(255);"

"${H2_CMD[@]}" -sql "SET SCHEMA domibus; \
UPDATE REST_PLUGIN_TB_ATTACHMENT SET CONTENT_SIZE=SIZE WHERE CONTENT_SIZE IS NULL AND SIZE IS NOT NULL;" || true

"${H2_CMD[@]}" -sql "SET SCHEMA red_schema; \
CREATE TABLE IF NOT EXISTS REST_PLUGIN_TB_MESSAGE ( \
ID_PK BIGINT AUTO_INCREMENT PRIMARY KEY, \
MESSAGE_ID VARCHAR(255) NOT NULL UNIQUE, \
MSH_ROLE VARCHAR(20) DEFAULT 'SENDING' NOT NULL, \
MESSAGE_ENTITY_ID BIGINT, \
REST_STATUS VARCHAR(50), \
AUTO_SEND BOOLEAN DEFAULT TRUE, \
VERSION INT DEFAULT 0 NOT NULL, \
CREATION_TIME TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL, \
MODIFICATION_TIME TIMESTAMP, \
SENT_TIME TIMESTAMP, \
SUBMISSION_READY_TIME TIMESTAMP, \
CREATED_BY VARCHAR(255), \
MODIFIED_BY VARCHAR(255)); \
CREATE TABLE IF NOT EXISTS REST_PLUGIN_TB_ATTACHMENT ( \
ID_PK BIGINT AUTO_INCREMENT PRIMARY KEY, \
MESSAGE_FK BIGINT NOT NULL, \
CONTENT_ID VARCHAR(255) NOT NULL, \
CONTENT_TYPE VARCHAR(255), \
CONTENT_STATUS VARCHAR(50), \
CONTENT_STATUS_DETAIL VARCHAR(1024), \
CONTENT_REF VARCHAR(1024), \
FILENAME VARCHAR(512), \
CONTENT_SIZE BIGINT, \
UPLOAD_START_TIME TIMESTAMP, \
UPLOAD_COMPLETE_TIME TIMESTAMP, \
DOWNLOAD_START_TIME TIMESTAMP, \
DOWNLOAD_COMPLETE_TIME TIMESTAMP, \
DOWNLOADED_BY_USER VARCHAR(255), \
CONSTRAINT FK_REST_ATTACHMENT_MESSAGE FOREIGN KEY (MESSAGE_FK) REFERENCES REST_PLUGIN_TB_MESSAGE(ID_PK) ON DELETE CASCADE);"

"${H2_CMD[@]}" -sql "SET SCHEMA red_schema; \
ALTER TABLE REST_PLUGIN_TB_MESSAGE ADD COLUMN IF NOT EXISTS MSH_ROLE VARCHAR(20) DEFAULT 'SENDING' NOT NULL; \
ALTER TABLE REST_PLUGIN_TB_MESSAGE ADD COLUMN IF NOT EXISTS VERSION INT DEFAULT 0 NOT NULL; \
ALTER TABLE REST_PLUGIN_TB_MESSAGE ADD COLUMN IF NOT EXISTS SUBMISSION_READY_TIME TIMESTAMP; \
ALTER TABLE REST_PLUGIN_TB_ATTACHMENT ADD COLUMN IF NOT EXISTS FILENAME VARCHAR(512); \
ALTER TABLE REST_PLUGIN_TB_ATTACHMENT ADD COLUMN IF NOT EXISTS CONTENT_SIZE BIGINT; \
ALTER TABLE REST_PLUGIN_TB_ATTACHMENT ADD COLUMN IF NOT EXISTS DOWNLOADED_BY_USER VARCHAR(255);"

"${H2_CMD[@]}" -sql "SET SCHEMA red_schema; \
UPDATE REST_PLUGIN_TB_ATTACHMENT SET CONTENT_SIZE=SIZE WHERE CONTENT_SIZE IS NULL AND SIZE IS NOT NULL;" || true

"${H2_CMD[@]}" -sql "SET SCHEMA domibus; \
CREATE TABLE IF NOT EXISTS REST_PLUGIN_TB_RESEND_REQUEST ( \
ID_PK BIGINT AUTO_INCREMENT PRIMARY KEY, \
MESSAGE_ENTITY_ID BIGINT NOT NULL, \
PROCESSING_TYPE VARCHAR(20), \
MESSAGE_STATUS VARCHAR(50), \
CREATED_AT TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL, \
ERROR_DETAIL VARCHAR(4000), \
CONSTRAINT FK_RESEND_REQUEST_MESSAGE FOREIGN KEY (MESSAGE_ENTITY_ID) REFERENCES REST_PLUGIN_TB_MESSAGE(ID_PK) ON DELETE CASCADE); \
CREATE INDEX IF NOT EXISTS IDX_RESEND_REQ_MSG ON REST_PLUGIN_TB_RESEND_REQUEST(MESSAGE_ENTITY_ID); \
CREATE INDEX IF NOT EXISTS IDX_RESEND_REQ_CREATED ON REST_PLUGIN_TB_RESEND_REQUEST(CREATED_AT DESC);"

"${H2_CMD[@]}" -sql "SET SCHEMA red_schema; \
CREATE TABLE IF NOT EXISTS REST_PLUGIN_TB_RESEND_REQUEST ( \
ID_PK BIGINT AUTO_INCREMENT PRIMARY KEY, \
MESSAGE_ENTITY_ID BIGINT NOT NULL, \
PROCESSING_TYPE VARCHAR(20), \
MESSAGE_STATUS VARCHAR(50), \
CREATED_AT TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL, \
ERROR_DETAIL VARCHAR(4000), \
CONSTRAINT FK_RESEND_REQUEST_MESSAGE FOREIGN KEY (MESSAGE_ENTITY_ID) REFERENCES REST_PLUGIN_TB_MESSAGE(ID_PK) ON DELETE CASCADE); \
CREATE INDEX IF NOT EXISTS IDX_RESEND_REQ_MSG ON REST_PLUGIN_TB_RESEND_REQUEST(MESSAGE_ENTITY_ID); \
CREATE INDEX IF NOT EXISTS IDX_RESEND_REQ_CREATED ON REST_PLUGIN_TB_RESEND_REQUEST(CREATED_AT DESC);"

"${H2_CMD[@]}" -sql "SET SCHEMA domibus; \
CREATE TABLE IF NOT EXISTS REST_PLUGIN_TB_PUSH_LOG ( \
ID_PK BIGINT AUTO_INCREMENT PRIMARY KEY, \
CREATION_TIME TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL, \
MODIFICATION_TIME TIMESTAMP, \
CREATED_BY VARCHAR(255), \
MODIFIED_BY VARCHAR(255), \
MESSAGE_ID VARCHAR(255) NOT NULL, \
MESSAGE_IDS VARCHAR(1000), \
MESSAGE_ENTITY_ID BIGINT NOT NULL, \
FINAL_RECIPIENT VARCHAR(255), \
ORIGINAL_SENDER VARCHAR(255), \
BACKEND_MESSAGE_STATUS VARCHAR(50), \
MESSAGE_STATUS VARCHAR(50), \
FROM_MESSAGE_STATUS VARCHAR(50), \
BACKEND_MESSAGE_TYPE VARCHAR(50), \
RULE_NAME VARCHAR(255), \
SENT TIMESTAMP, \
FAILED TIMESTAMP, \
SEND_ATTEMPTS INT, \
SEND_ATTEMPTS_MAX INT, \
NEXT_ATTEMPT TIMESTAMP, \
SCHEDULED BOOLEAN, \
MARK_AS_DOWNLOADED BOOLEAN);"

"${H2_CMD[@]}" -sql "SET SCHEMA red_schema; \
CREATE TABLE IF NOT EXISTS REST_PLUGIN_TB_PUSH_LOG ( \
ID_PK BIGINT AUTO_INCREMENT PRIMARY KEY, \
CREATION_TIME TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL, \
MODIFICATION_TIME TIMESTAMP, \
CREATED_BY VARCHAR(255), \
MODIFIED_BY VARCHAR(255), \
MESSAGE_ID VARCHAR(255) NOT NULL, \
MESSAGE_IDS VARCHAR(1000), \
MESSAGE_ENTITY_ID BIGINT NOT NULL, \
FINAL_RECIPIENT VARCHAR(255), \
ORIGINAL_SENDER VARCHAR(255), \
BACKEND_MESSAGE_STATUS VARCHAR(50), \
MESSAGE_STATUS VARCHAR(50), \
FROM_MESSAGE_STATUS VARCHAR(50), \
BACKEND_MESSAGE_TYPE VARCHAR(50), \
RULE_NAME VARCHAR(255), \
SENT TIMESTAMP, \
FAILED TIMESTAMP, \
SEND_ATTEMPTS INT, \
SEND_ATTEMPTS_MAX INT, \
NEXT_ATTEMPT TIMESTAMP, \
SCHEDULED BOOLEAN, \
MARK_AS_DOWNLOADED BOOLEAN);"
echo "Ensuring FS plugin data directories exist..."
mkdir -p /domibus/fs_plugin_data/blue/IN /domibus/fs_plugin_data/blue/OUT /domibus/fs_plugin_data/blue/SENT \
         /domibus/fs_plugin_data/red/IN /domibus/fs_plugin_data/red/OUT /domibus/fs_plugin_data/red/SENT

cd /
exec catalina.sh run
