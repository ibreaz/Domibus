package eu.domibus.poc.udq;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.jms.Connection;
import javax.jms.ConnectionFactory;
import javax.jms.Destination;
import javax.jms.JMSException;
import javax.jms.Message;
import javax.jms.MessageConsumer;
import javax.jms.MessageProducer;
import javax.jms.Queue;
import javax.jms.Session;
import javax.jms.TextMessage;
import javax.naming.Context;
import javax.naming.InitialContext;
import javax.naming.NamingException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Service class containing the core logic for the UDQ POC.
 */
@Service
public class UdqPocService {

    private static final Logger LOG = LoggerFactory.getLogger(UdqPocService.class);

    // Configuration property keys
    public static final String PROP_ADMIN_URL = "wls.admin.url";
    public static final String PROP_MS1_URL = "wls.ms1.url";
    public static final String PROP_MS2_URL = "wls.ms2.url";
    public static final String PROP_USERNAME = "wls.username";
    public static final String PROP_PASSWORD = "wls.password";
    public static final String PROP_CF_JNDI = "jms.connectionfactory.jndi";
    public static final String PROP_QUEUE_JNDI = "jms.queue.jndi";
    public static final String PROP_MESSAGE_COUNT = "poc.message.count";
    public static final String PROP_CONSUMER_THREADS_PER_SERVER = "poc.consumer.threads.per.server";
    public static final String PROP_RECEIVE_TIMEOUT_MS = "poc.receive.timeout.ms";
    public static final String PROP_PRODUCE_VIA_EACH_SERVER = "poc.produce.via.each.server";

    public void runPoc(Properties config) {
        String adminUrl = config.getProperty(PROP_ADMIN_URL, "t3://localhost:17001");
        String ms1Url = config.getProperty(PROP_MS1_URL, "t3://localhost:18001");
        String ms2Url = config.getProperty(PROP_MS2_URL, "t3://localhost:18002");
        String username = config.getProperty(PROP_USERNAME, "wls-domibus");
        String password = config.getProperty(PROP_PASSWORD, "wls-password-01");
        String cfJndi = normalizeJndiName(config.getProperty(PROP_CF_JNDI, "jms/ConnectionFactory"));
        String queueJndi = normalizeJndiName(config.getProperty(PROP_QUEUE_JNDI, "jms/domibus.internal.dispatch.queue"));

        int messageCount = Integer.parseInt(config.getProperty(PROP_MESSAGE_COUNT, "100"));
        int threadsPerServer = Integer.parseInt(config.getProperty(PROP_CONSUMER_THREADS_PER_SERVER, "5"));
        int receiveTimeoutMs = Integer.parseInt(config.getProperty(PROP_RECEIVE_TIMEOUT_MS, "5000"));
        boolean produceViaEach = Boolean.parseBoolean(config.getProperty(PROP_PRODUCE_VIA_EACH_SERVER, "false"));

        logBanner();
        logConfig(config);
        System.out.println("UdqPocService: Starting POC...");

        ConcurrentMap<String, AtomicInteger> consumedPerDest = new ConcurrentHashMap<>();
        AtomicInteger totalConsumed = new AtomicInteger(0);

        try {
            // PHASE 1 – Produce messages
            if (produceViaEach) {
                int half = messageCount / 2;
                LOG.info("=== PHASE 1: Producing {} messages via MS1 ({}) ===", half, ms1Url);
                produceMessages(ms1Url, username, password, cfJndi, queueJndi, half, 1);

                LOG.info("=== PHASE 1: Producing {} messages via MS2 ({}) ===", (messageCount - half), ms2Url);
                produceMessages(ms2Url, username, password, cfJndi, queueJndi, messageCount - half, half + 1);
            } else {
                LOG.info("=== PHASE 1: Producing {} messages via Admin Server ({}) ===", messageCount, adminUrl);
                produceMessages(adminUrl, username, password, cfJndi, queueJndi, messageCount, 1);
            }
            LOG.info("Production complete.");

            // PHASE 2 – Consume messages
            LOG.info("=== PHASE 2: Consuming with {} threads on MS1 and {} threads on MS2 ===", threadsPerServer, threadsPerServer);

            ExecutorService executor = Executors.newFixedThreadPool(threadsPerServer * 2);
            List<Future<?>> futures = new ArrayList<>();

            for (int i = 0; i < threadsPerServer; i++) {
                final String name = "MS1-consumer-" + i;
                futures.add(executor.submit(() ->
                        consumeMessages(name, ms1Url, username, password,
                                cfJndi, queueJndi, receiveTimeoutMs, consumedPerDest, totalConsumed)));
            }
            for (int i = 0; i < threadsPerServer; i++) {
                final String name = "MS2-consumer-" + i;
                futures.add(executor.submit(() ->
                        consumeMessages(name, ms2Url, username, password,
                                cfJndi, queueJndi, receiveTimeoutMs, consumedPerDest, totalConsumed)));
            }

            for (Future<?> f : futures) {
                try {
                    f.get();
                } catch (InterruptedException | ExecutionException e) {
                    LOG.error("Consumer task failed: {}", e.getMessage());
                }
            }
            executor.shutdown();

            // PHASE 3 – Results summary
            logSummary(messageCount, totalConsumed, consumedPerDest);
        } catch (Exception e) {
            LOG.error("POC failed with error: " + e.getMessage(), e);
        }
    }

