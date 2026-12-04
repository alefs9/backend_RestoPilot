package com.restopilot.backend.modules.ia.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restopilot.backend.modules.catalogo.dto.PlatoResponseDTO;
import com.restopilot.backend.modules.catalogo.service.PlatoService;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.reportes.dto.TipoReporte;
import com.restopilot.backend.modules.reservas.dto.MesaDisponibilidadDTO;
import com.restopilot.backend.modules.reservas.service.ReservaService;
import com.restopilot.backend.modules.restaurante.dto.RestauranteResponseDTO;
import com.restopilot.backend.modules.restaurante.service.ConsultaRestauranteService;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RouterConversacionalTest {
    private final ChatModel modelo = mock(ChatModel.class);
    private final ConversacionesAgente chats = mock(ConversacionesAgente.class);
    private final ReservaService reservas = mock(ReservaService.class);
    private final PlatoService platos = mock(PlatoService.class);
    private final ConsultaRestauranteService restaurantes = mock(ConsultaRestauranteService.class);
    private final AgenteIAService administrativo = mock(AgenteIAService.class);
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final UUID id = UUID.randomUUID();
    private final StaticListableBeanFactory beans = new StaticListableBeanFactory();
    private ConversacionesAgente.Estado estado;

    RouterConversacionalTest() {
        beans.addBean("modelo", modelo);
        when(chats.escribir(any())).thenAnswer(call -> json.writeValueAsString(call.getArgument(0)));
        when(chats.leer(anyString(), eq(RouterConversacional.Borrador.class)))
                .thenAnswer(call -> json.readValue(call.getArgument(0, String.class), RouterConversacional.Borrador.class));
        when(chats.guardar(any(), nullable(ConversacionesAgente.Estado.class), anyString(),
                any(), nullable(String.class), nullable(UUID.class), anyBoolean(), nullable(Long.class))).thenAnswer(call -> {
            var respuesta = call.getArgument(3, ChatIAResponseDTO.class);
            var anterior = call.getArgument(1, ConversacionesAgente.Estado.class);
            boolean actualiza = call.getArgument(6);
            UUID confirmacion = actualiza ? call.getArgument(5) : anterior == null ? null : anterior.confirmacion();
            Long local = call.getArgument(7);
            estado = new ConversacionesAgente.Estado(
                    new ConversacionesAgente.Resumen(id, "Chat", OffsetDateTime.now()),
                    actualiza ? call.getArgument(4) : anterior == null ? null : anterior.borrador(),
                    confirmacion, confirmacion == null ? null : actualiza ? respuesta.mensaje() : anterior.resumenConfirmacion(),
                    0, local == null && anterior != null ? anterior.restauranteId() : local);
            return id;
        });
        when(chats.estado(any(), eq(id), eq(false))).thenAnswer(call -> estado);
    }

    @Test
    void actualizarComensalesReemplazaLaConfirmacionSinEscribirUnaReserva() {
        var fecha = LocalDate.now(java.time.ZoneId.of("America/Lima")).plusDays(2);
        interpretar("{\"tipo\":\"RESERVA\",\"fecha\":\"" + fecha + "\",\"hora\":\"20:00\",\"personas\":4}",
                "{\"tipo\":\"CONTINUAR\",\"personas\":5}");
        when(restaurantes.listar()).thenReturn(List.of(
                new RestauranteResponseDTO(1L, "La Terraza", null, true, true, true, false, null, null)));
        when(reservas.consultarDisponibilidad(eq(1L), eq(fecha), any(), any(), anyInt()))
                .thenReturn(List.of(new MesaDisponibilidadDTO(2L, 2, 6, null, null, true)));

        var router = router();
        var ambito = new ConversacionesAgente.Ambito(3L, "CLIENTE", null);
        var primero = router.enviar(ambito, null, "Reserva para cuatro", 1L);
        var segundo = router.enviar(ambito, primero.conversacionId(), "Mejor para cinco", null);

        assertNotNull(primero.confirmacion());
        assertNotNull(segundo.confirmacion());
        assertNotEquals(primero.confirmacion(), segundo.confirmacion());
        assertTrue(segundo.resumenConfirmacion().contains("La Terraza"));
        assertTrue(segundo.resumenConfirmacion().contains("5 personas"));
        verify(reservas, never()).registrarReserva(any());
    }

    @Test
    void resuelvePlatoAmbiguoAntesDePresentarConfirmacion() {
        interpretar("{\"tipo\":\"PLATO\",\"plato\":\"lomo\",\"disponible\":false}",
                "{\"tipo\":\"CONTINUAR\",\"plato\":\"Lomo saltado\"}");
        var saltado = new PlatoResponseDTO();
        saltado.setId(2L);
        saltado.setNombre("Lomo saltado");
        var pobre = new PlatoResponseDTO();
        pobre.setId(3L);
        pobre.setNombre("Lomo a lo pobre");
        when(platos.listarPorRestaurante(1L)).thenReturn(List.of(saltado, pobre));

        var router = router();
        var ambito = new ConversacionesAgente.Ambito(3L, "DUENO", 1L);
        var primero = router.enviar(ambito, null, "Se agotó el lomo", 1L);
        var segundo = router.enviar(ambito, primero.conversacionId(), "El saltado", 1L);

        assertNull(primero.confirmacion());
        assertTrue(primero.respuesta().mensaje().contains("Lomo a lo pobre"));
        assertNotNull(segundo.confirmacion());
        assertEquals("Marcar Lomo saltado como no disponible.", segundo.resumenConfirmacion());
        verify(platos, never()).cambiarDisponibilidad(any(), any());
    }

    @Test
    void elegirRestauranteConservaElLocalParaLaSiguienteConsultaSinReservar() {
        var cliente = mock(AgenteClienteService.class);
        var router = new RouterConversacional(beans.getBeanProvider(ChatModel.class), chats, reservas, platos,
                restaurantes, cliente, mock(AgenteIAService.class), mock(SeguimientoPedidosChat.class), mock(SeguimientoReservasChat.class), mock(OperarPedidosChat.class), mock(OperarReservasChat.class), mock(OperarCartaChat.class), mock(OperarPagosChat.class), mock(ResumenTurnoChat.class), mock(CarritoConversacional.class), mock(CompararPeriodosChat.class), mock(BloquearHorariosChat.class), mock(AvisosOperativosChat.class));
        when(restaurantes.listar()).thenReturn(List.of(
                new RestauranteResponseDTO(1L, "RestoPilot Central", null, true, true, true, false, null, null)));
        when(cliente.datosRestaurante("HORARIO", 1L))
                .thenReturn(new ChatIAResponseDTO(ChatIAResponseDTO.Estado.ANSWER, "Abre a las 10:00."));
        var ambito = new ConversacionesAgente.Ambito(3L, "CLIENTE", null);

        var eleccion = router.enviar(ambito, null, "Escoge resto pilot central.", null);
        var horario = router.enviar(ambito, eleccion.conversacionId(), "¿Qué horarios hay disponibles?", null);

        assertEquals(1L, eleccion.restauranteId());
        assertNull(eleccion.confirmacion());
        assertEquals("Abre a las 10:00.", horario.respuesta().mensaje());
        verifyNoInteractions(modelo, reservas);
    }

    @Test
    void recomendacionesGeneralesUsanSoloPlatosDisponiblesDelLocalTrasCambiarlo() {
        var central = new RestauranteResponseDTO(1L, "Central", null, true, true, true, false, null, null);
        var demo = new RestauranteResponseDTO(2L, "Otro Local Demo", null, true, true, true, false, null, null);
        when(restaurantes.listar()).thenReturn(List.of(central, demo));
        when(restaurantes.consultar(2L)).thenReturn(demo);
        var local = new PlatoResponseDTO();
        local.setId(21L);
        local.setRestauranteId(2L);
        local.setNombre("Tallarines");
        local.setDisponible(true);
        var ajeno = new PlatoResponseDTO();
        ajeno.setId(11L);
        ajeno.setRestauranteId(1L);
        ajeno.setNombre("Ceviche");
        ajeno.setDisponible(true);
        when(platos.listar(2L, null)).thenReturn(List.of(ajeno, local));

        var router = router(new AgenteClienteService(beans.getBeanProvider(ChatModel.class),
                null, null, restaurantes, platos, null));
        var ambito = new ConversacionesAgente.Ambito(3L, "CLIENTE", null);
        router.enviar(ambito, null, "Escoge Central", null);
        var opciones = router.enviar(ambito, id, "Quiero otro restaurante", null);
        assertEquals(List.of(1L, 2L), opciones.respuesta().restaurantes().stream()
                .map(ChatIAResponseDTO.OpcionRestaurante::id).toList());
        router.enviar(ambito, id, "Escoge Otro Local Demo", null);
        var consejo = router.enviar(ambito, id, "¿Qué platos me recomiendas?", null);

        assertEquals(2L, consejo.restauranteId());
        assertTrue(consejo.respuesta().mensaje().contains("Otro Local Demo"));
        assertEquals(List.of(21L), consejo.respuesta().platos().stream().map(ChatIAResponseDTO.PlatoChat::id).toList());
        verifyNoInteractions(modelo);
    }

    @Test
    void recomiendaDesdeLaCartaYElegirPorNumeroMantieneElContexto() {
        var central = new RestauranteResponseDTO(1L, "RestoPilot Central", null, true, true, true, false, null, null);
        var demo = new RestauranteResponseDTO(2L, "Chifa Demo", null, true, true, true, false, null, null);
        when(restaurantes.listar()).thenReturn(List.of(central, demo));
        var chaufa = new PlatoResponseDTO();
        chaufa.setNombre("Arroz chaufa");
        chaufa.setDisponible(true);
        when(platos.listarPorRestaurante(1L)).thenReturn(List.of(chaufa));
        var router = router();
        var ambito = new ConversacionesAgente.Ambito(3L, "CLIENTE", null);

        var sugerencias = router.enviar(ambito, null, "Quiero un chifita", null);
        assertEquals(List.of(1L, 2L), sugerencias.respuesta().restaurantes().stream()
                .map(ChatIAResponseDTO.OpcionRestaurante::id).toList());
        when(chats.ultimasOpciones(id)).thenReturn(sugerencias.respuesta().restaurantes());
        var eleccion = router.enviar(ambito, id, "La segunda", null);
        assertEquals(2L, eleccion.restauranteId());
        assertNull(eleccion.confirmacion());
        verifyNoInteractions(modelo, reservas);
    }

    @Test
    void busquedaAmpliaPideUnaPreferenciaYAceptaUnaRespuestaBreve() {
        when(restaurantes.listar()).thenReturn(List.of(
                new RestauranteResponseDTO(1L, "Chifa Demo", null, true, true, true, false, null, null)));
        var router = router();
        var ambito = new ConversacionesAgente.Ambito(3L, "CLIENTE", null);

        var pregunta = router.enviar(ambito, null, "Quiero buscar un restaurante", null);
        assertEquals(ChatIAResponseDTO.Estado.CLARIFICATION_REQUIRED, pregunta.respuesta().estado());
        assertTrue(pregunta.respuesta().mensaje().contains("Qué tipo de comida"));
        var recomendacion = router.enviar(ambito, id, "Chifa", null);
        assertEquals("Chifa Demo", recomendacion.respuesta().restaurantes().getFirst().nombre());
        verifyNoInteractions(modelo);
    }

    @Test
    void ofreceLocalesConDeliveryYAbreSuCartaAlElegir() {
        var local = new RestauranteResponseDTO(1L, "Central", null, true, true, true, true, null, null);
        var sinDelivery = new RestauranteResponseDTO(2L, "Solo salón", null, true, true, true, false, null, null);
        when(restaurantes.listar()).thenReturn(List.of(local, sinDelivery));
        when(restaurantes.consultar(1L)).thenReturn(local);
        when(restaurantes.consultar(2L)).thenReturn(sinDelivery);
        var plato = new PlatoResponseDTO();
        plato.setId(4L);
        plato.setNombre("Chaufa");
        plato.setDisponible(true);
        when(platos.listar(1L, null)).thenReturn(List.of(plato));
        var router = router();
        var ambito = new ConversacionesAgente.Ambito(3L, "CLIENTE", null);

        var inicio = router.enviar(ambito, null, "Quiero delivery", null);
        assertEquals(List.of(1L), inicio.respuesta().restaurantes().stream().map(ChatIAResponseDTO.OpcionRestaurante::id).toList());
        var rechazado = router.enviar(ambito, id, "Escoge Solo salón", null);
        assertNull(rechazado.restauranteId());
        var elegido = router.enviar(ambito, id, "Escoge Central", null);
        assertEquals(1L, elegido.restauranteId());
        assertEquals("Chaufa", elegido.respuesta().platos().getFirst().nombre());
    }

    @Test
    void buscaPorNombreOPlatoDisponibleSinCambiarElLocalActivo() {
        var locales = List.of(
                new RestauranteResponseDTO(1L, "La Terraza", null, true, true, true, false, null, null),
                new RestauranteResponseDTO(2L, "Ágora Central", null, true, true, true, false, null, null));
        when(restaurantes.listar()).thenReturn(locales);
        var tiradito = new PlatoResponseDTO();
        tiradito.setNombre("Tiradito clásico");
        tiradito.setDisponible(true);
        when(platos.listarPorRestaurante(1L)).thenReturn(List.of(tiradito));
        var router = router();
        var ambito = new ConversacionesAgente.Ambito(3L, "CLIENTE", null);

        var nombre = router.enviar(ambito, null, "Busca el restaurante Agora", 1L);
        assertEquals(2L, nombre.respuesta().restaurantes().getFirst().id());
        assertEquals(1L, nombre.restauranteId());
        var plato = router.enviar(ambito, id, "Busca restaurantes con tiradito", 1L);
        assertEquals(1L, plato.respuesta().restaurantes().getFirst().id());
        assertTrue(plato.respuesta().restaurantes().getFirst().motivo().contains("Tiradito clásico"));
        verifyNoInteractions(modelo);
    }

    @Test
    void mostrarMasRestaurantesConservaElAntojoYNoRepiteLocales() {
        var locales = java.util.stream.LongStream.rangeClosed(1, 7)
                .mapToObj(numero -> new RestauranteResponseDTO(numero, "Chifa " + numero, null,
                        true, true, true, false, null, null)).toList();
        when(restaurantes.listar()).thenReturn(locales);
        var router = router();
        var ambito = new ConversacionesAgente.Ambito(3L, "CLIENTE", null);

        var primera = router.enviar(ambito, null, "Quiero un chifita", null).respuesta().restaurantes();
        assertEquals(5, primera.size());
        assertNotNull(primera.getFirst().motivo());
        assertTrue(primera.getLast().hayMas());
        when(chats.ultimaRecomendacion(id)).thenReturn(primera);
        var siguiente = router.enviar(ambito, id, "Muéstrame más", null).respuesta().restaurantes();
        assertEquals(List.of(6L, 7L), siguiente.stream().map(ChatIAResponseDTO.OpcionRestaurante::id).toList());
        assertFalse(siguiente.getLast().hayMas());
        verifyNoInteractions(modelo);
    }

    @Test
    void sigamosVuelveAlResumenSinGenerarOtraConfirmacion() {
        var token = UUID.randomUUID();
        estado = new ConversacionesAgente.Estado(new ConversacionesAgente.Resumen(id, "Chat", OffsetDateTime.now()),
                null, token, "Resumen original", 0, 1L);
        var resumen = new ChatIAResponseDTO(ChatIAResponseDTO.Estado.ANSWER, "Resumen original");
        when(chats.respuestaDeConfirmacion(id, "Resumen original")).thenReturn(resumen);

        var turno = router().enviar(new ConversacionesAgente.Ambito(3L, "CLIENTE", null), id, "Sigamos", 1L);
        assertEquals(token, turno.confirmacion());
        assertEquals(resumen, turno.respuesta());
        verifyNoInteractions(modelo, reservas);
    }

    @Test
    void descartarBorradorInvalidaSuConfirmacionSinEjecutarlo() throws Exception {
        var token = UUID.randomUUID();
        var borrador = new RouterConversacional.Borrador(RouterConversacional.Tipo.RESERVA, 1L, "La Terraza",
                null, null, null, 2, null, null, List.of());
        estado = new ConversacionesAgente.Estado(new ConversacionesAgente.Resumen(id, "Chat", OffsetDateTime.now()),
                json.writeValueAsString(borrador), token, "Resumen original", 0, 1L);

        var turno = router().enviar(new ConversacionesAgente.Ambito(3L, "CLIENTE", null), id, "Descarta el borrador", null);

        assertNull(turno.confirmacion());
        assertEquals(1L, turno.restauranteId());
        assertNull(estado.borrador());
        assertTrue(turno.respuesta().mensaje().contains("Descarté el borrador"));
        verifyNoInteractions(modelo, reservas);
    }

    @Test
    void unaTranscripcionDudosaNoPuedeRegenerarNiEjecutarUnaConfirmacion() {
        var token = UUID.randomUUID();
        estado = new ConversacionesAgente.Estado(new ConversacionesAgente.Resumen(id, "Chat", OffsetDateTime.now()),
                null, token, "Resumen original", 0, null);
        var turno = router().enviar(new ConversacionesAgente.Ambito(3L, "CLIENTE", null),
                id, "Firma con firma confirma confirma.", null);
        assertEquals(token, turno.confirmacion());
        assertEquals("Resumen original", turno.resumenConfirmacion());
        verifyNoInteractions(modelo, reservas);
    }

    @Test
    void unaInterpretacionSinNombreReutilizaElRestauranteDelChat() {
        var local = new RestauranteResponseDTO(1L, "La Terraza", null, true, true, true, false, null, null);
        when(restaurantes.listar()).thenReturn(List.of(local));
        interpretar("{\"tipo\":\"RESERVA\",\"restaurante\":\"\"}", "{}");
        var router = router();
        var ambito = new ConversacionesAgente.Ambito(3L, "CLIENTE", null);

        var elegido = router.enviar(ambito, null, "Escoge La Terraza", null);
        var reserva = router.enviar(ambito, elegido.conversacionId(), "Quiero reservar", null);

        assertEquals(1L, reserva.restauranteId());
        assertTrue(reserva.respuesta().mensaje().contains("para cuántas personas"));
    }

    @Test
    void priorizaHorasEnLaFranjaFlexibleElegidaPorElCliente() {
        var fecha = LocalDate.now(java.time.ZoneId.of("America/Lima")).plusDays(1);
        var local = new RestauranteResponseDTO(1L, "La Terraza", null, true, true, true, false, null, null);
        when(restaurantes.listar()).thenReturn(List.of(local));
        interpretar("{\"tipo\":\"RESERVA\",\"personas\":2}", "{}");
        var horas = List.of(java.time.LocalTime.of(10, 0), java.time.LocalTime.of(15, 0), java.time.LocalTime.of(19, 0));
        when(reservas.consultarHorariosDisponibles(1L, fecha, 2, 90)).thenReturn(horas);
        var router = router();
        var ambito = new ConversacionesAgente.Ambito(3L, "CLIENTE", null);
        router.enviar(ambito, null, "Quiero reservar para dos", 1L);

        var propuestas = router.enviar(ambito, id, "Mañana por la tarde", null);
        assertEquals(List.of(horas.get(1)), propuestas.respuesta().horarios().stream()
                .map(ChatIAResponseDTO.OpcionHorario::hora).toList());
        assertTrue(propuestas.respuesta().mensaje().contains("por la tarde"));
        assertNull(propuestas.confirmacion());
    }

    @Test
    void seleccionarLocalRetomaLaReservaYOfreceHorariosParaElGrupo() {
        var fecha = LocalDate.now(java.time.ZoneId.of("America/Lima")).plusDays(2);
        var local = new RestauranteResponseDTO(1L, "La Terraza", null, true, true, true, false, null, null);
        when(restaurantes.listar()).thenReturn(List.of(local));
        when(restaurantes.consultar(1L)).thenReturn(local);
        interpretar("{\"tipo\":\"RESERVA\",\"fecha\":\"" + fecha + "\"}",
                "{\"tipo\":\"CONTINUAR\",\"personas\":2}");
        var ocho = java.time.LocalTime.of(20, 0);
        when(reservas.consultarHorariosDisponibles(1L, fecha, 2, 90)).thenReturn(List.of(ocho, ocho.plusMinutes(30)));
        when(reservas.consultarDisponibilidad(eq(1L), eq(fecha), eq(ocho), any(), eq(2)))
                .thenReturn(List.of(new MesaDisponibilidadDTO(2L, 2, 6, null, null, true)));
        var router = router();
        var ambito = new ConversacionesAgente.Ambito(3L, "CLIENTE", null);

        var inicio = router.enviar(ambito, null, "Quiero una reserva", null);
        assertEquals(1L, inicio.respuesta().restaurantes().getFirst().id());
        var localElegido = router.enviar(ambito, id, "Escoge La Terraza", null);
        assertTrue(localElegido.respuesta().mensaje().contains("¿para cuántas personas?"));
        var horarios = router.enviar(ambito, id, "Para dos", null);
        assertEquals(List.of(ocho, ocho.plusMinutes(30)), horarios.respuesta().horarios().stream()
                .map(ChatIAResponseDTO.OpcionHorario::hora).toList());
        var resumen = router.enviar(ambito, id, "Elijo " + fecha + " 20:00", null);
        assertNotNull(resumen.confirmacion());
        assertTrue(resumen.resumenConfirmacion().contains("La Terraza"));
        verify(reservas, never()).registrarReserva(any());
    }

    @Test
    void diaLlenoProponeLaMismaHoraAlDiaSiguiente() {
        var fecha = LocalDate.now(java.time.ZoneId.of("America/Lima")).plusDays(2);
        var siguiente = fecha.plusDays(1);
        var hora = java.time.LocalTime.of(20, 0);
        var local = new RestauranteResponseDTO(1L, "La Terraza", null, true, true, true, false, null, null);
        when(restaurantes.listar()).thenReturn(List.of(local));
        interpretar("{\"tipo\":\"RESERVA\",\"fecha\":\"" + fecha + "\",\"hora\":\"20:00\",\"personas\":2}", "{}");
        when(reservas.consultarDisponibilidad(eq(1L), eq(siguiente), eq(hora), any(), eq(2)))
                .thenReturn(List.of(new MesaDisponibilidadDTO(2L, 2, 6, null, null, true)));
        var router = router();
        var ambito = new ConversacionesAgente.Ambito(3L, "CLIENTE", null);

        var propuesta = router.enviar(ambito, null, "Reserva para dos", 1L);
        assertNull(propuesta.confirmacion());
        assertEquals(List.of(new ChatIAResponseDTO.OpcionHorario(siguiente, hora)), propuesta.respuesta().horarios());
        when(chats.ultimosHorarios(id)).thenReturn(propuesta.respuesta().horarios());
        var resumen = router.enviar(ambito, id, "A la misma hora", null);
        assertNotNull(resumen.confirmacion());
        assertTrue(resumen.resumenConfirmacion().contains(siguiente.toString()));
    }

    @Test
    void moverReservaConservaElLocalYDuracionYPreparaElResumen() {
        var diaOriginal = LocalDate.now(java.time.ZoneId.of("America/Lima")).plusDays(2);
        var otroDia = diaOriginal.plusDays(1);
        var hora = java.time.LocalTime.of(20, 0);
        var original = new com.restopilot.backend.modules.reservas.dto.ReservaResponseDTO(
                9L, 3L, 3, 1L, "Central", 2L, "Cliente", diaOriginal, hora, hora.plusHours(1), 3,
                com.restopilot.backend.modules.reservas.entity.EstadoReserva.CONFIRMADA, "Terraza", null, null);
        when(reservas.obtenerReservaPorId(9L)).thenReturn(original);
        interpretar("{\"tipo\":\"CONTINUAR\",\"fecha\":\"" + otroDia + "\"}", "{}");
        when(reservas.consultarHorariosDisponibles(1L, otroDia, 3, 60, 9L)).thenReturn(List.of(hora));
        when(reservas.consultarDisponibilidad(1L, otroDia, hora, hora.plusHours(1), 3, 9L))
                .thenReturn(List.of(new MesaDisponibilidadDTO(2L, 2, 5, null, null, true)));
        var router = router();
        var ambito = new ConversacionesAgente.Ambito(2L, "CLIENTE", null);

        assertNull(router.enviar(ambito, null, "Mover reserva #9", 4L).confirmacion());
        var horarios = router.enviar(ambito, id, "Al día siguiente", 4L);
        assertEquals(otroDia, horarios.respuesta().horarios().getFirst().fecha());
        var resumen = router.enviar(ambito, id, "Elijo " + otroDia + " 20:00", 4L);
        assertNotNull(resumen.confirmacion());
        assertTrue(resumen.resumenConfirmacion().contains("Central"));
        assertTrue(resumen.resumenConfirmacion().contains(diaOriginal.toString()));
        verify(reservas, never()).modificarReserva(anyLong(), any(), any());
    }

    @Test
    void muestraTotalRealDePlatosEnCartaSinTruncarConteoANueve() {
        var central = new RestauranteResponseDTO(1L, "Central", null, true, true, true, false, null, null);
        when(restaurantes.consultar(1L)).thenReturn(central);
        var lista = java.util.stream.IntStream.rangeClosed(1, 12).mapToObj(i -> {
            var p = new PlatoResponseDTO();
            p.setId((long) i);
            p.setRestauranteId(1L);
            p.setNombre("Plato " + i);
            p.setDisponible(true);
            return p;
        }).toList();
        when(platos.listar(1L, null)).thenReturn(lista);

        var router = router();
        var ambito = new ConversacionesAgente.Ambito(3L, "CLIENTE", null);
        var turno = router.enviar(ambito, null, "Muéstrame la carta", 1L);

        assertTrue(turno.respuesta().mensaje().contains("Encontré 12 opciones en la carta (mostrando las primeras 8)"));
        assertEquals(8, turno.respuesta().platos().size());
        verifyNoInteractions(modelo);
    }

    @Test
    void recomendacionesVeganasDelClienteNoCaenEnQueAccionQuieresPrepararAunqueHayaBorrador() {
        var central = new RestauranteResponseDTO(1L, "Central", null, true, true, true, false, null, null);
        when(restaurantes.consultar(1L)).thenReturn(central);
        var ensalada = new PlatoResponseDTO();
        ensalada.setId(5L);
        ensalada.setRestauranteId(1L);
        ensalada.setNombre("Ensalada de quinua");
        ensalada.setPrecio(new java.math.BigDecimal("24.00"));
        ensalada.setIngredientes("Quinua, palta, tomate, pepino, lechuga y limón");
        ensalada.setAlergenos("Sin alérgenos declarados");
        ensalada.setDisponible(true);
        when(platos.listar(1L, null)).thenReturn(List.of(ensalada));

        var servicioCliente = new AgenteClienteService(beans.getBeanProvider(ChatModel.class),
                null, null, restaurantes, platos, null);
        var router = router(servicioCliente);
        var ambito = new ConversacionesAgente.Ambito(3L, "CLIENTE", null);

        for (String frase : List.of(
                "Dame todas las recomendaciones de platos veganos",
                "dame todas las opciones veganas",
                "platos veganos")) {
            var turno = router.enviar(ambito, id, frase, 1L);
            assertEquals(ChatIAResponseDTO.Estado.ANSWER, turno.respuesta().estado());
            assertTrue(turno.respuesta().mensaje().contains("Ensalada de quinua"));
            assertEquals(1, turno.respuesta().platos().size());
        }
        verifyNoInteractions(modelo);
    }

    @Test
    void consultaAdministrativaRecibeElUltimoRangoDeLaConversacion() {
        var rango = new RangoReporte(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 15));
        estado = new ConversacionesAgente.Estado(new ConversacionesAgente.Resumen(id, "Chat", OffsetDateTime.now()),
                null, null, null, 0, 1L);
        when(chats.ultimoReporte(any(), eq(id))).thenReturn(rango);
        interpretar("{\"tipo\":\"CONSULTA\"}", "{}");
        var datos = new ChatIAResponseDTO.DatosReporte(TipoReporte.PLATOS, rango.inicio(), rango.fin(),
                "unidades", null, List.of("Lomo saltado (5 unidades)"), null, null, null, null, null);
        when(administrativo.responderAdministrativo(anyString(), eq(1L), eq(rango)))
                .thenReturn(new ChatIAResponseDTO(ChatIAResponseDTO.Estado.ANSWER, "Platos del rango", datos));

        var turno = router().enviar(new ConversacionesAgente.Ambito(3L, "DUENO", 1L), id,
                "Ahora muéstrame los platos más vendidos para el mismo rango", 1L);

        assertEquals("Platos del rango", turno.respuesta().mensaje());
        assertEquals(rango.inicio(), turno.respuesta().datos().fechaInicio());
        assertEquals(rango.fin(), turno.respuesta().datos().fechaFin());
        verify(administrativo).responderAdministrativo(
                "Ahora muéstrame los platos más vendidos para el mismo rango", 1L, rango);
    }

    @Test
    void enviaAlReporteElSeguimientoQueSoloCambiaLasFechas() {
        var rango = new RangoReporte(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), TipoReporte.PLATOS);
        estado = new ConversacionesAgente.Estado(new ConversacionesAgente.Resumen(id, "Chat", OffsetDateTime.now()),
                null, null, null, 0, 1L);
        when(chats.ultimoReporte(any(), eq(id))).thenReturn(rango);
        var respuesta = new ChatIAResponseDTO(ChatIAResponseDTO.Estado.ANSWER, "Platos del nuevo rango");
        when(administrativo.responderAdministrativo("y de marzo a octubre de 2026", 1L, rango))
                .thenReturn(respuesta);

        var turno = router().enviar(new ConversacionesAgente.Ambito(3L, "DUENO", 1L), id,
                "y de marzo a octubre de 2026", 1L);

        assertEquals(id, turno.conversacionId());
        assertEquals(respuesta, turno.respuesta());
        verifyNoInteractions(modelo);
    }

    private RouterConversacional router() {
        return router(mock(AgenteClienteService.class));
    }

    private RouterConversacional router(AgenteClienteService cliente) {
        return new RouterConversacional(beans.getBeanProvider(ChatModel.class), chats, reservas, platos,
                restaurantes, cliente, administrativo, mock(SeguimientoPedidosChat.class), mock(SeguimientoReservasChat.class), mock(OperarPedidosChat.class), mock(OperarReservasChat.class), mock(OperarCartaChat.class), mock(OperarPagosChat.class), mock(ResumenTurnoChat.class), mock(CarritoConversacional.class), mock(CompararPeriodosChat.class), mock(BloquearHorariosChat.class), mock(AvisosOperativosChat.class));
    }

    private void interpretar(String primero, String segundo) {
        when(modelo.call(any(Prompt.class))).thenReturn(salida(primero), salida(segundo));
    }

    private ChatResponse salida(String texto) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(texto))));
    }
}
