package eu.domibus.core.property;

import eu.domibus.api.property.ComposableChildrenPattern;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.DomibusPropertyMetadata.Type;
import eu.domibus.api.property.DomibusPropertyMetadata.Usage;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.Module;
import eu.domibus.plugin.environment.DomibusEnvironmentConstants;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Property metadata holder class of core properties (common to all servers)
 *
 * @author Ion Perpegel
 * @since 4.2
 */
@Service
public class CorePropertyMetadataManagerImpl implements DomibusPropertyMetadataManagerSPI {

    private static final String DOMIBUS_PAYLOAD_ASYNC_DOWNLOAD_MAX_IN_FLIGHT = "domibus.payload.async.download.maxInFlight";
    private static final String DOMIBUS_PAYLOAD_ASYNC_DOWNLOAD_CONNECT_TIMEOUT = "domibus.payload.async.download.connectTimeout";
    private static final String DOMIBUS_PAYLOAD_ASYNC_DOWNLOAD_READ_TIMEOUT = "domibus.payload.async.download.readTimeout";
    private static final String DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC_PLACEHOLDER = "[mpcName]";
    private static final String DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC_TEMPLATE =
            DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC + "." + DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC_PLACEHOLDER;
    private static final String DOMIBUS_PROPERTY_VAULT_PROPERTY_PLACEHOLDER = "[propertyKey]";
    private static final String DOMIBUS_PROPERTY_VAULT_PROPERTY_TEMPLATE =
            DOMIBUS_PROPERTY_VAULT_PROPERTY + "." + DOMIBUS_PROPERTY_VAULT_PROPERTY_PLACEHOLDER;
    private static final String DOMIBUS_PROPERTY_VAULT_CREDENTIALS_PLACEHOLDER = "[credentialKey]";
    private static final String DOMIBUS_PROPERTY_VAULT_CREDENTIALS_TEMPLATE =
            DOMIBUS_PROPERTY_VAULT_CREDENTIALS + "." + DOMIBUS_PROPERTY_VAULT_CREDENTIALS_PLACEHOLDER;
    private static final String DOMIBUS_SECURITY_PROFILE_PLACEHOLDER = "[profileName]";
    private static final String DOMIBUS_DISPATCHER_PRIORITY_PLACEHOLDER = "[ruleName]";

    private static final String DOMIBUS_RATE_LIMITER_RULE_PROPERTY_PLACEHOLDER = "[ruleProperty]";

    private static final String DOMIBUS_RATE_LIMITER_RULE_NAME_PLACEHOLDER = "[ruleName]";

    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_PLACEHOLDER = "[jpaPropertyKey]";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_TEMPLATE =
            DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY + "." + DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_PLACEHOLDER;
    private static final String DOMIBUS_ALERT_MAIL_PROPERTY_PLACEHOLDER = "[mailProperty]";
    private static final String DOMIBUS_ALERT_MAIL_PROPERTY_TEMPLATE =
            DOMIBUS_ALERT_MAIL + "." + DOMIBUS_ALERT_MAIL_PROPERTY_PLACEHOLDER;
    private static final String DOMIBUS_ALERT_MAIL_CHILD_SENDING_ACTIVE = "sending.active";
    private static final String DOMIBUS_ALERT_MAIL_CHILD_SMTP_STARTTLS_ENABLE = "smtp.starttls.enable";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_GLOBALLY_QUOTED_IDENTIFIERS = "hibernate.globally_quoted_identifiers";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_JDBC_BATCH_SIZE = "hibernate.jdbc.batch_size";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_FORMAT_SQL = "hibernate.format_sql";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_SHOW_SQL = "hibernate.show_sql";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_USE_SQL_COMMENTS = "hibernate.use_sql_comments";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_HBM2DDL_AUTO = "hibernate.hbm2ddl.auto";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_ORDER_INSERTS = "hibernate.order_inserts";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_ORDER_UPDATES = "hibernate.order_updates";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_CONNECTION_PROVIDER_DISABLES_AUTOCOMMIT = "hibernate.connection.provider_disables_autocommit";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_CACHE_USE_QUERY_CACHE = "hibernate.cache.use_query_cache";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_CACHE_USE_SECOND_LEVEL_CACHE = "hibernate.cache.use_second_level_cache";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_CACHE_REGION_FACTORY_CLASS = "hibernate.cache.region.factory_class";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_CACHE_INFINISPAN_CFG = "hibernate.cache.infinispan.cfg";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_CACHE_KEYS_FACTORY = "hibernate.cache.keys_factory";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_CACHE_GENERATE_STATISTICS = "hibernate.cache.generate_statistics";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_CACHE_DEFAULT_CACHE_CONCURRENCY_STRATEGY = "hibernate.cache.default_cache_concurrency_strategy";
    private static final String DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_JAVAX_CACHE_MISSING_CACHE_STRATEGY = "hibernate.javax.cache.missing_cache_strategy";

    private final Map<String, DomibusPropertyMetadata> knownProperties;

    public CorePropertyMetadataManagerImpl() {
        this.knownProperties = buildKnownProperties();
    }

    private Map<String, DomibusPropertyMetadata> buildKnownProperties() {
        DomibusPropertyMetadata securityProfilePropertyMetadata =
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_PROFILE, Module.MSH, true, Usage.DOMAIN, true, false, false, true);
        securityProfilePropertyMetadata.setComposableChildrenPattern(ComposableChildrenPattern.TEMPLATE_KEYED_CHILDREN);

