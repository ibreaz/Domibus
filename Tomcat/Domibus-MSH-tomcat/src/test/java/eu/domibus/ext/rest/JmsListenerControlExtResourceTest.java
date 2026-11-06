package eu.domibus.ext.rest;

import eu.domibus.api.jms.listener.JmsListenerControlConflictException;
import eu.domibus.api.jms.listener.JmsListenerControlService;
import eu.domibus.api.jms.listener.JmsListenerControlStatus;
import eu.domibus.api.jms.listener.JmsListenerStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class JmsListenerControlExtResourceTest {

    private static final String BASE_PATH = "/ext/jms/listeners";

    @Mock
    private JmsListenerControlService controlService;

    @InjectMocks
    private JmsListenerControlExtResource resource;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(resource).build();
    }

    @Test
    void getStatusReturnsTheLocalListenerSnapshot() throws Exception {
        JmsListenerStatus controller = new JmsListenerStatus("controllerListener", null, true, true, null, null);
        when(controlService.getStatus()).thenReturn(new JmsListenerControlStatus("sv1", false, List.of(controller)));

        mvc.perform(get(BASE_PATH + "/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serverName").value("sv1"))
                .andExpect(jsonPath("$.shuttingDown").value(false))
                .andExpect(jsonPath("$.listeners[0].name").value("controllerListener"))
                .andExpect(jsonPath("$.listeners[0].running").value(true))
                .andExpect(jsonPath("$.listeners[0].administrativelyExcluded").value(true));
    }

    @Test
    void stopReturnsAcceptedWithThePendingOperation() throws Exception {
        when(controlService.stop()).thenReturn(dispatcherSnapshot(true, "STOPPING"));

        mvc.perform(post(BASE_PATH + "/stop"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.listeners[0].domain").value("default"))
                .andExpect(jsonPath("$.listeners[0].running").value(true))
                .andExpect(jsonPath("$.listeners[0].operation").value("STOPPING"));
    }

    @Test
    void startReturnsAcceptedWithThePendingOperation() throws Exception {
        when(controlService.start()).thenReturn(dispatcherSnapshot(false, "STARTING"));

        mvc.perform(post(BASE_PATH + "/start"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.listeners[0].running").value(false))
                .andExpect(jsonPath("$.listeners[0].operation").value("STARTING"));
    }

    @Test
    void conflictingCommandReturnsConflictWithTheServiceMessage() throws Exception {
        String reason = "A stop is already in progress.";
        when(controlService.start()).thenThrow(new JmsListenerControlConflictException(reason));

        mvc.perform(post(BASE_PATH + "/start"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(reason));
    }

    private JmsListenerControlStatus dispatcherSnapshot(boolean running, String operation) {
        JmsListenerStatus dispatcher = new JmsListenerStatus("dispatchContainer", "default", running, false, operation, null);
        return new JmsListenerControlStatus("sv1", false, List.of(dispatcher));
    }
}
