package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.catalogo.dto.PlatoResponseDTO;
import com.restopilot.backend.modules.catalogo.service.PlatoService;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.PlatoChat;
import com.restopilot.backend.security.AccesoRestaurante;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OperarCartaChatTest {
    @Test
    void consultaAgotadosConAlternativasYPreparaUnSoloLote() {
        var platos = mock(PlatoService.class);
        var acceso = mock(AccesoRestaurante.class);
        var lomo = plato(1L, "Lomo saltado", false);
        var chaufa = plato(2L, "Chaufa", true);
        when(platos.listarPorRestaurante(1L)).thenReturn(List.of(lomo, chaufa));
        when(platos.cambiarDisponibilidadAsistente(1L, List.of(1L, 2L), true)).thenReturn(List.of(
                new PlatoService.ResultadoDisponibilidad(1L, lomo, "Actualizado."),
                new PlatoService.ResultadoDisponibilidad(2L, chaufa, "Ya tenía ese estado.")));
        var flujo = new OperarCartaChat(platos, mock(ConversacionesAgente.class), acceso);

        var agotados = flujo.consultar("¿que platos estan agotados?", null, 1L, null);
        assertNull(agotados.cambio());
        assertEquals(List.of("Lomo saltado", "Chaufa"), agotados.respuesta().platos().stream().map(PlatoChat::nombre).toList());
        assertTrue(agotados.respuesta().platos().getLast().motivo().contains("misma categoría"));

        var propuesta = flujo.consultar("reactiva el lomo y el chaufa", null, 1L, null);
        assertEquals(List.of(1L, 2L), propuesta.cambio().ids());
        verify(platos, never()).cambiarDisponibilidadAsistente(anyLong(), anyList(), anyBoolean());
        var resultado = flujo.confirmar(1L, propuesta.cambio());
        assertEquals("Ya tenía ese estado.", resultado.platos().getLast().motivo());
        verify(platos).cambiarDisponibilidadAsistente(1L, List.of(1L, 2L), true);
    }

    private static PlatoResponseDTO plato(Long id, String nombre, boolean disponible) {
        var plato = new PlatoResponseDTO();
        plato.setId(id);
        plato.setNombre(nombre);
        plato.setDisponible(disponible);
        plato.setCategoriaId(3L);
        plato.setPrecio(new BigDecimal("23.50"));
        return plato;
    }
}
