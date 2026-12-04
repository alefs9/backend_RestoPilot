package com.restopilot.backend.modules.ia.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record ChatIARequestDTO(
        @NotBlank @Size(max = 2000) String mensaje,
        @Positive Long restauranteId,
        UUID conversacionId
) {
    public ChatIARequestDTO(String mensaje, Long restauranteId) {
        this(mensaje, restauranteId, null);
    }
}
