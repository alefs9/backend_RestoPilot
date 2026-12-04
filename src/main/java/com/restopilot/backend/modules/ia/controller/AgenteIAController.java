package com.restopilot.backend.modules.ia.controller;

import com.restopilot.backend.modules.ia.dto.ChatIARequestDTO;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.ia.service.AgenteIAService;
import com.restopilot.backend.modules.ia.service.AgenteClienteService;
import com.restopilot.backend.modules.ia.service.ConversacionesAgente;
import com.restopilot.backend.modules.ia.service.RouterConversacional;
import com.restopilot.backend.security.AccesoRestaurante;
import com.restopilot.backend.security.CurrentUser;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/ia")
@RequiredArgsConstructor
public class AgenteIAController {
    private final AgenteIAService agente;
    private final AgenteClienteService agenteCliente;
    private final RouterConversacional router;
    private final ConversacionesAgente conversaciones;
    private final AccesoRestaurante accesoRestaurante;
    private final CurrentUser currentUser;

    @PostMapping("/admin/chat")
    @PreAuthorize("hasAnyRole('DUENO', 'ADMINISTRADOR')")
    public ChatIAResponseDTO chat(@Valid @RequestBody ChatIARequestDTO solicitud,
                                  @RequestParam(required = false) UUID conversacionId) {
        Long restauranteId = solicitud.restauranteId() == null
                ? currentUser.getRestauranteId() : solicitud.restauranteId();
        accesoRestaurante.exigirGestion(restauranteId);
        if (solicitud.conversacionId() != null && conversacionId != null
                && !solicitud.conversacionId().equals(conversacionId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "El identificador de conversación no coincide entre el cuerpo y la consulta.");
        }
        UUID id = solicitud.conversacionId() != null ? solicitud.conversacionId() : conversacionId;
        if (id == null) {
            return agente.responderAdministrativo(solicitud.mensaje(), restauranteId);
        }
        if (!conversaciones.disponible()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "El historial del asistente todavía no está configurado.");
        }
        var usuario = currentUser.get();
        var ambito = new ConversacionesAgente.Ambito(usuario.getId(), usuario.getRol().name(), restauranteId);
        return router.enviar(ambito, id, solicitud.mensaje(), restauranteId).respuesta();
    }

    @PostMapping("/cliente/chat")
    @PreAuthorize("hasRole('CLIENTE')")
    public ChatIAResponseDTO chatCliente(@Valid @RequestBody ChatIARequestDTO solicitud) {
        return agenteCliente.responder(solicitud.mensaje(), currentUser.get().getId(), solicitud.restauranteId());
    }

    @ExceptionHandler(AgenteIAService.FalloChat.class)
    public ResponseEntity<ErrorChat> errorChat(AgenteIAService.FalloChat error) {
        return ResponseEntity.status(error.estado())
                .body(new ErrorChat(error.codigo(), error.getMessage()));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorChat> errorConversacion(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode())
                .body(new ErrorChat("CONVERSACION", error.getReason()));
    }

    public record ErrorChat(String codigo, String mensaje) {}
}
