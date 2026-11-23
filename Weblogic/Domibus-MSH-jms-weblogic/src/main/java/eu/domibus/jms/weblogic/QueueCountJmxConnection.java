package eu.domibus.jms.weblogic;

import eu.domibus.jms.spi.InternalJMSException;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.annotation.PreDestroy;
import javax.management.InstanceNotFoundException;
import javax.management.MBeanServerConnection;
import javax.management.remote.JMXConnector;
import java.io.IOException;
import java.rmi.AccessException;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

@Component
class QueueCountJmxConnection {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(QueueCountJmxConnection.class);
    private static final long RECONNECT_DELAY_SECONDS = 10L;
    private static final long RECONNECT_DELAY_NANOS = TimeUnit.SECONDS.toNanos(RECONNECT_DELAY_SECONDS);

    private final JMXHelper jmxHelper;
    private final LongSupplier nanoTime;
    private final Object openLock = new Object();
    private Session session;
    private Long reconnectAfter;
    private boolean stopped;

    @Autowired
    QueueCountJmxConnection(JMXHelper jmxHelper) {
        this(jmxHelper, System::nanoTime);
    }

    QueueCountJmxConnection(JMXHelper jmxHelper, LongSupplier nanoTime) {
        this.jmxHelper = jmxHelper;
        this.nanoTime = nanoTime;
    }

    long read(JMXOperation operation) {
        Session current = acquire();
        try {
            return operation.<Long>execute(current.connection);
        } catch (RuntimeException failure) {
            if (isTransportFailure(failure)) {
                retire(current, failure);
            }
            throw failure;
        }
    }

    private Session acquire() {
        Session current = currentSession();
        if (current != null) {
            return current;
        }
        JMXConnector connector = null;
        RuntimeException failure = null;
        Session opened = null;
        synchronized (openLock) {
            current = currentSession();
            if (current != null) {
                return current;
            }
            try {
                connector = jmxHelper.getQueueCountJMXConnector();
                ensureRunning();
                MBeanServerConnection server = jmxHelper.getDomainRuntimeMBeanServerConnection(connector);
                synchronized (this) {
                    ensureRunning();
                    opened = new Session(connector, server);
                    session = opened;
                    reconnectAfter = null;
                }
            } catch (RuntimeException e) {
                synchronized (this) {
                    if (!stopped) {
                        reconnectAfter = nanoTime.getAsLong() + RECONNECT_DELAY_NANOS;
                    }
                }
                failure = e;
            }
        }
        if (opened != null) {
            LOG.info("Opened queue-count JMX connection"); // logged once per connect or reconnect, not on every queue read.
            return opened;
        }
        if (connector != null) {
            close(connector, failure);
        }
        throw failure;
    }

    private synchronized Session currentSession() {
        ensureRunning();
        if (reconnectAfter != null && nanoTime.getAsLong() - reconnectAfter < 0) {
            throw new InternalJMSException("Waiting to reconnect to the queue-count JMX server");
        }
        return session;
    }

    private synchronized void ensureRunning() {
        if (stopped) {
            throw new InternalJMSException("The queue-count JMX connection has been shut down");
        }
    }

    private boolean isTransportFailure(RuntimeException failure) {
        return ExceptionUtils.indexOfType(failure, IOException.class) >= 0
                && ExceptionUtils.indexOfType(failure, SecurityException.class) < 0
                && ExceptionUtils.indexOfType(failure, AccessException.class) < 0
                && ExceptionUtils.indexOfType(failure, InstanceNotFoundException.class) < 0;
    }

    private void retire(Session failedSession, RuntimeException failure) {
        synchronized (this) {
            // A concurrent reader may already have replaced this session.
            if (session != failedSession) {
                return;
            }
            session = null;
            reconnectAfter = nanoTime.getAsLong() + RECONNECT_DELAY_NANOS;
        }
        LOG.warn("Queue-count JMX connection failed; closing connection and retrying after [{}] seconds", RECONNECT_DELAY_SECONDS, failure);
        close(failedSession.connector, failure);
    }

    @PreDestroy
    void shutdown() {
        Session current;
        synchronized (this) {
            stopped = true;
            current = session;
            session = null;
        }
        if (current != null) {
            close(current.connector, null);
        }
    }

    private void close(JMXConnector connector, RuntimeException failure) {
        try {
            connector.close();
        } catch (IOException | RuntimeException closeFailure) {
            if (failure != null && failure != closeFailure) {
                failure.addSuppressed(closeFailure);
            } else {
                LOG.warn("Failed to close the queue-count JMX connection", closeFailure);
            }
        }
    }

    private static class Session {
        final JMXConnector connector;
        final MBeanServerConnection connection;

        Session(JMXConnector connector, MBeanServerConnection connection) {
            this.connector = connector;
            this.connection = connection;
        }
    }
}
