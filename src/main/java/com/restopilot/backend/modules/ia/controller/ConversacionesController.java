package com.restopilot.backend.modules.ia.controller;

import com.restopilot.backend.modules.ia.dto.ChatIARequestDTO;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.ia.service.AgenteIAService;
import com.restopilot.backend.modules.ia.service.ConversacionesAgente;
import com.restopilot.backend.modules.ia.service.RouterConversacional;
import com.restopilot.backend.security.AccesoRestaurante;
import com.restopilot.backend.security.CurrentUser;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/ia/conversaciones")
@PreAuthorize("hasAnyRole('CLIENTE', 'DUENO', 'ADMINISTRADOR')")
@RequiredArgsConstructor
public class ConversacionesController {
    private final ConversacionesAgente conversaciones;
    private final RouterConversacional router;
    private final CurrentUser actual;
    private final AccesoRestaurante acceso;

    @GetMapping
    public List<ConversacionesAgente.Resumen> listar(@RequestParam(required = false) Long restauranteId) {
        return conversaciones.listar(ambito(restauranteId));
    }

    @GetMapping("/{id}")
    public ConversacionesAgente.Conversacion abrir(@PathVariable UUID id, @RequestParam(required = false) Long restauranteId) {
        return conversaciones.abrir(ambito(restauranteId), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void eliminar(@PathVariable UUID id, @RequestParam(required = false) Long restauranteId) {
        conversaciones.eliminar(ambito(restauranteId), id);
    }

    @PostMapping("/mensajes")
    public RouterConversacional.Turno enviar(@Valid @RequestBody ChatIARequestDTO solicitud,
                                               @RequestParam(required = false) UUID conversacionId) {
        if (solicitud.conversacionId() != null && conversacionId != null
                && !solicitud.conversacionId().equals(conversacionId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "El identificador de conversación no coincide entre el cuerpo y la consulta.");
        }
        UUID id = solicitud.conversacionId() != null ? solicitud.conversacionId() : conversacionId;
        return router.enviar(ambito(solicitud.restauranteId()), id,
                solicitud.mensaje(), solicitud.restauranteId());
    }

    @PostMapping("/{id}/confirmaciones/{confirmacion}")
    public ChatIAResponseDTO confirmar(@PathVariable UUID id, @PathVariable UUID confirmacion,
                                       @RequestParam(required = false) Long restauranteId) {
        return router.confirmar(ambito(restauranteId), id, confirmacion);
    }

    @DeleteMapping("/{id}/confirmaciones/{confirmacion}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void descartar(@PathVariable UUID id, @PathVariable UUID confirmacion,
                          @RequestParam(required = false) Long restauranteId) {
        conversaciones.descartar(ambito(restauranteId), id, confirmacion);
    }

    @ExceptionHandler(AgenteIAService.FalloChat.class)
    public ResponseEntity<AgenteIAController.ErrorChat> errorAgente(AgenteIAService.FalloChat error) {
        return ResponseEntity.status(error.estado())
                .body(new AgenteIAController.ErrorChat(error.codigo(), error.getMessage()));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<AgenteIAController.ErrorChat> errorConversacion(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode())
                .body(new AgenteIAController.ErrorChat("CONVERSACION", error.getReason()));
    }

    private ConversacionesAgente.Ambito ambito(Long restauranteId) {
        var usuario = actual.get();
        var rol = usuario.getRol().name();
        Long restaurante = null;
        if (!rol.equals("CLIENTE")) {
            restaurante = restauranteId == null ? actual.getRestauranteId() : restauranteId;
            acceso.exigirGestion(restaurante);
        }
        if (!conversaciones.disponible()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "El historial del asistente todavía no está configurado.");
        }
        return new ConversacionesAgente.Ambito(usuario.getId(), rol, restaurante);
    }
}
