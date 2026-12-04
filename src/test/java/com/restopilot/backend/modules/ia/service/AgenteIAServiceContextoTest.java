package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.Estado;
import com.restopilot.backend.modules.reportes.dto.ReporteResponseDTO;
import com.restopilot.backend.modules.reportes.dto.TipoReporte;
import com.restopilot.backend.modules.reportes.service.ReporteService;
import com.restopilot.backend.security.AccesoRestaurante;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.ObjectProvider;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AgenteIAServiceContextoTest {
    private static final Long RESTAURANTE = 1L;
    private static final LocalDate INICIO = LocalDate.of(2026, 11, 1);
    private static final LocalDate FIN = LocalDate.of(2026, 11, 15);
    private static final RangoReporte ANTERIOR = new RangoReporte(INICIO, FIN);

    private final ChatModel modelo = mock(ChatModel.class);
    private final ReporteService reportes = mock(ReporteService.class);
    private final AccesoRestaurante acceso = mock(AccesoRestaurante.class);

    @SuppressWarnings("unchecked")
    private final ObjectProvider<ChatModel> modelos = mock(ObjectProvider.class);

    private AgenteIAService servicio() {
        when(modelos.getIfAvailable()).thenReturn(modelo);
        return new AgenteIAService(modelos, reportes, acceso);
    }

    @Test
    void reutilizaElUltimoRangoCuandoSePideElMismoRango() {
        when(reportes.generarReporte(INICIO, FIN, TipoReporte.PLATOS)).thenReturn(reportePlatos());

        var respuesta = servicio().responderAdministrativo(
                "Ahora muéstrame los platos más vendidos para el mismo rango", RESTAURANTE, ANTERIOR);

        assertEquals(Estado.ANSWER, respuesta.estado());
        assertEquals(INICIO, respuesta.datos().fechaInicio());
        assertEquals(FIN, respuesta.datos().fechaFin());
        assertTrue(respuesta.mensaje().contains("2026-11-01 a 2026-11-15"));
        verify(reportes).generarReporte(INICIO, FIN, TipoReporte.PLATOS);
        verifyNoInteractions(modelo);
    }

    @Test
    void pideLasFechasCuandoSeRefiereAlRangoAnteriorSinContexto() {
        var respuesta = servicio().responderAdministrativo(
                "Ahora muéstrame los platos más vendidos para el mismo rango", RESTAURANTE, null);

        assertEquals(Estado.CLARIFICATION_REQUIRED, respuesta.estado());
        assertTrue(respuesta.mensaje().contains("No tengo un rango de fechas previo"));
        verifyNoInteractions(modelo, reportes);
    }

    @Test
    void usaYActualizaElContextoCuandoLlegaUnRangoExplicitoNuevo() {
        var nuevoInicio = LocalDate.of(2026, 12, 1);
        var nuevoFin = LocalDate.of(2026, 12, 10);
        when(reportes.generarReporte(nuevoInicio, nuevoFin, TipoReporte.PLATOS)).thenReturn(reportePlatos());
        simularHerramienta("platosMasVendidos", nuevoInicio.toString(), nuevoFin.toString());

        var respuesta = servicio().responderAdministrativo(
                "Ahora muéstrame los platos más vendidos del 1 al 10 de diciembre de 2026",
                RESTAURANTE, ANTERIOR);

        assertEquals(Estado.ANSWER, respuesta.estado());
        assertEquals(nuevoInicio, respuesta.datos().fechaInicio());
        assertEquals(nuevoFin, respuesta.datos().fechaFin());
        verify(reportes).generarReporte(nuevoInicio, nuevoFin, TipoReporte.PLATOS);
        verify(reportes, never()).generarReporte(INICIO, FIN, TipoReporte.PLATOS);
    }

    @Test
    void cambiaElPeriodoParaCadaIndicadorSinVolverAInterpretarLaMetrica() {
        var inicio = LocalDate.of(2026, 3, 1);
        var fin = LocalDate.of(2026, 10, 31);
        for (var tipo : List.of(TipoReporte.PLATOS, TipoReporte.PAGOS, TipoReporte.ATENCIONES, TipoReporte.DEMANDA)) {
            when(reportes.generarReporte(inicio, fin, tipo)).thenReturn(reportePlatos());
            var anterior = new RangoReporte(INICIO, FIN, tipo);
            var respuesta = servicio().responderAdministrativo("y de marzo a octubre de 2026", RESTAURANTE, anterior);
            assertEquals(tipo, respuesta.datos().tipo());
            assertEquals(inicio, respuesta.datos().fechaInicio());
            assertEquals(fin, respuesta.datos().fechaFin());
            assertTrue(respuesta.mensaje().contains("2026-03-01 a 2026-10-31"));
            verify(reportes).generarReporte(inicio, fin, tipo);
        }
        verifyNoInteractions(modelo);
    }

    @Test
    void noUsaElRangoAnteriorSiElNuevoEsInvalido() {
        var anterior = new RangoReporte(INICIO, FIN, TipoReporte.PLATOS);
        for (String mensaje : List.of("y de octubre a marzo de 2026", "del 1 al 31 de abril de 2026", "y de marzo a octubre")) {
            assertEquals(Estado.CLARIFICATION_REQUIRED,
                    servicio().responderAdministrativo(mensaje, RESTAURANTE, anterior).estado());
        }
        verifyNoInteractions(modelo, reportes);
    }

    @Test
    void unaMetricaExplicitaTienePrioridadSobreLaAnterior() {
        when(reportes.generarReporte(INICIO, FIN, TipoReporte.PLATOS)).thenReturn(reportePlatos());
        var anterior = new RangoReporte(INICIO, FIN, TipoReporte.ATENCIONES);
        var respuesta = servicio().responderAdministrativo("Platos para el mismo rango", RESTAURANTE, anterior);
        assertEquals(TipoReporte.PLATOS, respuesta.datos().tipo());
        verifyNoInteractions(modelo);
    }

    @Test
    void inyectaElRangoAnteriorEnElPromptCuandoNoPuedeResolverLaMetrica() {
        AtomicReference<Prompt> capturado = new AtomicReference<>();
        when(modelo.call(any(Prompt.class))).thenAnswer(invocation -> {
            capturado.set(invocation.getArgument(0));
            return new ChatResponse(List.of(new Generation(new AssistantMessage("¿Qué indicador quieres consultar?"))));
        });

        var respuesta = servicio().responderAdministrativo(
                "¿Y ahora con el mismo rango?", RESTAURANTE, ANTERIOR);

        assertEquals(Estado.ANSWER, respuesta.estado());
        assertNotNull(capturado.get());
        String sistema = capturado.get().getSystemMessage().getText();
        assertTrue(sistema.contains("2026-11-01 a 2026-11-15"));
        assertTrue(sistema.contains("usa exactamente esas fechas"));
        String usuario = capturado.get().getUserMessage().getText();
        assertTrue(usuario.contains("Rango al que se refiere: 2026-11-01 a 2026-11-15"));
    }

    private ReporteResponseDTO reportePlatos() {
        return new ReporteResponseDTO("ok", List.of("Lomo saltado (5 unidades)"),
                null, null, null, null);
    }

    private void simularHerramienta(String nombre, String inicio, String fin) {
        doAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            var opciones = (ToolCallingChatOptions) prompt.getOptions();
            var herramienta = opciones.getToolCallbacks().stream()
                    .filter(tool -> nombre.equals(tool.getToolDefinition().name())).findFirst().orElseThrow();
            herramienta.call("{\"fechaInicio\":\"%s\",\"fechaFin\":\"%s\"}".formatted(inicio, fin));
            return new ChatResponse(List.of(new Generation(new AssistantMessage("Respuesta simulada"))));
        }).when(modelo).call(any(Prompt.class));
    }
}
