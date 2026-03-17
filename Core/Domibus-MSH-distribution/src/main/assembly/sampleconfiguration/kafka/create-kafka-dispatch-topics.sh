#!/usr/bin/env bash

set -euo pipefail

readonly DEFAULT_DISPATCH_DESTINATION="domibus.internal.dispatch.queue"
readonly DEFAULT_LARGE_MESSAGE_DESTINATION="domibus.internal.largeMessage.queue"
readonly DEFAULT_SPLIT_AND_JOIN_DESTINATION="domibus.internal.splitAndJoin.queue"
readonly DEFAULT_PULL_DESTINATION="domibus.internal.pull.queue"
readonly DEFAULT_PULL_RECEIPT_DESTINATION="domibus.internal.pull.receipt.queue"
readonly DEFAULT_RETENTION_DESTINATION="domibus.internal.retentionMessage.queue"
readonly DEFAULT_EARCHIVE_DESTINATION="domibus.internal.earchive.queue"
readonly DEFAULT_EARCHIVE_NOTIFICATION_DESTINATION="domibus.internal.earchive.notification.queue"
readonly DEFAULT_EARCHIVE_NOTIFICATION_DLQ_DESTINATION="domibus.internal.earchive.notification.dlq"

print_usage() {
    cat <<'EOF'
Usage:
  create-kafka-dispatch-topics.sh --bootstrap-server HOST:PORT --domains DOMAIN1,DOMAIN2 [options]

Creates all Domibus internal Kafka topics needed by the Kafka async listeners, one topic per queue and domain.
The topic naming follows KafkaTopicResolver by stripping any JMS prefix and prepending the domain code:
  domibus.internal.dispatch.queue + blue -> blue.domibus.internal.dispatch.queue
  jms/domibus.internal.dispatch.queue + blue -> blue.domibus.internal.dispatch.queue

Required arguments:
  --bootstrap-server HOST:PORT    Kafka bootstrap server(s)
  --domains DOMAINS               Comma-separated list of domain codes

Optional arguments:
  --domain DOMAIN                 Single domain code; may be specified multiple times
  --dispatch-destination NAME     Domibus dispatch destination; default: domibus.internal.dispatch.queue
  --large-message-destination NAME
                                  Domibus large-message destination; default: domibus.internal.largeMessage.queue
  --split-and-join-destination NAME
                                  Domibus split-and-join destination; default: domibus.internal.splitAndJoin.queue
  --pull-destination NAME         Domibus pull destination; default: domibus.internal.pull.queue
  --pull-receipt-destination NAME Domibus pull-receipt destination; default: domibus.internal.pull.receipt.queue
  --retention-destination NAME    Domibus retention destination; default: domibus.internal.retentionMessage.queue
  --earchive-destination NAME     Domibus eArchive destination; default: domibus.internal.earchive.queue
  --earchive-notification-destination NAME
                                  Domibus eArchive notification destination; default: domibus.internal.earchive.notification.queue
  --earchive-notification-dlq-destination NAME
                                  Domibus eArchive notification DLQ destination; default: domibus.internal.earchive.notification.dlq
  --partitions NUMBER             Topic partitions; default: 1
  --replication-factor NUMBER     Topic replication factor; default: 1
  --command PATH                  kafka-topics command; default: kafka-topics.sh
  --docker-container NAME         Run kafka-topics.sh via docker exec in this container
  --config KEY=VALUE              Topic config; may be specified multiple times
  --dry-run                       Print commands without executing them
  --help                          Show this help

Examples:
  ./create-kafka-dispatch-topics.sh \
    --bootstrap-server localhost:9092 \
    --domains blue,red \
    --docker-container kafka
    --partitions 1 \
    --replication-factor 1

EOF
}

trim() {
    local value="${1:-}"
    value="${value#"${value%%[![:space:]]*}"}"
    value="${value%"${value##*[![:space:]]}"}"
    printf '%s' "$value"
}

fail() {
    echo "ERROR: $*" >&2
    exit 1
}

resolve_base_topic() {
    local destination="$1"
    printf '%s' "${destination##*/}"
}

validate_positive_integer() {
    local value="$1"
    local label="$2"

    case "$value" in
        ''|*[!0-9]*)
            fail "$label must be a positive integer: [$value]"
            ;;
    esac

    if [ "$value" -le 0 ]; then
        fail "$label must be greater than zero: [$value]"
    fi
}

