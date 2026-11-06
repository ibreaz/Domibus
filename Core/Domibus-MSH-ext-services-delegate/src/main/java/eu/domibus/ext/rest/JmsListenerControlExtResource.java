package eu.domibus.ext.rest;

import eu.domibus.api.jms.listener.JmsListenerControlConflictException;
import eu.domibus.api.jms.listener.JmsListenerControlService;
import eu.domibus.api.jms.listener.JmsListenerControlStatus;
import eu.domibus.ext.domain.ErrorDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/ext/jms/listeners")
@PreAuthorize("@authUtils.isAPAdmin()")
@SecurityRequirement(name = "DomibusBasicAuth")
@Tag(name = "JMS listeners", description = "In a cluster, address the intended server directly for commands and status. "
        + "Commands act on listeners present on that server across all domains at the time of the request. "
        + "They exclude the cluster command listener and do not affect listeners added later.")
@ApiResponses({
        @ApiResponse(responseCode = "401", description = "Access point administrator role required"),
        @ApiResponse(responseCode = "403", description = "Missing or invalid credentials")
})
public class JmsListenerControlExtResource {

    private final JmsListenerControlService controlService;

    public JmsListenerControlExtResource(JmsListenerControlService controlService) {
        this.controlService = controlService;
    }

    @GetMapping("/status")
    @Operation(summary = "Get JMS listener status on this server", description = "Reports each listener's domain when known, "
            + "running state, pending operation and error. A stopped listener can still have messages in flight.")
    public JmsListenerControlStatus getStatus() {
        return controlService.getStatus();
    }

    @PostMapping("/stop")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Stop JMS listeners on this server", description = "Poll /ext/jms/listeners/status on the same server "
            + "to follow progress. A stopped listener can still have messages in flight. ")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Stop accepted; current status returned", useReturnTypeSchema = true),
            @ApiResponse(responseCode = "409", description = "Conflicting lifecycle operation or server shutdown",
                    content = @Content(schema = @Schema(implementation = ErrorDTO.class)))
    })
    public JmsListenerControlStatus stop() {
        return controlService.stop();
    }

    @PostMapping("/start")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Start JMS listeners on this server", description = "Starts every eligible listener that is stopped, "
            + "regardless of how it was stopped. Poll /ext/jms/listeners/status on the same server to follow progress.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Start accepted; current status returned", useReturnTypeSchema = true),
            @ApiResponse(responseCode = "409", description = "Conflicting lifecycle operation or server shutdown",
                    content = @Content(schema = @Schema(implementation = ErrorDTO.class)))
    })
    public JmsListenerControlStatus start() {
        return controlService.start();
    }

    @ExceptionHandler(JmsListenerControlConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorDTO handleControlConflict(JmsListenerControlConflictException conflict) {
        return new ErrorDTO(conflict.getMessage());
    }
}
