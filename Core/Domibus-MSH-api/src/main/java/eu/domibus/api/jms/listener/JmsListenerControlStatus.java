package eu.domibus.api.jms.listener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A snapshot of the JMS listeners on one server. */
public final class JmsListenerControlStatus {

    private final String serverName;
    private final boolean shuttingDown;
    private final List<JmsListenerStatus> listeners;

    public JmsListenerControlStatus(String serverName, boolean shuttingDown, List<JmsListenerStatus> listeners) {
        this.serverName = serverName;
        this.shuttingDown = shuttingDown;
        this.listeners = Collections.unmodifiableList(new ArrayList<>(listeners));
    }

    public String getServerName() {
        return serverName;
    }

    public boolean isShuttingDown() {
        return shuttingDown;
    }

    public List<JmsListenerStatus> getListeners() {
        return listeners;
    }
}
