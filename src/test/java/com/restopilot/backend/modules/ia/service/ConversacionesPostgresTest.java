package com.restopilot.backend.modules.ia.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.reportes.dto.TipoReporte;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "RESTOPILOT_CHAT_TEST_JDBC", matches = ".+")
class ConversacionesPostgresTest {
    @Test
    void guardaHistorialPrivadoYEjecutaUnaSolaConfirmacionConcurrente() throws Exception {
        var dataSource = new DriverManagerDataSource(System.getenv("RESTOPILOT_CHAT_TEST_JDBC"),
                System.getenv("RESTOPILOT_CHAT_TEST_USER"), System.getenv("RESTOPILOT_CHAT_TEST_PASSWORD"));
        var jdbc = new JdbcTemplate(dataSource);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        var chats = new ConversacionesAgente(jdbc, new ObjectMapper().findAndRegisterModules());
        var ambito = new ConversacionesAgente.Ambito(874321L, "CLIENTE", null);
        var otraCuenta = new ConversacionesAgente.Ambito(874322L, "CLIENTE", null);
        var token = UUID.randomUUID();
        var resumen = new ChatIAResponseDTO(ChatIAResponseDTO.Estado.ANSWER, "Pausar el plato.");
        var id = tx.execute(status -> chats.guardar(ambito, null, "Se agotó el plato", resumen, "borrador", token, true, 8765L));
        try {
            assertTrue(chats.disponible());
            assertEquals(token, chats.abrir(ambito, id).confirmacion());
            assertEquals(8765L, chats.abrir(ambito, id).restauranteId());
            assertEquals("Pausar el plato.", chats.abrir(ambito, id).resumenConfirmacion());
            assertTrue(chats.listar(ambito).stream().anyMatch(chat -> chat.id().equals(id)));
            assertFalse(chats.listar(otraCuenta).stream().anyMatch(chat -> chat.id().equals(id)));
            assertThrows(ResponseStatusException.class, () -> chats.abrir(otraCuenta, id));

            var ejecuciones = new AtomicInteger();
            try (var executor = Executors.newFixedThreadPool(2)) {
                var accion = (java.util.concurrent.Callable<ChatIAResponseDTO>) () -> tx.execute(status ->
                        chats.confirmar(ambito, id, token, borrador -> {
                            ejecuciones.incrementAndGet();
                            return new ChatIAResponseDTO(ChatIAResponseDTO.Estado.ANSWER, "Plato pausado.");
                        }));
                var primera = executor.submit(accion);
                var segunda = executor.submit(accion);
                assertEquals(primera.get(), segunda.get());
            }
            assertEquals(1, ejecuciones.get());
            assertEquals(4, chats.abrir(ambito, id).mensajes().size());
            assertNull(chats.abrir(ambito, id).confirmacion());
        } finally {
            chats.eliminar(ambito, id);
        }
        assertThrows(ResponseStatusException.class, () -> chats.abrir(ambito, id));
    }

