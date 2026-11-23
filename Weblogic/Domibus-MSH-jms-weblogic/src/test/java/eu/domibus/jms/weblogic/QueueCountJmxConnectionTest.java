package eu.domibus.jms.weblogic;

import eu.domibus.jms.spi.InternalJMSException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.management.InstanceNotFoundException;
import javax.management.MBeanServerConnection;
import javax.management.remote.JMXConnector;
import java.io.IOException;
import java.rmi.AccessException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QueueCountJmxConnectionTest {

    private final JMXHelper jmxHelper = mock(JMXHelper.class);
    private final JMXConnector first = mock(JMXConnector.class);
    private final JMXConnector replacement = mock(JMXConnector.class);
    private final MBeanServerConnection firstServer = mock(MBeanServerConnection.class);
    private final MBeanServerConnection replacementServer = mock(MBeanServerConnection.class);
    private final JMXOperation count = mock(JMXOperation.class);
    private final AtomicLong clock = new AtomicLong();
    private final QueueCountJmxConnection connection = new QueueCountJmxConnection(jmxHelper, clock::get);
    private final ExecutorService readers = Executors.newFixedThreadPool(2);

    @AfterEach
    void stopReaders() {
        readers.shutdownNow();
    }

    @Test
    void concurrentReadsUseTheSameConnectionWithoutSerializingOperations() throws Exception {
        stubConnections();
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch bothReading = new CountDownLatch(2);
        when(count.<Long>execute(firstServer)).thenAnswer(invocation -> {
            bothReading.countDown();
            assertTrue(bothReading.await(5, SECONDS));
            return 7L;
        });

        Future<Long> firstRead = readers.submit(() -> {
            start.await();
            return connection.read(count);
        });
        Future<Long> secondRead = readers.submit(() -> {
            start.await();
            return connection.read(count);
        });
        start.countDown();

        assertEquals(7L, firstRead.get(10, SECONDS).longValue());
        assertEquals(7L, secondRead.get(10, SECONDS).longValue());
        verify(jmxHelper).getQueueCountJMXConnector();
        verify(first, never()).close();
    }

    @Test
    void openFailureDefersTheNextAttemptForTenSeconds() {
        InternalJMSException refused = new InternalJMSException("Connection refused");
        when(jmxHelper.getQueueCountJMXConnector()).thenThrow(refused).thenReturn(replacement);
        when(jmxHelper.getDomainRuntimeMBeanServerConnection(replacement)).thenReturn(replacementServer);
        when(count.<Long>execute(replacementServer)).thenReturn(5L);

        assertSame(refused, assertThrows(InternalJMSException.class, () -> connection.read(count)));
        clock.set(SECONDS.toNanos(10) - 1);
        assertThrows(InternalJMSException.class, () -> connection.read(count));
        verify(jmxHelper).getQueueCountJMXConnector();
        clock.incrementAndGet();
        assertEquals(5L, connection.read(count));
    }

    @Test
    void partialOpenPublishesBackoffBeforeClosingAndPreservesOriginalFailure() throws Exception {
        stubConnections();
        InternalJMSException failure = new InternalJMSException("Unable to get server connection");
        IOException closeFailure = new IOException("Unable to close");
        when(jmxHelper.getDomainRuntimeMBeanServerConnection(first)).thenThrow(failure);
        CountDownLatch closing = new CountDownLatch(1);
        CountDownLatch allowClose = new CountDownLatch(1);
        doAnswer(invocation -> {
            closing.countDown();
            assertTrue(allowClose.await(10, SECONDS));
            throw closeFailure;
        }).when(first).close();

        Future<Long> partial = readers.submit(() -> connection.read(count));
        try {
            assertTrue(closing.await(5, SECONDS));
            Future<Long> duringClose = readers.submit(() -> connection.read(count));
            ExecutionException rejection = assertThrows(ExecutionException.class, () -> duringClose.get(5, SECONDS));
            assertTrue(rejection.getCause() instanceof InternalJMSException);
            verify(jmxHelper).getQueueCountJMXConnector();
        } finally {
            allowClose.countDown();
        }
        ExecutionException original = assertThrows(ExecutionException.class, () -> partial.get(5, SECONDS));
        assertSame(failure, original.getCause());
        assertArrayEquals(new Throwable[]{closeFailure}, failure.getSuppressed());
        verify(first).close();
        clock.addAndGet(SECONDS.toNanos(10));
        assertEquals(9L, connection.read(count));
        verify(jmxHelper, times(2)).getQueueCountJMXConnector();
    }

    @Test
    void missingQueueAndPermissionErrorsKeepTheConnectionUsable() throws Exception {
        stubConnections();
        for (Exception cause : new Exception[]{new InstanceNotFoundException(), new SecurityException(),
                new AccessException("Denied")}) {
            JMXOperation inaccessibleQueue = mock(JMXOperation.class);
            InternalJMSException failure = new InternalJMSException(cause);
            when(inaccessibleQueue.execute(firstServer)).thenThrow(failure);
            assertSame(failure, assertThrows(InternalJMSException.class, () -> connection.read(inaccessibleQueue)));
            assertEquals(4L, connection.read(count));
        }
        verify(jmxHelper).getQueueCountJMXConnector();
        verify(first, never()).close();
    }

    @Test
    void lateTransportFailureCannotRetireAReplacement() throws Exception {
        stubConnections();
        CountDownLatch oldReadStarted = new CountDownLatch(1);
        CountDownLatch failOldRead = new CountDownLatch(1);
        InternalJMSException lateFailure = new InternalJMSException(new IOException("Old session disconnected"));
        JMXOperation delayed = mock(JMXOperation.class);
        when(delayed.execute(firstServer)).thenAnswer(invocation -> {
            oldReadStarted.countDown();
            assertTrue(failOldRead.await(10, SECONDS));
            throw lateFailure;
        });
        JMXOperation broken = mock(JMXOperation.class);
        InternalJMSException failure = new InternalJMSException("Count failed",
                new InternalJMSException(new IOException("Connection lost")));
        when(broken.execute(firstServer)).thenThrow(failure);

        Future<Long> oldRead = readers.submit(() -> connection.read(delayed));
        try {
            assertTrue(oldReadStarted.await(5, SECONDS));
            assertSame(failure, assertThrows(InternalJMSException.class, () -> connection.read(broken)));
            verify(first).close();
            assertThrows(InternalJMSException.class, () -> connection.read(count));
            verify(jmxHelper).getQueueCountJMXConnector();
            clock.addAndGet(SECONDS.toNanos(10));
            assertEquals(9L, connection.read(count));
        } finally {
            failOldRead.countDown();
        }
        ExecutionException result = assertThrows(ExecutionException.class, () -> oldRead.get(5, SECONDS));
        assertSame(lateFailure, result.getCause());
        assertEquals(9L, connection.read(count));
        verify(jmxHelper, times(2)).getQueueCountJMXConnector();
        verify(first).close();
        verify(replacement, never()).close();
    }

    @Test
    void shutdownClosesOnceAndPreventsReopening() throws Exception {
        stubConnections();
        assertEquals(4L, connection.read(count));
        connection.shutdown();
        connection.shutdown();
        clock.addAndGet(SECONDS.toNanos(10));
        assertThrows(InternalJMSException.class, () -> connection.read(count));
        verify(jmxHelper).getQueueCountJMXConnector();
        verify(first).close();
    }

    @Test
    void shutdownCompletesWhileTheFirstConnectorIsOpening() throws Exception {
        CountDownLatch opening = new CountDownLatch(1);
        CountDownLatch allowOpen = new CountDownLatch(1);
        when(jmxHelper.getQueueCountJMXConnector()).thenAnswer(invocation -> {
            opening.countDown();
            assertTrue(allowOpen.await(10, SECONDS));
            return first;
        });
        Future<Long> openingRead = readers.submit(() -> connection.read(count));
        try {
            assertTrue(opening.await(5, SECONDS));
            readers.submit(connection::shutdown).get(5, SECONDS);
            Future<Long> afterShutdown = readers.submit(() -> connection.read(count));
            ExecutionException rejected = assertThrows(ExecutionException.class, () -> afterShutdown.get(5, SECONDS));
            assertTrue(rejected.getCause() instanceof InternalJMSException);
            verify(jmxHelper).getQueueCountJMXConnector();
            verify(first, never()).close();
        } finally {
            allowOpen.countDown();
        }
        ExecutionException rejected = assertThrows(ExecutionException.class, () -> openingRead.get(5, SECONDS));
        assertTrue(rejected.getCause() instanceof InternalJMSException);
        connection.shutdown();
        verify(first).close();
        verify(jmxHelper, never()).getDomainRuntimeMBeanServerConnection(first);
        verifyNoInteractions(count);
    }

    private void stubConnections() {
        when(jmxHelper.getQueueCountJMXConnector()).thenReturn(first, replacement);
        when(jmxHelper.getDomainRuntimeMBeanServerConnection(first)).thenReturn(firstServer);
        when(jmxHelper.getDomainRuntimeMBeanServerConnection(replacement)).thenReturn(replacementServer);
        when(count.<Long>execute(firstServer)).thenReturn(4L);
        when(count.<Long>execute(replacementServer)).thenReturn(9L);
    }
}