    private void produceMessages(String providerUrl, String username, String password,
                                 String cfJndi, String queueJndi,
                                 int count, int startIndex) throws Exception {
        InitialContext ctx = createContext(providerUrl, username, password);
        try {
            ConnectionFactory cf = (ConnectionFactory) ctx.lookup(cfJndi);
            Queue queue = (Queue) ctx.lookup(queueJndi);

            Connection conn = cf.createConnection(username, password);
            try {
                Session session = conn.createSession(false, Session.AUTO_ACKNOWLEDGE);
                MessageProducer producer = session.createProducer(queue);

                for (int i = 0; i < count; i++) {
                    int seq = startIndex + i;
                    TextMessage msg = session.createTextMessage("UDQ-POC message #" + seq);
                    msg.setIntProperty("MessageIndex", seq);
                    msg.setStringProperty("ProducerUrl", providerUrl);
                    producer.send(msg);
                    if (seq % 100 == 0 || seq == startIndex + count - 1) {
                        LOG.info("  Sent message #{}", seq);
                    }
                }
            } finally {
                conn.close();
            }
        } finally {
            ctx.close();
        }
    }

    private void consumeMessages(String consumerName,
                                 String providerUrl,
                                 String username, String password,
                                 String cfJndi, String queueJndi,
                                 int receiveTimeoutMs,
                                 ConcurrentMap<String, AtomicInteger> consumedPerDest,
                                 AtomicInteger totalConsumed) {
        try {
            InitialContext ctx = createContext(providerUrl, username, password);
            try {
                ConnectionFactory cf = (ConnectionFactory) ctx.lookup(cfJndi);
                Queue queue = (Queue) ctx.lookup(queueJndi);

                Connection conn = cf.createConnection(username, password);
                try {
                    conn.start();
                    Session session = conn.createSession(false, Session.AUTO_ACKNOWLEDGE);
                    MessageConsumer consumer = session.createConsumer(queue);

                    int localCount = 0;
                    Message msg;
                    while ((msg = consumer.receive(receiveTimeoutMs)) != null) {
                        String destName = resolveDestinationName(msg.getJMSDestination());
                        consumedPerDest.computeIfAbsent(destName, k -> new AtomicInteger()).incrementAndGet();
                        totalConsumed.incrementAndGet();
                        localCount++;
                    }
                    LOG.info(String.format("  [%-20s] consumed %4d messages  (connected via %s)",
                                consumerName, localCount, providerUrl));
                } finally {
                    conn.close();
                }
            } finally {
                ctx.close();
            }
        } catch (Exception e) {
            LOG.error(String.format("  [%-20s] ERROR: %s", consumerName, e.getMessage()));
        }
    }

    private InitialContext createContext(String providerUrl,
                                         String username,
                                         String password) throws NamingException {
        Properties env = new Properties();
        // If providerUrl is empty or null, we assume local lookup
        if (providerUrl != null && !providerUrl.isEmpty()) {
            env.put(Context.INITIAL_CONTEXT_FACTORY, "weblogic.jndi.WLInitialContextFactory");
            env.put(Context.PROVIDER_URL, providerUrl);
            env.put(Context.SECURITY_PRINCIPAL, username);
            env.put(Context.SECURITY_CREDENTIALS, password);
        }
        return new InitialContext(env);
    }

    /**
     * Normalizes a JNDI name by replacing dots with slashes for the namespace separator.
     * WebLogic requires slash-separated JNDI names (e.g. "jms/ConnectionFactory").
     * If the name already contains a slash it is returned unchanged.
     */
    private String normalizeJndiName(String jndiName) {
        if (jndiName != null && !jndiName.contains("/") && jndiName.contains(".")) {
            String normalized = jndiName.replaceFirst("\\.", "/");
            LOG.warn("JNDI name '{}' uses dot notation; normalized to '{}'. "
                    + "Update the configuration to use slash notation.", jndiName, normalized);
            return normalized;
        }
        return jndiName;
    }

    private String resolveDestinationName(Destination destination) {
        if (destination == null) {
            return "<null destination>";
        }
        try {
            if (destination instanceof Queue) {
                return ((Queue) destination).getQueueName();
            }
        } catch (JMSException ignored) {
        }
        return destination.toString();
    }