    @Test
    void recuperaElUltimoRangoDeReporteSinMezclarCuentasNiRestaurantes() {
        var dataSource = new DriverManagerDataSource(System.getenv("RESTOPILOT_CHAT_TEST_JDBC"),
                System.getenv("RESTOPILOT_CHAT_TEST_USER"), System.getenv("RESTOPILOT_CHAT_TEST_PASSWORD"));
        var jdbc = new JdbcTemplate(dataSource);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        var chats = new ConversacionesAgente(jdbc, new ObjectMapper().findAndRegisterModules());
        var ambito = new ConversacionesAgente.Ambito(874324L, "DUENO", 8765L);
        var otraCuenta = new ConversacionesAgente.Ambito(874325L, "DUENO", 8765L);
        var otroRestaurante = new ConversacionesAgente.Ambito(874324L, "DUENO", 9999L);
        var inicio = LocalDate.of(2026, 11, 1);
        var fin = LocalDate.of(2026, 11, 15);

        var id = tx.execute(status -> {
            var datos = new ChatIAResponseDTO.DatosReporte(
                    TipoReporte.PLATOS,
                    inicio, fin, "unidades", null, List.of("Lomo saltado (5 unidades)"),
                    null, null, null, null, null);
            var respuesta = new ChatIAResponseDTO(ChatIAResponseDTO.Estado.ANSWER, "Platos del período.", datos);
            return chats.guardar(ambito, null, "Platos más vendidos", respuesta, null, null, false, 8765L);
        });
        try {
            assertEquals(new RangoReporte(inicio, fin, TipoReporte.PLATOS), chats.ultimoReporte(ambito, id));
            assertThrows(ResponseStatusException.class, () -> chats.ultimoReporte(otraCuenta, id));
            assertThrows(ResponseStatusException.class, () -> chats.ultimoReporte(otroRestaurante, id));

            var nuevoInicio = LocalDate.of(2026, 12, 1);
            var nuevoFin = LocalDate.of(2026, 12, 10);
            tx.executeWithoutResult(status -> {
                var anterior = chats.estado(ambito, id, false);
                var datos = new ChatIAResponseDTO.DatosReporte(
                        TipoReporte.PAGOS,
                        nuevoInicio, nuevoFin, null, "PEN", null, null, null, null, null, null);
                var respuesta = new ChatIAResponseDTO(ChatIAResponseDTO.Estado.ANSWER, "Pagos del período.", datos);
                chats.guardar(ambito, anterior, "Pagos del nuevo rango", respuesta, null, null, false, 8765L);
            });
            assertEquals(new RangoReporte(nuevoInicio, nuevoFin, TipoReporte.PAGOS), chats.ultimoReporte(ambito, id));
        } finally {
            chats.eliminar(ambito, id);
        }
    }

    @Test
    void venceElBorradorAntesQueElHistorial() {
        var dataSource = new DriverManagerDataSource(System.getenv("RESTOPILOT_CHAT_TEST_JDBC"),
                System.getenv("RESTOPILOT_CHAT_TEST_USER"), System.getenv("RESTOPILOT_CHAT_TEST_PASSWORD"));
        var jdbc = new JdbcTemplate(dataSource);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        var chats = new ConversacionesAgente(jdbc, new ObjectMapper().findAndRegisterModules());
        var ambito = new ConversacionesAgente.Ambito(874323L, "CLIENTE", null);
        var token = UUID.randomUUID();
        var resumen = new ChatIAResponseDTO(ChatIAResponseDTO.Estado.ANSWER, "Revisar pedido.");

        try {
            tx.executeWithoutResult(transaction -> {
                transaction.setRollbackOnly();
                var id = chats.guardar(ambito, null, "Prepara mi pedido", resumen, "borrador", token, true, 8765L);
                jdbc.update("UPDATE restopilot.agente_conversaciones SET borrador_en = CURRENT_TIMESTAMP - INTERVAL '31 minutes' WHERE id = ?", id);
                var recuperada = chats.abrir(ambito, id);
                assertEquals(2, recuperada.mensajes().size());
                assertNull(recuperada.confirmacion());
                assertNull(recuperada.resumenConfirmacion());
                assertThrows(ResponseStatusException.class, () -> chats.confirmar(ambito, id, token, anterior -> {
                    throw new AssertionError("Un borrador vencido no se debe ejecutar.");
                }));

                chats.purgar();
                assertEquals(2, chats.abrir(ambito, id).mensajes().size());
                jdbc.update("UPDATE restopilot.agente_conversaciones SET actualizado_en = CURRENT_TIMESTAMP - INTERVAL '91 days' WHERE id = ?", id);
                assertThrows(ResponseStatusException.class, () -> chats.abrir(ambito, id));
                chats.purgar();
                assertEquals(0, jdbc.queryForObject(
                        "SELECT count(*) FROM restopilot.agente_mensajes WHERE conversacion_id = ?", Integer.class, id));
            });
        } finally {
            assertTrue(chats.listar(ambito).isEmpty());
        }
    }

}