ensure_command_available() {
    local command_path="$1"
    local docker_container="${2:-}"

    if [ -n "$docker_container" ]; then
        command -v docker >/dev/null 2>&1 || fail "docker command not found in PATH"
        return
    fi

    if [[ "$command_path" == */* ]]; then
        [ -x "$command_path" ] || fail "Kafka topics command is not executable: [$command_path]"
        return
    fi

    command -v "$command_path" >/dev/null 2>&1 || fail "Kafka topics command not found in PATH: [$command_path]"
}

contains_value() {
    local value="$1"
    shift

    local existing
    for existing in "$@"; do
        if [ "$existing" = "$value" ]; then
            return 0
        fi
    done
    return 1
}

BOOTSTRAP_SERVER=""
DISPATCH_DESTINATION="$DEFAULT_DISPATCH_DESTINATION"
LARGE_MESSAGE_DESTINATION="$DEFAULT_LARGE_MESSAGE_DESTINATION"
SPLIT_AND_JOIN_DESTINATION="$DEFAULT_SPLIT_AND_JOIN_DESTINATION"
PULL_DESTINATION="$DEFAULT_PULL_DESTINATION"
PULL_RECEIPT_DESTINATION="$DEFAULT_PULL_RECEIPT_DESTINATION"
RETENTION_DESTINATION="$DEFAULT_RETENTION_DESTINATION"
EARCHIVE_DESTINATION="$DEFAULT_EARCHIVE_DESTINATION"
EARCHIVE_NOTIFICATION_DESTINATION="$DEFAULT_EARCHIVE_NOTIFICATION_DESTINATION"
EARCHIVE_NOTIFICATION_DLQ_DESTINATION="$DEFAULT_EARCHIVE_NOTIFICATION_DLQ_DESTINATION"
PARTITIONS="1"
REPLICATION_FACTOR="1"
KAFKA_TOPICS_COMMAND="kafka-topics.sh"
DOCKER_CONTAINER=""
DRY_RUN="false"
DOMAIN_CODES=()
TOPIC_CONFIGS=()

while [ "$#" -gt 0 ]; do
    case "$1" in
        --bootstrap-server)
            [ "$#" -ge 2 ] || fail "Missing value for --bootstrap-server"
            BOOTSTRAP_SERVER="$2"
            shift 2
            ;;
        --domains)
            [ "$#" -ge 2 ] || fail "Missing value for --domains"
            IFS=',' read -r -a PARSED_DOMAINS <<< "$2"
            DOMAIN_CODES+=("${PARSED_DOMAINS[@]}")
            shift 2
            ;;
        --domain)
            [ "$#" -ge 2 ] || fail "Missing value for --domain"
            DOMAIN_CODES+=("$2")
            shift 2
            ;;
        --dispatch-destination)
            [ "$#" -ge 2 ] || fail "Missing value for --dispatch-destination"
            DISPATCH_DESTINATION="$2"
            shift 2
            ;;
        --large-message-destination)
            [ "$#" -ge 2 ] || fail "Missing value for --large-message-destination"
            LARGE_MESSAGE_DESTINATION="$2"
            shift 2
            ;;
        --split-and-join-destination)
            [ "$#" -ge 2 ] || fail "Missing value for --split-and-join-destination"
            SPLIT_AND_JOIN_DESTINATION="$2"
            shift 2
            ;;
        --pull-destination)
            [ "$#" -ge 2 ] || fail "Missing value for --pull-destination"
            PULL_DESTINATION="$2"
            shift 2
            ;;
        --pull-receipt-destination)
            [ "$#" -ge 2 ] || fail "Missing value for --pull-receipt-destination"
            PULL_RECEIPT_DESTINATION="$2"
            shift 2
            ;;
        --retention-destination)
            [ "$#" -ge 2 ] || fail "Missing value for --retention-destination"
            RETENTION_DESTINATION="$2"
            shift 2
            ;;
        --earchive-destination)
            [ "$#" -ge 2 ] || fail "Missing value for --earchive-destination"
            EARCHIVE_DESTINATION="$2"
            shift 2
            ;;
        --earchive-notification-destination)
            [ "$#" -ge 2 ] || fail "Missing value for --earchive-notification-destination"
            EARCHIVE_NOTIFICATION_DESTINATION="$2"
            shift 2
            ;;
        --earchive-notification-dlq-destination)
            [ "$#" -ge 2 ] || fail "Missing value for --earchive-notification-dlq-destination"
            EARCHIVE_NOTIFICATION_DLQ_DESTINATION="$2"
            shift 2
            ;;
        --partitions)
            [ "$#" -ge 2 ] || fail "Missing value for --partitions"
            PARTITIONS="$2"
            shift 2
            ;;
        --replication-factor)
            [ "$#" -ge 2 ] || fail "Missing value for --replication-factor"
            REPLICATION_FACTOR="$2"
            shift 2
            ;;
        --command)
            [ "$#" -ge 2 ] || fail "Missing value for --command"
            KAFKA_TOPICS_COMMAND="$2"
            shift 2
            ;;
        --docker-container)
            [ "$#" -ge 2 ] || fail "Missing value for --docker-container"
            DOCKER_CONTAINER="$2"
            shift 2
            ;;
        --config)
            [ "$#" -ge 2 ] || fail "Missing value for --config"
            TOPIC_CONFIGS+=("$2")
            shift 2
            ;;
        --dry-run)
            DRY_RUN="true"
            shift
            ;;
        --help|-h)
            print_usage
            exit 0
            ;;
        *)
            fail "Unknown argument: [$1]"
            ;;
    esac
done

[ -n "$BOOTSTRAP_SERVER" ] || fail "--bootstrap-server is required"
[ "${#DOMAIN_CODES[@]}" -gt 0 ] || fail "At least one domain must be provided via --domains or --domain"

validate_positive_integer "$PARTITIONS" "Partitions"
validate_positive_integer "$REPLICATION_FACTOR" "Replication factor"
ensure_command_available "$KAFKA_TOPICS_COMMAND" "$DOCKER_CONTAINER"

NORMALIZED_DOMAINS=()
for domain in "${DOMAIN_CODES[@]}"; do
    domain="$(trim "$domain")"
    [ -n "$domain" ] || continue

    if [ "${#NORMALIZED_DOMAINS[@]}" -eq 0 ] || ! contains_value "$domain" "${NORMALIZED_DOMAINS[@]}"; then
        NORMALIZED_DOMAINS+=("$domain")
    fi
done

[ "${#NORMALIZED_DOMAINS[@]}" -gt 0 ] || fail "No valid domain codes were provided"

TOPIC_SPECS=(
    "dispatch|$DISPATCH_DESTINATION"
    "largeMessage|$LARGE_MESSAGE_DESTINATION"
    "splitAndJoin|$SPLIT_AND_JOIN_DESTINATION"
    "pull|$PULL_DESTINATION"
    "pullReceipt|$PULL_RECEIPT_DESTINATION"
    "retention|$RETENTION_DESTINATION"
    "earchive|$EARCHIVE_DESTINATION"
    "earchiveNotification|$EARCHIVE_NOTIFICATION_DESTINATION"
    "earchiveNotificationDlq|$EARCHIVE_NOTIFICATION_DLQ_DESTINATION"
)

echo "Bootstrap server: $BOOTSTRAP_SERVER"
echo "Partitions: $PARTITIONS"
echo "Replication factor: $REPLICATION_FACTOR"
echo "Domains: ${NORMALIZED_DOMAINS[*]}"
if [ -n "$DOCKER_CONTAINER" ]; then
    echo "Kafka container: $DOCKER_CONTAINER"
fi
echo "Topic destinations:"

for topic_spec in "${TOPIC_SPECS[@]}"; do
    IFS='|' read -r topic_label topic_destination <<< "$topic_spec"
    topic_base="$(resolve_base_topic "$topic_destination")"
    [ -n "$topic_base" ] || fail "Could not resolve a base topic from [$topic_label] destination [$topic_destination]"
    echo "  $topic_label: $topic_destination -> $topic_base"
done

for domain in "${NORMALIZED_DOMAINS[@]}"; do
    CREATED_TOPICS=()
    for topic_spec in "${TOPIC_SPECS[@]}"; do
        IFS='|' read -r topic_label topic_destination <<< "$topic_spec"
        topic_base="$(resolve_base_topic "$topic_destination")"
        [ -n "$topic_base" ] || fail "Could not resolve a base topic from [$topic_label] destination [$topic_destination]"

        topic_name="${domain}.${topic_base}"
        if [ "${#CREATED_TOPICS[@]}" -gt 0 ] && contains_value "$topic_name" "${CREATED_TOPICS[@]}"; then
            echo "Skipping duplicate topic [$topic_name] for [$topic_label]"
            continue
        fi
        CREATED_TOPICS+=("$topic_name")

        create_command=()
        if [ -n "$DOCKER_CONTAINER" ]; then
            create_command+=(docker exec -i "$DOCKER_CONTAINER")
        fi
        create_command+=(
            "$KAFKA_TOPICS_COMMAND"
            --bootstrap-server "$BOOTSTRAP_SERVER"
            --create
            --if-not-exists
            --topic "$topic_name"
            --partitions "$PARTITIONS"
            --replication-factor "$REPLICATION_FACTOR"
        )

        if [ "${#TOPIC_CONFIGS[@]}" -gt 0 ]; then
            for topic_config in "${TOPIC_CONFIGS[@]}"; do
                create_command+=(--config "$topic_config")
            done
        fi

        echo "Creating topic [$topic_name] for [$topic_label]"
        if [ "$DRY_RUN" = "true" ]; then
            printf '  %q' "${create_command[@]}"
            printf '\n'
            continue
        fi

        "${create_command[@]}"

        describe_command=()
        if [ -n "$DOCKER_CONTAINER" ]; then
            describe_command+=(docker exec -i "$DOCKER_CONTAINER")
        fi
        describe_command+=("$KAFKA_TOPICS_COMMAND" --bootstrap-server "$BOOTSTRAP_SERVER" --describe --topic "$topic_name")

        "${describe_command[@]}"
    done
done