    public void logConfig(Properties config) {
        String adminUrl = config.getProperty(PROP_ADMIN_URL, "t3://localhost:17001");
        String ms1Url = config.getProperty(PROP_MS1_URL, "t3://localhost:18001");
        String ms2Url = config.getProperty(PROP_MS2_URL, "t3://localhost:18002");
        String cfJndi = config.getProperty(PROP_CF_JNDI, "jms/ConnectionFactory");
        String queueJndi = config.getProperty(PROP_QUEUE_JNDI, "jms/domibus.internal.dispatch.queue");

        int messageCount = Integer.parseInt(config.getProperty(PROP_MESSAGE_COUNT, "100"));
        int threadsPerServer = Integer.parseInt(config.getProperty(PROP_CONSUMER_THREADS_PER_SERVER, "5"));
        int receiveTimeoutMs = Integer.parseInt(config.getProperty(PROP_RECEIVE_TIMEOUT_MS, "5000"));
        boolean produceViaEach = Boolean.parseBoolean(config.getProperty(PROP_PRODUCE_VIA_EACH_SERVER, "false"));

        System.out.println("=== UDQ POC Configuration Started ===");
        LOG.info("=== UDQ POC Configuration Started ===");
        LOG.info("Admin URL               : {}", adminUrl);
        LOG.info("MS1 URL                 : {}", ms1Url);
        LOG.info("MS2 URL                 : {}", ms2Url);
        LOG.info("Connection Factory JNDI : {}", cfJndi);
        LOG.info("Queue JNDI              : {}", queueJndi);
        LOG.info("Messages to produce     : {}", messageCount);
        LOG.info("Consumer threads/server : {}", threadsPerServer);
        LOG.info("Receive timeout (ms)    : {}", receiveTimeoutMs);
        LOG.info("Produce via each server : {}", produceViaEach);
        LOG.info("=====================================");
    }

    public Properties loadConfig() {
        Properties props = new Properties();

        // 1. Load from classpath (default values)
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("udq-poc.properties")) {
            if (is != null) {
                props.load(is);
            } else {
                LOG.warn("Configuration file 'udq-poc.properties' not found on classpath.");
            }
        } catch (Exception e) {
            LOG.error("Failed to load configuration file from classpath.", e);
        }

        // 2. Override from external file in domibus.config.location if exists
        String domibusConfigLocation = System.getProperty("domibus.config.location");
        if (domibusConfigLocation != null) {
            java.io.File externalFile = new java.io.File(domibusConfigLocation, "udq-poc.properties");
            if (externalFile.exists()) {
                LOG.info("Loading overrides from external configuration file: {}", externalFile.getAbsolutePath());
                try (InputStream is = new java.io.FileInputStream(externalFile)) {
                    props.load(is);
                } catch (Exception e) {
                    LOG.error("Failed to load external configuration file: " + externalFile.getAbsolutePath(), e);
                }
            } else {
                LOG.info("External configuration file not found: {}", externalFile.getAbsolutePath());
            }
        }

        return props;
    }

    private void logBanner() {
        LOG.info("╔══════════════════════════════════════════════════════════════╗");
        LOG.info("║          Domibus WebLogic UDQ POC (WAR) – v1.0               ║");
        LOG.info("║  Investigates UDQ message distribution in a WLS 12.2 cluster ║");
        LOG.info("╚══════════════════════════════════════════════════════════════╝");
    }

    private void logSummary(int messageCount,
                            AtomicInteger totalConsumed,
                            ConcurrentMap<String, AtomicInteger> consumedPerDest) {
        LOG.info("");
        LOG.info("╔══════════════════════════════════════════════════════════════╗");
        LOG.info("║                        RESULTS                               ║");
        LOG.info("╚══════════════════════════════════════════════════════════════╝");
        LOG.info("Messages produced : {}", messageCount);
        LOG.info("Messages consumed : {}", totalConsumed.get());

        int remaining = messageCount - totalConsumed.get();
        if (remaining > 0) {
            LOG.info("Messages NOT consumed (still in queue or receive-timeout): {}", remaining);
        }

        LOG.info("");
        LOG.info("Messages per UDQ member destination (shows which server stored each message):");
        LOG.info("─────────────────────────────────────────────────────────────────────────────");

        if (consumedPerDest.isEmpty()) {
            LOG.info("  (no messages were consumed)");
        } else {
            consumedPerDest.entrySet().stream()
                    .sorted(Map.Entry.<String, AtomicInteger>comparingByValue(
                            Comparator.comparingInt(AtomicInteger::get)).reversed())
                    .forEach(e -> {
                        int count = e.getValue().get();
                        double pct = totalConsumed.get() > 0
                                ? 100.0 * count / totalConsumed.get() : 0.0;
                        LOG.info(String.format("  %-60s  %5d  (%5.1f%%)", e.getKey(), count, pct));
                    });
        }

        LOG.info("─────────────────────────────────────────────────────────────────────────────");
    }
}
