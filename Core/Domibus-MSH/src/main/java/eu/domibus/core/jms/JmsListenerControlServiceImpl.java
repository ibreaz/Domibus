package eu.domibus.core.jms;

import eu.domibus.api.jms.listener.JmsListenerControlConflictException;
import eu.domibus.api.jms.listener.JmsListenerControlService;
import eu.domibus.api.jms.listener.JmsListenerControlStatus;
import eu.domibus.api.jms.listener.JmsListenerStatus;
import eu.domibus.api.server.ServerInfoService;
import eu.domibus.core.jms.JmsListenerInventory.Listener;
import eu.domibus.core.jms.multitenancy.DomainMessageListenerContainerImpl;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.jms.listener.DefaultMessageListenerContainer;
import org.springframework.jms.listener.MessageListenerContainer;
import org.springframework.stereotype.Service;

import javax.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Controls existing listeners on this node without destroying their JMS infrastructure. */
@Service
public class JmsListenerControlServiceImpl implements JmsListenerControlService {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JmsListenerControlServiceImpl.class);

    private enum Action { STARTING, STOPPING }

    private final JmsListenerInventory inventory;
    private final ServerInfoService serverInfoService;
    // The server's listener WorkManager may already be refusing new work when WebLogic closes the context.
    private final ExecutorService workers = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "domibus-jms-listener-control");
        thread.setDaemon(true);
        return thread;
    });

    // Protects our bookkeeping only. Never call the JMS provider or discover Spring beans under this lock.
    private final Object lock = new Object();
    private final Map<MessageListenerContainer, State> states = new IdentityHashMap<>();
    private List<State> current = List.of();
    private boolean shuttingDown;
    private int dispatchingBatches;
    private boolean destroyed;

    public JmsListenerControlServiceImpl(JmsListenerInventory inventory, ServerInfoService serverInfoService) {
        this.inventory = inventory;
        this.serverInfoService = serverInfoService;
    }

    @Override
    public JmsListenerControlStatus start() {
        return request(Action.STARTING);
    }

    @Override
    public JmsListenerControlStatus stop() {
        return request(Action.STOPPING);
    }

    private JmsListenerControlStatus request(Action action) {
        synchronized (lock) {
            requireOpen();
        }
        String serverName = serverInfoService.getServerName();
        LOG.debug("Requesting JMS listener operation [{}] on server [{}]", action, serverName);

        List<Listener> listeners = inventory.snapshot();
        JmsListenerControlStatus accepted;
        synchronized (lock) {
            requireOpen();
            for (State state : states.values()) {
                if (state.action != null) {
                    if (state.action != action) {
                        throw new JmsListenerControlConflictException("A conflicting JMS listener operation is in progress.");
                    }
                    return status(serverName); // Same operation: do not queue duplicate work.
                }
            }
            refresh(listeners);
            submitBatch(action, false);
            accepted = status(serverName);
        }
        LOG.info("Accepted JMS listener operation [{}] on server [{}]", action, serverName);
        return accepted;
    }

    private void requireOpen() {
        if (shuttingDown || destroyed) {
            throw new JmsListenerControlConflictException("This server is shutting down.");
        }
    }

    @Override
    public JmsListenerControlStatus getStatus() {
        String serverName = serverInfoService.getServerName();
        synchronized (lock) {
            if (shuttingDown || destroyed) {
                return status(serverName);
            }
        }
        List<Listener> listeners = inventory.snapshot();
        List<State> visible;
        synchronized (lock) {
            if (shuttingDown || destroyed) {
                return status(serverName);
            }
            refresh(listeners);
            visible = current;
        }
        visible.forEach(this::observeIdleListener);
        synchronized (lock) {
            return status(serverName);
        }
    }

    /** Called under lock; retain pending operations even if a concurrent configuration change removes their container. */
    private void refresh(List<Listener> listeners) {
        Map<MessageListenerContainer, State> visible = new IdentityHashMap<>();
        List<State> ordered = new ArrayList<>(listeners.size());
        for (Listener listener : listeners) {
            State state = states.computeIfAbsent(listener.container(), ignored -> new State(listener));
            LOG.debug("JMS listener [{}], domain [{}]: running [{}], action [{}], error [{}]", listener.name(), listener.domain(), state.running, state.action, state.error);
            visible.put(listener.container(), state);
            ordered.add(state);
        }
        states.entrySet().removeIf(entry -> entry.getValue().action == null && !visible.containsKey(entry.getKey()));
        current = ordered;
    }

    /** Reserve the whole snapshot atomically, then dispatch individual calls without holding the lock. */
    private void submitBatch(Action action, boolean includeController) {
        List<State> newWork = new ArrayList<>();
        for (State state : current) {
            if (!includeController && state.listener.controller()) {
                continue;
            }
            if (state.action == null) {
                newWork.add(state);
            }
            state.action = action;
            state.revision++;
            state.error = null;
        }
        if (newWork.isEmpty()) {
            return;
        }
        dispatchingBatches++;
        workers.execute(() -> {
            try {
                newWork.forEach(state -> workers.execute(() -> applyRequestedAction(state)));
            } finally {
                synchronized (lock) {
                    dispatchingBatches--;
                    closeWorkersIfDestroyed();
                }
            }
        });
    }

    private void applyRequestedAction(State state) {
        MessageListenerContainer container = state.listener.container();
        while (true) {
            Action action;
            synchronized (lock) {
                action = state.action;
            }
            Boolean running = null;
            String error = null;
            try {
                if (action == Action.STOPPING) {
                    container.stop();
                } else if (!container.isRunning()) {
                    container.start();
                }
                running = container.isRunning();
            } catch (RuntimeException | LinkageError ex) {
                error = action + " failed: " + ex.getClass().getSimpleName();
                LOG.error("Could not complete [{}] for JMS listener [{}], domain [{}]", action, state.listener.name(), state.listener.domain(), ex);
            }
            synchronized (lock) {
                state.running = running;
                if (state.action == action) {
                    state.error = error;
                    state.action = null;
                    return;
                }
                // WebLogic requested a terminal stop while start was in progress. Stop on this same worker.
            }
        }
    }

    private void observeIdleListener(State state) {
        MessageListenerContainer container = state.listener.container();
        long revision;
        synchronized (lock) {
            if (state.action != null || state.observing || shuttingDown || destroyed) {
                return;
            }
            state.observing = true;
            revision = state.revision;
            // For third-party plugins even isRunning() may call the provider. Never block the status request on it.
            if (container.getClass() != DefaultMessageListenerContainer.class && container.getClass() != DomainMessageListenerContainerImpl.class) {
                workers.execute(() -> observe(state, revision));
                return;
            }
        }
        observe(state, revision);
    }

    private void observe(State state, long revision) {
        Boolean running = null;
        try {
            running = state.listener.container().isRunning();
        } catch (RuntimeException ex) {
            LOG.warn("Could not read running state for JMS listener [{}]", state.listener.name(), ex);
        } finally {
            synchronized (lock) {
                if (state.revision == revision) {
                    state.running = running;
                }
                state.observing = false;
            }
        }
    }

    /** Freeze the registered targets before returning to Spring teardown, even when the grace period is zero. */
    public void stopForShutdown() {
        synchronized (lock) {
            if (shuttingDown || destroyed) {
                return;
            }
            shuttingDown = true;
            stopPendingStarts();
        }
        List<Listener> listeners = inventory.snapshot();
        synchronized (lock) {
            refresh(listeners);
            submitBatch(Action.STOPPING, true);
        }
    }

    public void logPendingShutdownStops() {
        List<JmsListenerStatus> unfinished;
        synchronized (lock) {
            unfinished = states.values().stream().filter(state -> state.action != null || state.error != null).map(State::status).toList();
        }
        for (JmsListenerStatus listener : unfinished) {
            LOG.warn("JMS listener [{}], domain [{}]: pending operation [{}], error [{}] at the end of the WebLogic grace period",
                    listener.getName(), listener.getDomain(), listener.getOperation(), listener.getError());
        }
    }

    @PreDestroy
    public void close() {
        synchronized (lock) {
            destroyed = true;
            stopPendingStarts();
            closeWorkersIfDestroyed();
        }
    }

    private void stopPendingStarts() {
        for (State state : states.values()) {
            if (state.action == Action.STARTING) {
                state.action = Action.STOPPING; // Its existing worker will stop it after an in-flight start returns.
            }
        }
    }

    private void closeWorkersIfDestroyed() {
        if (destroyed && dispatchingBatches == 0) {
            workers.shutdown(); // Finish accepted stop requests; never wait for a blocked provider during teardown.
        }
    }

    private JmsListenerControlStatus status(String serverName) {
        return new JmsListenerControlStatus(serverName, shuttingDown || destroyed, current.stream().map(State::status).toList());
    }

    private static class State {
        final Listener listener;
        Action action;
        Boolean running;
        String error;
        boolean observing;
        long revision;

        State(Listener listener) {
            this.listener = listener;
        }

        JmsListenerStatus status() {
            return new JmsListenerStatus(listener.name(), listener.domain(), running, listener.controller(), action == null ? null : action.name(), error);
        }
    }
}
