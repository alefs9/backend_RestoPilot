package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.reportes.dto.TipoReporte;
import com.restopilot.backend.modules.reportes.service.ReporteService;
import com.restopilot.backend.security.AccesoRestaurante;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.util.concurrent.TimeUnit;

@Service
public class AgenteIAService {
    private static final Logger LOG = LoggerFactory.getLogger(AgenteIAService.class);
    private static final String INSTRUCCIONES_ADMIN = """
            Eres el asistente administrativo de RestoPilot. Responde en español.
            Puedes consultar platos más vendidos, pagos por período, volumen de atención y horarios de mayor demanda.
            Usa la herramienta correspondiente para toda consulta sobre esos indicadores.
            Envía las fechas ISO inclusivas (YYYY-MM-DD); un mes con año especificados se convierte al primer y último día de ese mes.
            Si el período es ambiguo, relativo o falta, llama a aclararPeriodo.
            Realiza como máximo una llamada de herramienta. Nunca inventes cifras.
            Si piden otros indicadores, indica que todavía no están disponibles en este chat.
            No solicites credenciales o datos personales.
            """;

    private final ObjectProvider<ChatModel> modelos;
    private final ReporteService reportes;
    private final AccesoRestaurante acceso;

    public AgenteIAService(ObjectProvider<ChatModel> modelos, ReporteService reportes, AccesoRestaurante acceso) {
        this.modelos = modelos;
        this.reportes = reportes;
        this.acceso = acceso;
    }

    public ChatIAResponseDTO responderAdministrativo(String mensaje, Long restauranteId) {
        return responderAdministrativo(mensaje, restauranteId, null);
    }

    public ChatIAResponseDTO responderAdministrativo(String mensaje, Long restauranteId, RangoReporte rangoAnterior) {
        if (ContextoRangoReportes.soloPeriodo(mensaje) && rangoAnterior != null && rangoAnterior.tipo() != null) {
            var periodo = ContextoRangoReportes.leerPeriodo(mensaje);
            if (periodo == null || periodo.inicio().isAfter(periodo.fin())) {
                return new ChatIAResponseDTO(ChatIAResponseDTO.Estado.CLARIFICATION_REQUIRED,
                        "Indica un mes con su año o un rango válido con fecha de inicio y fin.");
            }
            var herramientas = new HerramientasReportes(reportes, acceso, restauranteId);
            return herramientas.consultar(rangoAnterior.tipo(), periodo.inicio(), periodo.fin());
        }

        boolean referencia = ContextoRangoReportes.referenciaAnterior(mensaje);
        boolean explicito = ContextoRangoReportes.contieneRangoExplicito(mensaje);
        boolean usarContexto = referencia && !explicito;
        if (usarContexto) {
            if (rangoAnterior == null) {
                return new ChatIAResponseDTO(ChatIAResponseDTO.Estado.CLARIFICATION_REQUIRED,
                        "No tengo un rango de fechas previo en esta conversación. "
                                + "Indica el período con fecha de inicio y fin.");
            }
            TipoReporte tipo = ContextoRangoReportes.detectarTipo(mensaje);
            if (tipo == null) tipo = rangoAnterior.tipo();
            if (tipo != null) {
                var herramientas = new HerramientasReportes(reportes, acceso, restauranteId, rangoAnterior, true);
                return herramientas.consultar(tipo, rangoAnterior.inicio(), rangoAnterior.fin());
            }
        }

        ChatModel modelo = modelos.getIfAvailable();
        if (modelo == null) {
            throw new FalloChat(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                    "El asistente administrativo no está disponible.");
        }

        var herramientas = new HerramientasReportes(reportes, acceso, restauranteId,
                rangoAnterior, usarContexto);
        long inicio = System.nanoTime();
        String respuesta;
        try {
            respuesta = ChatClient.create(modelo).prompt()
                    .system(instrucciones(rangoAnterior, usarContexto))
                    .user(mensajeEfectivo(mensaje, rangoAnterior, usarContexto))
                    .tools(herramientas)
                    .call()
                    .content();
        } catch (RuntimeException ex) {
            if (herramientas.fallo() != null) {
                throw herramientas.fallo();
            }
            LOG.warn("Falló la consulta al proveedor de IA. tipo={} duraciónMs={}",
                    ex.getClass().getSimpleName(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicio));
            throw falloProveedor();
        }
        if (herramientas.fallo() != null) {
            throw herramientas.fallo();
        }
        if (herramientas.resultado() != null) {
            return herramientas.resultado();
        }
        if (respuesta == null || respuesta.isBlank()) {
            LOG.warn("El proveedor de IA devolvió una respuesta vacía. duraciónMs={}",
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicio));
            throw falloProveedor();
        }
        return new ChatIAResponseDTO(ChatIAResponseDTO.Estado.ANSWER, respuesta);
    }

    private String instrucciones(RangoReporte rangoAnterior, boolean usarContexto) {
        if (!usarContexto || rangoAnterior == null) {
            return INSTRUCCIONES_ADMIN;
        }
        return INSTRUCCIONES_ADMIN
                + "\nEl último reporte válido de esta conversación usó el rango inclusivo "
                + rangoAnterior.inicio() + " a " + rangoAnterior.fin()
                + ". El usuario se refiere a ese mismo rango: usa exactamente esas fechas "
                + "y no pidas aclaración.";
    }

    private String mensajeEfectivo(String mensaje, RangoReporte rangoAnterior, boolean usarContexto) {
        if (!usarContexto || rangoAnterior == null) {
            return mensaje;
        }
        return mensaje + "\n(Rango al que se refiere: " + rangoAnterior.inicio()
                + " a " + rangoAnterior.fin() + ")";
    }

    private FalloChat falloProveedor() {
        return new FalloChat(HttpStatus.BAD_GATEWAY, "AI_PROVIDER_FAILURE",
                "El asistente no pudo responder. Intente nuevamente.");
    }

    public static final class FalloChat extends RuntimeException {
        private final HttpStatus estado;
        private final String codigo;

        FalloChat(HttpStatus estado, String codigo, String mensaje) {
            super(mensaje);
            this.estado = estado;
            this.codigo = codigo;
        }

        public HttpStatus estado() {
            return estado;
        }

        public String codigo() {
            return codigo;
        }
    }
}