        DomibusPropertyMetadata rateLimiterRulePropertyMetadata =
                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_RULE, Module.MSH, true, Usage.DOMAIN, true, true, false, true);
        // Rule descriptions and dotted option names retain the same domain/fallback metadata.
        rateLimiterRulePropertyMetadata.setComposableChildrenPattern(ComposableChildrenPattern.DIRECT_LEAF_TEMPLATE);

        DomibusPropertyMetadata entityManagerFactoryJpaPropertyMetadata =
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY, Type.CLASS, Module.MSH, true, Usage.GLOBAL, false, false, false, true);
        entityManagerFactoryJpaPropertyMetadata.setComposableChildrenPattern(ComposableChildrenPattern.DIRECT_LEAF_TEMPLATE);

        DomibusPropertyMetadata dispatcherPriorityPropertyMetadata =
                new DomibusPropertyMetadata(DOMIBUS_DISPATCHER_PRIORITY, Module.MSH, true, Usage.DOMAIN, false, false, false, true);
        dispatcherPriorityPropertyMetadata.setComposableChildrenPattern(ComposableChildrenPattern.TEMPLATE_KEYED_CHILDREN);

        DomibusPropertyMetadata alertMailPropertyMetadata =
                new DomibusPropertyMetadata(DOMIBUS_ALERT_MAIL, Type.STRING, Module.MSH, true, Usage.DOMAIN_AND_SUPER, true, true, false, true);
        alertMailPropertyMetadata.setComposableChildrenPattern(ComposableChildrenPattern.DIRECT_LEAF_TEMPLATE);

        DomibusPropertyMetadata pullRequestSendPerJobCyclePerMpcPropertyMetadata =
                new DomibusPropertyMetadata(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, Type.NUMERIC, Module.MSH, true, Usage.DOMAIN, true, true, false, true);
        pullRequestSendPerJobCyclePerMpcPropertyMetadata.setComposableChildrenPattern(ComposableChildrenPattern.DIRECT_LEAF_TEMPLATE);

        DomibusPropertyMetadata vaultPropertyMetadata =
                new DomibusPropertyMetadata(DOMIBUS_PROPERTY_VAULT_PROPERTY, Type.STRING, Module.MSH, true, Usage.GLOBAL_AND_DOMAIN, true, true, false, true);
        vaultPropertyMetadata.setComposableChildrenPattern(ComposableChildrenPattern.DIRECT_LEAF_TEMPLATE);

        DomibusPropertyMetadata vaultCredentialsPropertyMetadata =
                new DomibusPropertyMetadata(DOMIBUS_PROPERTY_VAULT_CREDENTIALS, Type.PASSWORD, Module.MSH, true, Usage.GLOBAL_AND_DOMAIN, true, true, false, true);
        vaultCredentialsPropertyMetadata.setComposableChildrenPattern(ComposableChildrenPattern.DIRECT_LEAF_TEMPLATE);

        DomibusPropertyMetadata securityProfileSignPasswordPropertyMetadata =
                createEncryptedChildMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_SIGN_PASSWORD), Type.PASSWORD, securityProfilePropertyMetadata);

        DomibusPropertyMetadata securityProfileDecryptPasswordPropertyMetadata =
                createEncryptedChildMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_DECRYPT_PASSWORD), Type.PASSWORD, securityProfilePropertyMetadata);

        return Arrays.stream(new DomibusPropertyMetadata[]{
                //read-only properties
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DomibusEnvironmentConstants.DOMIBUS_ENVIRONMENT_SERVER_NAME, Type.STRING),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_CONFIG_LOCATION, Type.URI),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_DEPLOYMENT_CLUSTERED, Type.BOOLEAN),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_CLUSTER_NODE_ID_LENGTH, Type.POSITIVE_INTEGER),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_SCHEDULER_BOOTSTRAP_SYNCHRONIZED, Type.BOOLEAN),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_SYNCHRONIZATION_TIMEOUT, Type.NUMERIC),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_DATABASE_GENERAL_SCHEMA),

                new DomibusPropertyMetadata(DOMIBUS_SECURITY_KEY_PRIVATE_PASSWORD, Type.PASSWORD, true, Usage.DOMAIN, false, true),

                new DomibusPropertyMetadata(DOMIBUS_DATABASE_SCHEMA, false, Usage.DOMAIN, false),

                entityManagerFactoryJpaPropertyMetadata,
                new DomibusPropertyMetadata(DOMIBUS_CXF_CACHED_OUTPUT_STREAM_CLEANER_DELAY, Type.NUMERIC, Usage.GLOBAL, false),

                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_ENTITY_MANAGER_FACTORY_PACKAGES_TO_SCAN, Type.CLASS),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_CONNECTION_DRIVER_CLASS, Type.CLASS, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_JDBC_FETCH, Type.NUMERIC, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_DIALECT, Type.CLASS, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_ID_NEW_GENERATOR_MAPPINGS, Type.BOOLEAN, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_FORMAT_SQL, Type.BOOLEAN, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_SHOW_SQL, Type.BOOLEAN, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_USE_SQL_COMMENTS, Type.BOOLEAN, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_GLOBALLY_QUOTED_IDENTIFIERS, Type.BOOLEAN, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_JDBC_BATCH_SIZE, Type.NUMERIC, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_HBM2DDL_AUTO, Type.STRING, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_ORDER_INSERTS, Type.BOOLEAN, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_ORDER_UPDATES, Type.BOOLEAN, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_CONNECTION_PROVIDER_DISABLES_AUTOCOMMIT, Type.BOOLEAN, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_CACHE_USE_QUERY_CACHE, Type.BOOLEAN, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_CACHE_USE_SECOND_LEVEL_CACHE, Type.BOOLEAN, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_CACHE_REGION_FACTORY_CLASS, Type.STRING, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_CACHE_INFINISPAN_CFG, Type.STRING, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_CACHE_KEYS_FACTORY, Type.CLASS, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_CACHE_GENERATE_STATISTICS, Type.BOOLEAN, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_CACHE_DEFAULT_CACHE_CONCURRENCY_STRATEGY, Type.STRING, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_CHILD_HIBERNATE_JAVAX_CACHE_MISSING_CACHE_STRATEGY, Type.STRING, entityManagerFactoryJpaPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_TEMPLATE, Type.STRING, Module.MSH, false, Usage.GLOBAL, false, false, false, false),

                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_ENCRYPTION_ACTIVE, Type.BOOLEAN, false, Usage.GLOBAL_AND_DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_ENCRYPTION_PROPERTIES, false, Usage.GLOBAL_AND_DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_ENCRYPTION_KEY_LOCATION, Type.URI, false, Usage.GLOBAL_AND_DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_PROPERTIES_PASSWORD_VIEW_ALLOW, Type.BOOLEAN, false, Usage.GLOBAL_AND_DOMAIN, true),

                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_JMS_CONNECTION_FACTORY_SESSION_CACHE_SIZE, Type.NUMERIC),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_JMS_QUEUE_PULL, Type.JNDI),

                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_JMS_QUEUE_ALERT, Type.JNDI),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_TASK_EXECUTOR_CORE_POOL_SIZE, Type.NUMERIC),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_TASK_EXECUTOR_MAX_POOL_SIZE, Type.NUMERIC),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_TASK_EXECUTOR_QUEUE_CAPACITY, Type.NUMERIC),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_TASK_EXECUTOR_KEEP_ALIVE_SECONDS, Type.NUMERIC),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(QUARTZ_TASK_EXECUTOR_THREAD_COUNT, Type.NUMERIC),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_MSH_TASK_EXECUTOR_THREAD_COUNT, Type.NUMERIC),


                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_ALERT_QUEUE_CONCURRENCY, Type.CONCURRENCY),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(COMPRESSION_BLACKLIST),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_INTERNAL_QUEUE_CONCURENCY, Type.CONCURRENCY),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_JMS_INTERNAL_COMMAND_CONCURENCY, Type.CONCURRENCY),

                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_METRICS_JMX_REPORTER_ENABLE, Type.BOOLEAN),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_METRICS_SLF4J_REPORTER_ENABLE, Type.BOOLEAN),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_METRICS_SLF4J_REPORTER_PERIOD_TIME_UNIT),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_METRICS_SLF4J_REPORTER_PERIOD_NUMBER, Type.NUMERIC),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_METRICS_MONITOR_MEMORY, Type.BOOLEAN),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_METRICS_MONITOR_GC, Type.BOOLEAN),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_METRICS_MONITOR_CACHED_THREADS, Type.BOOLEAN),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_METRICS_MONITOR_JMS_QUEUES, Type.BOOLEAN),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_METRICS_MONITOR_JMS_QUEUES_REFRESH_PERIOD, Type.NUMERIC),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_METRICS_MONITOR_JMS_QUEUES_SHOW_DLQ_ONLY, Type.BOOLEAN),

                new DomibusPropertyMetadata(DOMIBUS_DIAGNOSTICS_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DIAGNOSTICS_LIST, Type.COMMA_SEPARATED_LIST, Usage.DOMAIN, true),

                pullRequestSendPerJobCyclePerMpcPropertyMetadata,
                new DomibusPropertyMetadata(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC_TEMPLATE, Type.NUMERIC, Module.MSH, true, Usage.DOMAIN, true, true, false, false),

                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_SECURITY_EXT_AUTH_PROVIDER_ENABLED, Type.BOOLEAN),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_SECURITY_PROVIDER_BOUNCY_CASTLE_POSITION, Type.POSITIVE_INTEGER),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_CACHE_SANITIZE_ENTRIES_PATTERN, Type.REGEXP, Usage.GLOBAL_AND_DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_CACHE_SANITIZE_ENTRIES_ENABLED, Type.BOOLEAN, Usage.GLOBAL_AND_DOMAIN, true),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_UI_SESSION_SECURE, Type.BOOLEAN),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_UI_SESSION_TIMEOUT, Type.NUMERIC),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_UI_SESSION_SAME_SITE),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_UI_SESSION_DATABASE_UNIQUE_NAME, Type.BOOLEAN),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_UI_SESSION_JVMROUTE),

                new DomibusPropertyMetadata(DOMIBUS_DISPATCHER_TIMEOUT, Type.NUMERIC, false, Usage.DOMAIN, true),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_CONNECTION_CXF_SSL_OFFLOAD_ENABLE, Type.BOOLEAN),

                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_HTTP_SECURITY_STRICT_TRANSPORT_SECURITY, Type.NUMERIC),

                //writable properties
                new DomibusPropertyMetadata(DOMIBUS_UI_TITLE_NAME, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_UI_SUPPORT_TEAM_NAME, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_UI_SUPPORT_TEAM_EMAIL, Type.EMAIL, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_UI_CSV_MAX_ROWS, Type.NUMERIC, Usage.GLOBAL_AND_DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_UI_MESSAGE_LOGS_COUNT_LIMIT, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_UI_MESSAGE_LOGS_DEFAULT_INTERVAL, Type.POSITIVE_DECIMAL, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_UI_MESSAGE_LOGS_LANDING_PAGE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_UI_MESSAGE_LOGS_SEARCH_ADVANCED_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_SECURITY_KEYSTORE_LOCATION, Type.URI, true, Usage.DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_KEYSTORE_TYPE, Type.STRING, true, Usage.DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_KEYSTORE_PASSWORD, Type.PASSWORD, true, Usage.DOMAIN, false, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_KEYSTORE_PERSISTENCE_TYPE, false, Usage.DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_KEY_PRIVATE_ALIAS, Usage.DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_SIGNATURE_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_SIGNATURE_KEY_IDENTIFIER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_SIGNATURE_PKI_PATH, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_ENCRYPTION_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_ENCRYPTION_KEY_IDENTIFIER, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_SECURITY_PROFILES_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                securityProfilePropertyMetadata,
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ENABLED), Type.BOOLEAN, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ORDER), Type.NUMERIC, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_EXPRESSION), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_SIGNATURE_ENABLED), Type.BOOLEAN, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_SIGNATURE_OUT_PKI_PATH), Type.BOOLEAN, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_SIGN_ALIAS), Type.STRING, securityProfilePropertyMetadata),
                securityProfileSignPasswordPropertyMetadata,
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_SIGN_TYPE), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_SIGNATURE_OUT_KEY_IDENTIFIER), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_SIGNATURE_OUT_PARTS), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_SIGNATURE_OUT_SIGNATURE_ALGORITHM), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_SIGNATURE_OUT_DIGEST_ALGORITHM), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_SIGNATURE_IN_PARTS), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_SIGNATURE_IN_SIGNATURE_ALGORITHM), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_SIGNATURE_IN_DIGEST_ALGORITHM), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_TRANSPORT_PROFILE), Type.HYPHENED_NAME, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ENCRYPTION_ENABLED), Type.BOOLEAN, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_DECRYPT_ALIAS), Type.STRING, securityProfilePropertyMetadata),
                securityProfileDecryptPasswordPropertyMetadata,
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_DECRYPT_TYPE), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ENCRYPTION_OUT_KEY_IDENTIFIER), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ENCRYPTION_OUT_SYM_ALGORITHM), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ENCRYPTION_OUT_KEY_TRANSPORT_ALGORITHM), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ENCRYPTION_OUT_MGF_ALGORITHM), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ENCRYPTION_OUT_DIGEST_ALGORITHM), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ENCRYPTION_OUT_PARTS), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ENCRYPTION_OUT_KEY_AGREEMENT_METHOD), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ENCRYPTION_OUT_KEY_DERIVATION_FUNCTION), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ENCRYPTION_IN_PARTS), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ENCRYPTION_IN_SYM_ALGORITHM), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ENCRYPTION_IN_KEY_TRANSPORT_ALGORITHM), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ENCRYPTION_IN_MGF_ALGORITHM), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ENCRYPTION_IN_DIGEST_ALGORITHM), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ENCRYPTION_IN_KEY_AGREEMENT_METHOD), Type.STRING, securityProfilePropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_SECURITY_PROFILE_PLACEHOLDER, DOMIBUS_SECURITY_PROFILE_ENCRYPTION_IN_KEY_DERIVATION_FUNCTION), Type.STRING, securityProfilePropertyMetadata),

                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_STORAGE, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_MAX_BUCKETS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_DEFAULT_PRIORITY, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_DEFAULT_COST_TYPE, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_DEFAULT_WINDOW_MILLIS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_DEFAULT_BUCKET_MILLIS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_DEFAULT_MAX_LEASE_UNITS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_DEFAULT_MAX_LEASE_PERCENTAGE, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_DEFAULT_LEASE_TTL_MILLIS, Type.NUMERIC, Usage.DOMAIN, true),
                rateLimiterRulePropertyMetadata,
                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_RULE_PROPERTY_PLACEHOLDER, Type.STRING, rateLimiterRulePropertyMetadata),
                // Match syntax contains delimiters rejected by generic STRING property validation.
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_RATE_LIMITER_RULE_NAME_PLACEHOLDER, "match"), Type.FREE_TEXT, rateLimiterRulePropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_NAME, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_TTL_SECONDS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_MAX_IDLE_SECONDS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RATE_LIMITER_HAZELCAST_MAP_BACKUP_COUNT, Type.NUMERIC, Usage.DOMAIN, true),

                //TLS
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_TRUSTSTORE_LOCATION, Type.URI, true, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_TRUSTSTORE_TYPE, Type.STRING, true, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_TRUSTSTORE_PASSWORD, Type.PASSWORD, true, Usage.DOMAIN, true, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_USE_CACERTS, Type.BOOLEAN, true, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_KEYSTORE_LOCATION, Type.URI, true, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_KEYSTORE_TYPE, Type.STRING, true, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_KEYSTORE_PASSWORD, Type.PASSWORD, true, Usage.DOMAIN, true, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_PRIVATE_ALIAS, Type.STRING, true, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_PRIVATE_PASSWORD, Type.PASSWORD, true, Usage.DOMAIN, true, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_DISABLE_CN_CHECK, Type.BOOLEAN, true, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_SECURE_SOCKET_PROTOCOL, Type.STRING, true, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_CIPHER_SUITES_INCLUDED, Type.STRING, true, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_CIPHER_SUITES_EXCLUDED, Type.STRING, true, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TRUSTSTORE_LOCATION, Type.URI, true, Usage.DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TRUSTSTORE_TYPE, Type.STRING, true, Usage.DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TRUSTSTORE_PASSWORD, Type.PASSWORD, true, Usage.DOMAIN, false, true),

                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_GENERIC_TRUSTSTORE_LOCATION, Type.URI, true, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_GENERIC_TRUSTSTORE_TYPE, Type.STRING, true, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_GENERIC_TRUSTSTORE_PASSWORD, Type.PASSWORD, true, Usage.DOMAIN, true, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_GENERIC_USE_CACERTS, Type.BOOLEAN, true, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_GENERIC_SECURE_SOCKET_PROTOCOL, Type.STRING, true, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SECURITY_TLS_GENERIC_SUPPORTED_PROTOCOLS, Type.STRING, true, Usage.DOMAIN, true),

                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_AUTH_UNSECURE_LOGIN_ALLOWED, Type.BOOLEAN),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_AUTH_ORIGINAL_USER_MATCH_TYPE_AND_VALUE_ENABLED, Type.BOOLEAN),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_PROPERTIES_PASSWORD_POLICY_PATTERN, Type.REGEXP),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_PROPERTIES_PASSWORD_POLICY_ENFORCE, Type.BOOLEAN),
                new DomibusPropertyMetadata(DOMIBUS_CONSOLE_LOGIN_MAXIMUM_ATTEMPT, Type.NUMERIC, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_CONSOLE_LOGIN_SUSPENSION_TIME, Type.NUMERIC, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_CERTIFICATE_REVOCATION_OFFSET, Type.NUMERIC, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_PLUGIN_LOGIN_MAXIMUM_ATTEMPT, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PLUGIN_LOGIN_SUSPENSION_TIME, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PLUGIN_USERS_CERTIFICATE_PATTERN, Type.REGEXP, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_PATTERN, Type.REGEXP, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_VALIDATION_MESSAGE, Type.FREE_TEXT, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_EXPIRATION, Type.NUMERIC, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_DEFAULT_PASSWORD_EXPIRATION, Type.NUMERIC, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_WARNING_BEFORE_EXPIRATION, Type.NUMERIC, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_DONT_REUSE_LAST, Type.NUMERIC, Usage.DOMAIN_AND_SUPER, true),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_PASSWORD_POLICY_CHECK_DEFAULT_PASSWORD, Type.BOOLEAN),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_PASSWORD_POLICY_DEFAULT_USER_CREATE, Type.BOOLEAN),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_PASSWORD_POLICY_DEFAULT_USER_AUTOGENERATE_PASSWORD, Type.BOOLEAN),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_PASSWORD_POLICY_DEFAULT_USER_REGENERATE_PASSWORD, Type.BOOLEAN),

                new DomibusPropertyMetadata(DOMIBUS_PLUGIN_PASSWORD_POLICY_PATTERN, Type.REGEXP, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PLUGIN_PASSWORD_POLICY_VALIDATION_MESSAGE, Type.FREE_TEXT, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_PLUGIN_EXPIRATION, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_PLUGIN_DEFAULT_PASSWORD_EXPIRATION, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_PLUGIN_DONT_REUSE_LAST, Type.NUMERIC, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_ATTACHMENT_TEMP_STORAGE_LOCATION, Type.URI, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ATTACHMENT_STORAGE_LOCATION, Type.URI, Usage.DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_PAYLOAD_ENCRYPTION_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PAYLOAD_ASYNC_DOWNLOAD_MAX_IN_FLIGHT, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PAYLOAD_ASYNC_DOWNLOAD_CONNECT_TIMEOUT, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PAYLOAD_ASYNC_DOWNLOAD_READ_TIMEOUT, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_MSH_MESSAGEID_SUFFIX, Type.URI, Usage.GLOBAL_AND_DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_MSH_MESSAGEID_RECEIPT_SUFFIX, Type.URI, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_MSH_MESSAGEID_PULLREQUEST_SUFFIX, Type.URI, Usage.DOMAIN, true),

                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_MSH_RETRY_MESSAGE_EXPIRATION_DELAY, Type.NUMERIC),

                new DomibusPropertyMetadata(DOMIBUS_MSH_RETRY_MAX_MESSAGE_COUNT, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_MSH_RETRY_TIMEOUT_DELAY, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_REDIRECTION_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SMLZONE, Type.COMMA_SEPARATED_LIST, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_SMP_URL, Type.URI, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_DNS_SERVER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_DNS_PORT, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_LOOKUP_SOURCE, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_CLIENT_SPECIFICATION, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_OASISCLIENT_DOCUMENT_EXTENSIONS, Type.FREE_TEXT, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_CLIENT_SMP_MTLS_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_CLIENT_SMP_MTLS_PRIVATE_CERTIFICATE_ALIAS, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_CLIENT_SMP_MTLS_PRIVATE_CERTIFICATE_PASSWORD, Type.PASSWORD, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_SERVER_URL, Type.URI, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_CLIENT_ID, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_SCOPE, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_MTLS_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_MAX_CONNECTIONS_TOTAL, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_MAX_CONNECTIONS_PER_ROUTE, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_CONNECTION_REQUEST_TIMEOUT, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_CONNECT_TIMEOUT, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_SOCKET_TIMEOUT, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_RESPONSE_TIMEOUT, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_CONNECTION_KEEP_ALIVE, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_VALIDATE_AFTER_INACTIVITY, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_CONNECTION_TIME_TO_LIVE, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_IDLE_TIMEOUT, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_OASISCLIENT_REGEX_CERTIFICATE_SUBJECT_VALIDATION, Type.REGEXP, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_PEPPOLCLIENT_REGEX_CERTIFICATE_SUBJECT_VALIDATION, Type.REGEXP, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_CLIENT_CERTIFICATE_POLICY_OID_VALIDATION, Type.COMMA_SEPARATED_LIST, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_CLIENT_DNS_LOOKUP_TYPES, Type.COMMA_SEPARATED_LIST, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_CLIENT_WILDCARD_DOCUMENT_SCHEMES, Type.COMMA_SEPARATED_LIST, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_PEPPOLCLIENT_DOCUMENT_EXTENSIONS, Type.FREE_TEXT, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_PEPPOLCLIENT_PARTYID_RESPONDER_ROLE, Type.URI, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_OASISCLIENT_PARTYID_RESPONDER_ROLE, Type.URI, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_PEPPOLCLIENT_PARTYID_TYPE, Type.URI, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_OASISCLIENT_PARTYID_TYPE, Type.URI, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_TRANSPORTPROFILEAS_4, Type.HYPHENED_NAME, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_CLEAN_RETENTION_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_CLEAN_RETENTION_HOURS, Type.NUMERIC, Usage.DOMAIN, true),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_DYNAMICDISCOVERY_LOOKUP_CACHE_TTL, Type.NUMERIC),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_SMP_CERTIFICATE_TYPE_EXCHANGE, Type.STRING, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_SMP_CERTIFICATE_TYPE_ENCRYPTION, Type.STRING, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DYNAMICDISCOVERY_SMP_CERTIFICATE_TYPE_SIGNATURE, Type.STRING, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_EBMS3_SOAP_BODY_VALIDATION_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_PMODE_UPDATE_LOCK_OPTIMISTIC_ATTEMPTS_MAX, Type.NUMERIC, Usage.DOMAIN, true),

                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_LIST_PENDING_MESSAGES_MAX_COUNT, Type.NUMERIC),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_JMS_QUEUE_MAX_BROWSE_SIZE, Type.NUMERIC), //there is one place at init time where it is not refreshed
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_JMS_INTERNAL_QUEUE_EXPRESSION, Type.REGEXP),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_JMS_INTERNAL_ADDRESS_EXPRESSION, Type.REGEXP),

                new DomibusPropertyMetadata(DOMIBUS_RECEIVER_CERTIFICATE_VALIDATION_ONSENDING, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONSENDING, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SENDER_TRUST_VALIDATION_EXPRESSION, Type.COMMA_SEPARATED_REGEXP_LIST, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SENDER_TRUST_DYNAMIC_RECEIVER_VALIDATION_EXPRESSION, Type.REGEXP, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SENDER_TRUST_VALIDATION_CERTIFICATE_POLICY_OIDS, Type.COMMA_SEPARATED_LIST, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SENDER_CERTIFICATE_SUBJECT_CHECK, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SENDER_TRUST_VALIDATION_TRUSTSTORE_ALIAS, Type.BOOLEAN, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_RECEIVER_SELF_SENDING_VALIDATION_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_SEND_MESSAGE_MESSAGE_ID_PATTERN, Type.REGEXP, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_VALID_STRING_PATTERN, Type.REGEXP, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PARTYINFO_ROLES_VALIDATION_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PMODE_LEGCONFIGURATION_MPC_VALIDATION_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PMODE_LEGCONFIGURATION_MPC_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PMODE_DIAGNOSTICS_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_DATE_TIME_PATTERN_ON_SENDING, Type.REGEXP),

                new DomibusPropertyMetadata(DOMIBUS_DISPATCHER_CONNECTION_TIMEOUT, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DISPATCHER_RECEIVE_TIMEOUT, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DISPATCHER_ALLOW_CHUNKING, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DISPATCHER_CHUNKING_THRESHOLD, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DISPATCHER_CONCURENCY, Type.CONCURRENCY, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DISPATCHER_LARGE_FILES_CONCURRENCY, Type.CONCURRENCY, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DISPATCHER_CACHEABLE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DISPATCHER_CONNECTION_KEEP_ALIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                dispatcherPriorityPropertyMetadata,
                new DomibusPropertyMetadata(DOMIBUS_DISPATCHER_PRIORITY_PLACEHOLDER, Type.STRING, dispatcherPriorityPropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_DISPATCHER_PRIORITY_PLACEHOLDER, DOMIBUS_DISPATCHER_PRIORITY_SERVICE), Type.STRING, dispatcherPriorityPropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_DISPATCHER_PRIORITY_PLACEHOLDER, DOMIBUS_DISPATCHER_PRIORITY_ACTION), Type.COMMA_SEPARATED_LIST, dispatcherPriorityPropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_DISPATCHER_PRIORITY_PLACEHOLDER, DOMIBUS_DISPATCHER_PRIORITY_VALUE), Type.NUMERIC, dispatcherPriorityPropertyMetadata),
                new DomibusPropertyMetadata(templateChildName(DOMIBUS_DISPATCHER_PRIORITY_PLACEHOLDER, DOMIBUS_DISPATCHER_PRIORITY_CONCURRENCY), Type.CONCURRENCY, dispatcherPriorityPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_DISPATCHER_HTTP_HEADER_METADATA_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RETENTION_WORKER_DELETION_STRATEGY, Type.STRING, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RETENTION_WORKER_MESSAGE_RETENTION_DOWNLOADED_MAX_DELETE, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RETENTION_WORKER_MESSAGE_RETENTION_NOT_DOWNLOADED_MAX_DELETE, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RETENTION_WORKER_MESSAGE_RETENTION_SENT_MAX_DELETE, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RETENTION_WORKER_MESSAGE_RETENTION_PAYLOAD_DELETED_MAX_DELETE, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RETENTION_WORKER_MESSAGE_RETENTION_BATCH_DELETE, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RETENTION_JMS_CONCURRENCY, Type.CONCURRENCY, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RETENTION_CREATED_HOURS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RETENTION_CREATED_MAX_DELETE, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PARTITIONS_DROP_CHECK_MESSAGES_EARCHIVED, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PARTITIONS_DROP_MAX_PARTITIONS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DISPATCH_EBMS_ERROR_UNRECOVERABLE_RETRY, Type.BOOLEAN, Usage.DOMAIN, true),

                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_PROXY_ENABLED, Type.BOOLEAN),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_PROXY_HTTP_HOST, Type.URI),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_PROXY_HTTP_PORT, Type.NUMERIC),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_PROXY_USER),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_PROXY_PASSWORD, Type.PASSWORD, true),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_PROXY_NON_PROXY_HOSTS),

                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_JDBC_DATASOURCE_JNDI_NAME, Type.JNDI),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_JDBC_DATASOURCE_QUARTZ_JNDI_NAME, Type.JNDI),

                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_PLUGIN_NOTIFICATION_ACTIVE, Type.BOOLEAN),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_NONREPUDIATION_AUDIT_ACTIVE, Type.BOOLEAN),
                new DomibusPropertyMetadata(DOMIBUS_SEND_MESSAGE_FAILURE_DELETE_PAYLOAD, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SEND_MESSAGE_SUCCESS_DELETE_PAYLOAD, Type.BOOLEAN, Usage.DOMAIN, true),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_SEND_MESSAGE_ATTEMPT_AUDIT_ACTIVE, Type.BOOLEAN),
                new DomibusPropertyMetadata(DOMIBUS_LOGGING_DIAGNOSTIC_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_LOGGING_PAYLOAD_PRINT, Type.BOOLEAN),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_LOGGING_METADATA_PRINT, Type.BOOLEAN),
                new DomibusPropertyMetadata(DOMIBUS_LOGGING_REMOTE_CERTIFICATES_PRINT, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_LOGGING_LOCAL_CERTIFICATES_PRINT, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_LOGGING_EBMS3_ERROR_PRINT, Type.BOOLEAN, Usage.GLOBAL_AND_DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_LOGGING_JMS_REDELIVERY_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_LOGGING_CXF_LIMIT, Type.NUMERIC),         //there are still usages in xml!!!! move them?
                new DomibusPropertyMetadata(DOMIBUS_MSH_HEADER_ATTRIBUTES_STRIPPING_ENABLED, Type.BOOLEAN, Usage.GLOBAL_AND_DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_PAYLOAD_TEMP_JOB_RETENTION_EXCLUDE_REGEX, Type.REGEXP, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PAYLOAD_TEMP_JOB_RETENTION_EXPIRATION, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PAYLOAD_TEMP_JOB_RETENTION_DIRECTORIES, Type.URI, Usage.DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_PAYLOAD_LIMIT_28ATTACHMENTS_PER_MESSAGE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PAYLOAD_DECOMPRESSION_VALIDATION_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PAYLOAD_ID_VALIDATION_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_DISPATCHER_SPLIT_AND_JOIN_CONCURRENCY, Type.CONCURRENCY, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DISPATCHER_SPLIT_AND_JOIN_PAYLOADS_SCHEDULE_THRESHOLD, Type.NUMERIC, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMAIN_TITLE, Usage.DOMAIN, false),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_USER_INPUT_BLACK_LIST, Type.FREE_TEXT),
                // white list is read-only because it validates all userInputs
                DomibusPropertyMetadata.getReadOnlyGlobalProperty(DOMIBUS_USER_INPUT_WHITE_LIST, Type.REGEXP),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_PROPERTY_LENGTH_MAX, Type.NUMERIC),

                new DomibusPropertyMetadata(DOMIBUS_PROPERTY_VAULT_ACTIVE, Type.BOOLEAN, false, Usage.GLOBAL_AND_DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PROPERTY_VAULT_IMPLEMENTATION, Type.STRING, false, Usage.GLOBAL_AND_DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PROPERTY_VAULT_INCLUDE_REGEX, Type.REGEXP, Usage.GLOBAL_AND_DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PROPERTY_VAULT_EXCLUDE_REGEX, Type.REGEXP, Usage.GLOBAL_AND_DOMAIN, true),
                //composable property
                vaultPropertyMetadata,
                new DomibusPropertyMetadata(DOMIBUS_PROPERTY_VAULT_PROPERTY_TEMPLATE, Type.STRING, Module.MSH, true, Usage.GLOBAL_AND_DOMAIN, true, true, false, false),
                vaultCredentialsPropertyMetadata,
                new DomibusPropertyMetadata(DOMIBUS_PROPERTY_VAULT_CREDENTIALS_TEMPLATE, Type.PASSWORD, Module.MSH, true, Usage.GLOBAL_AND_DOMAIN, true, true, false, false),

                new DomibusPropertyMetadata(DOMIBUS_PROPERTY_VALIDATION_ENABLED, Type.BOOLEAN, Usage.GLOBAL_AND_DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PROPERTY_BACKUP_PERIOD_MIN, Type.POSITIVE_DECIMAL, Usage.GLOBAL_AND_DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PROPERTY_BACKUP_HISTORY_MAX, Type.POSITIVE_INTEGER, Usage.GLOBAL_AND_DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ACCOUNT_UNLOCK_CRON, Type.CRON, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_CERTIFICATE_CHECK_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PLUGIN_ACCOUNT_UNLOCK_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICIES_CHECK_CRON, Type.CRON, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_PLUGIN_PASSWORD_POLICIES_CHECK_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PAYLOAD_TEMP_JOB_RETENTION_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PAYLOAD_FILE_SYSTEM_FOLDER_ADDED_MINUTES, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_MSH_RETRY_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_RETENTION_WORKER_CRON_EXPRESSION, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ONGOING_MESSAGES_SANITIZING_ALERT_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ONGOING_MESSAGES_SANITIZING_ALERT_LEVEL, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ONGOING_MESSAGES_SANITIZING_ALERT_SUBJECT, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ONGOING_MESSAGES_SANITIZING_ALERT_BODY, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_MSH_PULL_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PULL_RETRY_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_CLEANER_CRON, Type.CRON, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_JMS_RECOVERY_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_JMS_RECOVERY_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_JMS_RECOVERY_BATCH_SIZE, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_JMS_RECOVERY_RETRY_DELAY, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_JMS_RECOVERY_RETRY_MULTIPLIER, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_JMS_RECOVERY_RETRY_MAX_DELAY, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_JMS_RECOVERY_RETRY_MAX_AGE, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_JMS_RECOVERY_ALERT_SECONDS, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_JMS_RECOVERY_EXHAUSTED_RETENTION_DAYS, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_RETRY_CRON, Type.CRON, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_SPLIT_AND_JOIN_RECEIVE_EXPIRATION_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_MONITORING_CONNECTION_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_MONITORING_CONNECTION_SELF_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ERRORLOG_CLEANER_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ERRORLOG_CLEANER_OLDER_DAYS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ERRORLOG_CLEANER_BATCH_SIZE, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_DELETE_RECEIVED_TEST_MESSAGE_HISTORY_CRON, Type.CRON, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_START_DATE_STOPPED_ALLOWED_HOURS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_EXPORT_EMPTY, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_STORAGE_LOCATION, Type.URI, Usage.DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_TIME_WINDOW_LIMIT, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_SANITIZER_TIME_WINDOW_LIMIT, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_SANITY_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_SANITY_DELAY, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_BATCH_SIZE, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_BATCH_SIZE_PAYLOAD, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_BATCH_MAX, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_BATCH_RETRY_TIMEOUT, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_BATCH_MPCS, Type.STRING, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_NOTIFICATION_URL, Type.URI, Usage.DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_NOTIFICATION_TIMEOUT, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_NOTIFICATION_USEPROXY, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_NOTIFICATION_USERNAME, Type.STRING, Usage.DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_NOTIFICATION_PASSWORD, Type.PASSWORD, Usage.DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_REST_API_RETURN_MESSAGES, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_RETENTION_DAYS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_RETENTION_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_RETENTION_DELETE_MAX, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_RETENTION_DELETE_DB, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_STUCK_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_STUCK_IGNORE_RECENT_MINUTES, Type.NUMERIC, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_QUEUE_CONCURRENCY, Type.CONCURRENCY, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_NOTIFICATION_QUEUE_CONCURRENCY, Type.CONCURRENCY, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVE_NOTIFICATION_DLQ_CONCURRENCY, Type.CONCURRENCY, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_ALERT_EARCHIVING_MSG_NON_FINAL_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_EARCHIVING_MSG_NON_FINAL_LEVEL, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_EARCHIVING_MSG_NON_FINAL_MAIL_SUBJECT, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_ALERT_EARCHIVING_START_DATE_STOPPED_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_EARCHIVING_START_DATE_STOPPED_LEVEL, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_EARCHIVING_START_DATE_STOPPED_MAIL_SUBJECT, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EARCHIVING_NOTIFICATION_DETAILS_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_ALERT_EARCHIVING_EXPORT_FAILED_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_EARCHIVING_EXPORT_FAILED_LEVEL, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_EARCHIVING_EXPORT_FAILED_MAIL_SUBJECT, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_MONITORING_CONNECTION_PARTY_ENABLED, Type.COMMA_SEPARATED_LIST, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_MONITORING_CONNECTION_DELETE_HISTORY_FOR_PARTIES, Type.COMMA_SEPARATED_LIST, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SMART_RETRY_ENABLED, Type.COMMA_SEPARATED_LIST, Usage.DOMAIN, true),

                alertMailPropertyMetadata,
                new DomibusPropertyMetadata(DOMIBUS_ALERT_ACTIVE, Type.BOOLEAN, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_MAIL_CHILD_SENDING_ACTIVE, Type.BOOLEAN, alertMailPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_MAIL_CHILD_SMTP_STARTTLS_ENABLE, Type.BOOLEAN, alertMailPropertyMetadata),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_MAIL_PROPERTY_TEMPLATE, Type.STRING, Module.MSH, true, Usage.DOMAIN_AND_SUPER, true, true, false, false),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_MAIL_SMTP_TIMEOUT, Type.NUMERIC),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_MAIL_SMTP_URL, Type.URI),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_MAIL_SMTP_PORT, Type.NUMERIC),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_MAIL_SMTP_USER),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_MAIL_SMTP_PASSWORD, Type.PASSWORD),

                new DomibusPropertyMetadata(DOMIBUS_ALERT_SENDER_EMAIL, Type.EMAIL, Usage.DOMAIN_AND_SUPER, false),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_RECEIVER_EMAIL, Type.EMAIL, Usage.DOMAIN_AND_SUPER, false),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_CLEANER_ALERT_LIFETIME, Type.NUMERIC, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_CLEANER_EVENT_LIFETIME, Type.NUMERIC, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_RETRY_TIME, Type.NUMERIC, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_RETRY_MAX_ATTEMPTS, Type.NUMERIC, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_STATES, Type.COMMA_SEPARATED_LIST, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_LEVEL, Type.COMMA_SEPARATED_LIST, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_MSG_COMMUNICATION_FAILURE_MAIL_SUBJECT, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_USER_LOGIN_FAILURE_ACTIVE, Type.BOOLEAN, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_USER_LOGIN_FAILURE_LEVEL, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_USER_LOGIN_FAILURE_MAIL_SUBJECT, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_USER_ACCOUNT_DISABLED_ACTIVE, Type.BOOLEAN, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_USER_ACCOUNT_DISABLED_LEVEL, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_USER_ACCOUNT_DISABLED_MOMENT, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_USER_ACCOUNT_DISABLED_SUBJECT, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_USER_ACCOUNT_ENABLED_ACTIVE, Type.BOOLEAN, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_USER_ACCOUNT_ENABLED_LEVEL, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_USER_ACCOUNT_ENABLED_SUBJECT, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_CERT_IMMINENT_EXPIRATION_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_CERT_IMMINENT_EXPIRATION_DELAY_DAYS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_CERT_IMMINENT_EXPIRATION_FREQUENCY_DAYS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_CERT_IMMINENT_EXPIRATION_LEVEL, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_CERT_IMMINENT_EXPIRATION_MAIL_SUBJECT, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_CERT_EXPIRED_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_CERT_EXPIRED_FREQUENCY_DAYS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_CERT_EXPIRED_DURATION_DAYS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_CERT_EXPIRED_LEVEL, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_CERT_EXPIRED_MAIL_SUBJECT, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PASSWORD_IMMINENT_EXPIRATION_ACTIVE, Type.BOOLEAN, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PASSWORD_IMMINENT_EXPIRATION_DELAY_DAYS, Type.NUMERIC, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PASSWORD_IMMINENT_EXPIRATION_FREQUENCY_DAYS, Type.NUMERIC, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PASSWORD_IMMINENT_EXPIRATION_LEVEL, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PASSWORD_IMMINENT_EXPIRATION_MAIL_SUBJECT, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PASSWORD_EXPIRED_ACTIVE, Type.BOOLEAN, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PASSWORD_EXPIRED_DELAY_DAYS, Type.NUMERIC, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PASSWORD_EXPIRED_FREQUENCY_DAYS, Type.NUMERIC, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PASSWORD_EXPIRED_LEVEL, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PASSWORD_EXPIRED_MAIL_SUBJECT, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_PASSWORD_IMMINENT_EXPIRATION_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_PASSWORD_IMMINENT_EXPIRATION_DELAY_DAYS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_PASSWORD_IMMINENT_EXPIRATION_FREQUENCY_DAYS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_PASSWORD_IMMINENT_EXPIRATION_LEVEL, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_PASSWORD_IMMINENT_EXPIRATION_MAIL_SUBJECT, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_PASSWORD_EXPIRED_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_PASSWORD_EXPIRED_DELAY_DAYS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_PASSWORD_EXPIRED_FREQUENCY_DAYS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_PASSWORD_EXPIRED_LEVEL, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_PASSWORD_EXPIRED_MAIL_SUBJECT, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_USER_LOGIN_FAILURE_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_USER_LOGIN_FAILURE_LEVEL, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_USER_LOGIN_FAILURE_MAIL_SUBJECT, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_USER_ACCOUNT_DISABLED_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_USER_ACCOUNT_DISABLED_LEVEL, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_USER_ACCOUNT_DISABLED_MOMENT, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_USER_ACCOUNT_DISABLED_SUBJECT, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_USER_ACCOUNT_ENABLED_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_USER_ACCOUNT_ENABLED_LEVEL, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PLUGIN_USER_ACCOUNT_ENABLED_SUBJECT, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_PARTITION_CHECK_FREQUENCY_DAYS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_EARCHIVING_NOTIFICATION_FAILED_ACTIVE, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_EARCHIVING_NOTIFICATION_FAILED_LEVEL, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_EARCHIVING_NOTIFICATION_FAILED_MAIL_SUBJECT, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_CONNECTION_MONITORING_FAILED_PARTIES, Type.COMMA_SEPARATED_LIST, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_CONNECTION_MONITORING_FAILED_FREQUENCY_DAYS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_CONNECTION_MONITORING_FAILED_LEVEL, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_ALERT_CONNECTION_MONITORING_FAILED_MAIL_SUBJECT, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PULL_REQUEST_FREQUENCY_RECOVERY_TIME, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PULL_REQUEST_FREQUENCY_ERROR_COUNT, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PULL_REQUEST_RETENTION_EXPIRATION, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PULL_DYNAMIC_INITIATOR, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PULL_MULTIPLE_LEGS, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PULL_MPC_INITIATOR_SEPARATOR, Type.FREE_TEXT, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PULL_RECEIPT_TIMEOUT, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PULL_RECEIPT_RELIABILITY_RETRY, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PULL_RECEIPT_QUEUE_CONCURRENCY, Type.CONCURRENCY, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PULL_QUEUE_CONCURENCY, Type.CONCURRENCY, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_EXTENSION_PAYLOAD_PERSISTENCE_IDENTIFIER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EXTENSION_EARCHIVE_PERSISTENCE_IDENTIFIER, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_EXTENSION_IAM_AUTHENTICATION_IDENTIFIER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EXTENSION_IAM_TRUST_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_EXTENSION_IAM_AUTHORIZATION_IDENTIFIER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_CERTIFICATE_CRL_HTTP_TIMEOUT, Type.NUMERIC, Usage.DOMAIN, true),

                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_EXCEPTIONS_REST_ENABLE, Type.BOOLEAN),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_INSTANCE_NAME),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_EXTENSION_IAM_PKCS11_ENABLED, Type.BOOLEAN),
                new DomibusPropertyMetadata(DOMIBUS_EXTENSION_IAM_PKCS11_CONFIGURATION_FILE, Usage.DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_EXTENSION_IAM_PKCS11_KEYSTORE_INIT_STRING, Usage.DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_EXTENSION_IAM_PKCS11_PROVIDER_NAME, Usage.DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_EXTENSION_IAM_PKCS11_KEYSTORE_TYPE, Usage.DOMAIN, false),

                new DomibusPropertyMetadata(DOMIBUS_FILE_UPLOAD_MAX_SIZE, Type.NUMERIC, Usage.GLOBAL_AND_DOMAIN, true),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_MESSAGE_DOWNLOAD_MAX_SIZE, Type.NUMERIC),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_CERTIFICATE_CRL_EXCLUDED_PROTOCOLS, Type.COMMA_SEPARATED_LIST),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_CACHE_LOCATION),
                new DomibusPropertyMetadata(DOMIBUS_CRL_BY_URL_CACHE_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_CRL_BY_URL_CACHE_OFFSET_DAYS, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_CRL_BY_CERT_CACHE_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_OCSP_BY_CERT_CACHE_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_CERT_REVOCATION_CHECK_STRATEGIES, Type.COMMA_SEPARATED_LIST, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_CERT_REVOCATION_CHECK_ON_ERROR, Type.STRING, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_RESEND_BUTTON_ENABLED_DELAY_MINUTES, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_MESSAGE_RESEND_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_MESSAGE_RESEND_MAX_MESSAGE_COUNT, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_MESSAGE_RESEND_INTERNAL_SCHEDULING_JOB_MAX_MESSAGE_COUNT, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_QUARTZ_JOB_STORE_MISFIRED_THRESHOLD, Type.NUMERIC, Usage.DOMAIN_AND_SUPER, true),
                new DomibusPropertyMetadata(DOMIBUS_QUARTZ_JOB_STORE_ACQUIRE_TRIGGER_WITHIN_LOCK, Type.BOOLEAN, Usage.DOMAIN_AND_SUPER, true),

                //Start distributed cache properties
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_DISTRIBUTED_CACHE_DEFAULT_TTL, Type.NUMERIC),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_DISTRIBUTED_CACHE_MAX_IDLE, Type.NUMERIC),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_DISTRIBUTED_CACHE_DEFAULT_SIZE, Type.NUMERIC),

                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_DISTRIBUTED_NEAR_CACHE_DEFAULT_TTL, Type.NUMERIC),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_DISTRIBUTED_NEAR_CACHE_DEFAULT_MAX_IDLE, Type.NUMERIC),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_DISTRIBUTED_NEAR_CACHE_DEFAULT_SIZE, Type.NUMERIC),

                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_DISTRIBUTED_CACHE_PORT, Type.NUMERIC),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_DISTRIBUTED_CACHE_PORT_AUTOINCREMENT, Type.BOOLEAN),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_DISTRIBUTED_CACHE_PORT_COUNT, Type.NUMERIC),
                DomibusPropertyMetadata.getGlobalProperty(DOMIBUS_DISTRIBUTED_CACHE_MEMBERS, Type.COMMA_SEPARATED_LIST),
                //End distributed cache properties

                new DomibusPropertyMetadata(DOMIBUS_MESSAGE_TEST_DELIVERY, Type.BOOLEAN, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_MESSAGE_SUBMISSION_DIAGNOSTICS_ENABLED, Type.BOOLEAN, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_MESSAGES_STUCK_CRON, Type.CRON, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_MESSAGES_STUCK_IGNORE_RECENT_MINUTES, Type.NUMERIC, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_MESSAGES_STUCK_MAX_COUNT, Type.NUMERIC, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_PARTY_ID_TYPE_VALIDATION_PATTERN, Type.REGEXP, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PARTY_ID_TYPE_VALIDATION_MESSAGE, Type.STRING, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PMODE_LEG_CONFIGURATION_SUPPORT_MULTIPLE_LEGS_WITH_DIFFERENT_SECURITY_PROFILES, Type.BOOLEAN, true, Usage.DOMAIN, false),

                new DomibusPropertyMetadata(DOMIBUS_MESSAGES_STALED_MAX_COUNT, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_MESSAGES_FAILED_MAX_COUNT, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_MESSAGES_WAITING_RECEIPT_MAX_COUNT, Type.POSITIVE_INTEGER, Usage.DOMAIN, true),

                new DomibusPropertyMetadata(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE, Type.BOOLEAN, true, Usage.DOMAIN, true),

        }).collect(Collectors.toMap(DomibusPropertyMetadata::getQualifiedName, x -> x));
    }

    protected DomibusPropertyMetadata createEncryptedChildMetadata(String name, Type type, DomibusPropertyMetadata parentMetadata) {
        DomibusPropertyMetadata childMetadata = new DomibusPropertyMetadata(name, type, parentMetadata);
        childMetadata.setEncrypted(true);
        return childMetadata;
    }

    protected String templateChildName(String placeholder, String childName) {
        return placeholder + "." + childName;
    }

    /**
     * Returns all the properties that this PropertyProvider is able to handle, writable and read-only alike.
     *
     * @return a map
     * @implNote This list will be moved in the database eventually.
     */
    @Override
    public Map<String, DomibusPropertyMetadata> getKnownProperties() {
        return knownProperties;
    }

    @Override
    public boolean hasKnownProperty(String name) {
        return this.getKnownProperties().containsKey(name);
    }

    public DomibusPropertyMetadata getKnownProperty(String name) {
        return this.getKnownProperties().get(name);
    }

}
