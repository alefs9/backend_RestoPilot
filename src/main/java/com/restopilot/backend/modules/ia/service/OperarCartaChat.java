package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.catalogo.dto.PlatoResponseDTO;
import com.restopilot.backend.modules.catalogo.service.PlatoService;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.Estado;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.PlatoChat;
import com.restopilot.backend.security.AccesoRestaurante;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class OperarCartaChat {
    private static final Pattern CAMBIO = Pattern.compile(
            "^(pausa|pausar|deshabilita|deshabilitar|reactiva|reactivar|habilita|habilitar|marca|marcar) (.+)$");
    private final PlatoService platos;
    private final ConversacionesAgente chats;
    private final AccesoRestaurante acceso;

    record Cambio(List<Long> ids, boolean disponible) {}
    record Turno(ChatIAResponseDTO respuesta, Cambio cambio) {}

    Turno consultar(String texto, UUID chat, Long restaurante, Cambio anterior) {
        texto = texto.replaceFirst("^¿", "").replaceAll("[.!? ]+$", "");
        var cambio = CAMBIO.matcher(texto);
        boolean explicito = cambio.matches();
        if (explicito && texto.matches(".*\\bpedidos?\\b.*")) return null;
        boolean agotados = texto.matches(".*\\b(platos? (estan )?agotados?|que se agoto|sustitutos|que puedo ofrecer en su lugar)\\b.*");
        boolean quitar = anterior != null && texto.matches("^(quita|excluye) (el )?plato #[0-9]+$");
        boolean pronombre = texto.matches("^(vuelve a habilitarlo|habilitalo|reactivalo|pausalo)$");
        int ordinal = switch (texto) {
            case "el primero" -> 1;
            case "el segundo" -> 2;
            case "el tercero" -> 3;
            case "el cuarto" -> 4;
            case "el quinto" -> 5;
            default -> 0;
        };
        if (!explicito && !agotados && !quitar && !pronombre && ordinal == 0) return null;

        acceso.exigirGestion(restaurante);
        var carta = platos.listarPorRestaurante(restaurante);
        if (agotados && !explicito) return agotados(carta);
        if (quitar) {
            Long id = numero(texto.substring(texto.indexOf('#') + 1));
            var ids = anterior.ids().stream().filter(item -> !item.equals(id)).toList();
            return preparar(carta, ids, anterior.disponible());
        }
        if (ordinal > 0 || pronombre) {
            var opciones = chat == null ? List.<PlatoChat>of() : chats.ultimosPlatos(chat);
            if (pronombre && opciones.size() == 1) {
                return preparar(carta, List.of(opciones.getFirst().id()), !texto.equals("pausalo"));
            }
            if (ordinal == 0 || ordinal > opciones.size() || opciones.get(ordinal - 1).destino() == null) return null;
            var elegido = opciones.get(ordinal - 1);
            return preparar(carta, List.of(elegido.id()), elegido.destino());
        }
        String peticion = cambio.group(2);
        if (cambio.group(1).startsWith("marc") && !peticion.matches(".* como (agotados?|disponibles?)$")) return null;
        boolean disponible = cambio.group(1).matches("reactiva[r]?|habilita[r]?") || peticion.matches(".* como disponibles?$");
        String busqueda = peticion.replaceFirst(" como (agotados?|disponibles?)$", "")
                .replaceFirst("^(los |el )?platos? ", "");
        var elegidos = new ArrayList<Long>();
        var omitidos = new ArrayList<String>();
        for (String nombre : busqueda.split("\\s*,\\s*|\\s+y\\s+")) {
            var candidatos = buscar(carta, nombre.replaceFirst("^(el |la )", ""));
            if (candidatos.size() > 1) {
                return new Turno(respuesta(Estado.CLARIFICATION_REQUIRED,
                        "Encontré varios platos para «" + nombre + "». Elige uno.",
                        candidatos.stream().limit(5).map(plato -> tarjeta(plato, disponible, null)).toList()), null);
            }
            if (candidatos.isEmpty()) omitidos.add(nombre);
            else elegidos.add(candidatos.getFirst().getId());
        }
        var paso = preparar(carta, elegidos, disponible);
        if (omitidos.isEmpty()) return paso;
        return new Turno(respuesta(paso.respuesta().estado(), paso.respuesta().mensaje()
                + " No encontré: " + String.join(", ", omitidos) + ".", paso.respuesta().platos()), paso.cambio());
    }

    ChatIAResponseDTO confirmar(Long restaurante, Cambio cambio) {
        var resultados = platos.cambiarDisponibilidadAsistente(restaurante, cambio.ids(), cambio.disponible());
        var tarjetas = resultados.stream().map(item -> item.plato() == null
                ? new PlatoChat(item.id(), "Plato #" + item.id(), null, null, null, null, item.resultado())
                : tarjeta(item.plato(), null, item.resultado())).toList();
        var resumen = tarjetas.stream().map(item -> item.nombre() + ": " + item.motivo())
                .collect(java.util.stream.Collectors.joining(" "));
        return respuesta(Estado.ANSWER, resumen, tarjetas);
    }

    private Turno preparar(List<PlatoResponseDTO> carta, List<Long> ids, boolean disponible) {
        var elegidos = ids.stream().distinct().toList();
        if (elegidos.isEmpty() || elegidos.size() > 20) {
            return new Turno(respuesta(Estado.CLARIFICATION_REQUIRED, "Elige entre 1 y 20 platos del restaurante.", List.of()), null);
        }
        var tarjetas = carta.stream().filter(plato -> elegidos.contains(plato.getId()))
                .map(plato -> tarjeta(plato, disponible, null)).toList();
        if (tarjetas.isEmpty()) return new Turno(respuesta(Estado.NO_DATA, "No encontré esos platos.", List.of()), null);
        var nombres = tarjetas.stream().map(PlatoChat::nombre).toList();
        var texto = (disponible ? "Habilitar: " : "Marcar como agotado: ") + String.join(", ", nombres) + ".";
        return new Turno(respuesta(Estado.ANSWER, texto, tarjetas),
                new Cambio(tarjetas.stream().map(PlatoChat::id).toList(), disponible));
    }

    private Turno agotados(List<PlatoResponseDTO> carta) {
        var agotados = carta.stream().filter(plato -> Boolean.FALSE.equals(plato.getDisponible())).limit(10).toList();
        if (agotados.isEmpty()) return new Turno(respuesta(Estado.NO_DATA, "No hay platos agotados.", List.of()), null);
        var tarjetas = new ArrayList<PlatoChat>();
        for (var agotado : agotados) {
            tarjetas.add(tarjeta(agotado, null, "Agotado."));
            if (agotado.getCategoriaId() == null) continue;
            carta.stream().filter(item -> Boolean.TRUE.equals(item.getDisponible())
                            && Objects.equals(agotado.getCategoriaId(), item.getCategoriaId()))
                    .sorted(Comparator.comparing(PlatoResponseDTO::getPrecio, Comparator.nullsLast(Comparator.naturalOrder())))
                    .limit(2).filter(item -> tarjetas.stream().noneMatch(existente -> existente.id().equals(item.getId())))
                    .forEach(item -> tarjetas.add(tarjeta(item, null, "Alternativa de la misma categoría que " + agotado.getNombre() + ".")));
        }
        return new Turno(respuesta(Estado.ANSWER, "Estos son los platos agotados y las alternativas que encontré en la carta.", tarjetas), null);
    }

    private static List<PlatoResponseDTO> buscar(List<PlatoResponseDTO> carta, String nombre) {
        if (nombre.matches("#[0-9]+")) {
            var id = numero(nombre.substring(1));
            return carta.stream().filter(plato -> plato.getId().equals(id)).toList();
        }
        var criterio = normalizar(nombre);
        if (criterio.isBlank()) return List.of();
        var exactos = carta.stream().filter(plato -> normalizar(plato.getNombre()).equals(criterio)).toList();
        return exactos.isEmpty() ? carta.stream().filter(plato -> normalizar(plato.getNombre()).contains(criterio)).toList() : exactos;
    }

    private static Long numero(String texto) {
        try { return Long.valueOf(texto); } catch (NumberFormatException error) { return null; }
    }

    private static String normalizar(String texto) {
        return Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).strip();
    }

    private static PlatoChat tarjeta(PlatoResponseDTO plato, Boolean destino, String motivo) {
        return new PlatoChat(plato.getId(), plato.getNombre(), plato.getCategoriaNombre(), plato.getPrecio(),
                plato.getDisponible(), destino, motivo);
    }

    private static ChatIAResponseDTO respuesta(Estado estado, String mensaje, List<PlatoChat> tarjetas) {
        return new ChatIAResponseDTO(estado, mensaje, null, null, null, null, null, null, tarjetas);
    }
}
