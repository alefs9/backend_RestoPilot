package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.core.exception.ResourceNotFoundException;
import com.restopilot.backend.core.exception.BusinessRuleException;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.DeliveryChat;
import com.restopilot.backend.modules.pedidos.service.CotizarDeliveryService;
import com.restopilot.backend.modules.catalogo.dto.PlatoResponseDTO;
import com.restopilot.backend.modules.catalogo.service.PlatoService;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.CarritoChat;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.Estado;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.LineaCarrito;
import com.restopilot.backend.modules.pedidos.dto.DetallePedidoRequestDTO;
import com.restopilot.backend.modules.pedidos.dto.PedidoRequestDTO;
import com.restopilot.backend.modules.pedidos.entity.TipoEntrega;
import com.restopilot.backend.modules.pedidos.service.PedidoService;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class CarritoConversacional {
    private static final Pattern CAMBIO = Pattern.compile(
            "^(agrega|agregame|anade|quita|elimina|pon) (?:(\\d{1,2}|un|uno|una|dos|tres|cuatro|cinco) )?(?:el |la |del )?(?:plato )?(.+)$");
    private static final Pattern REPETIR = Pattern.compile(
            "^(?:quiero )?(?:repite|repetir) (?:(?:mi |el )?ultimo pedido|(?:mi |el )?pedido(?: #?([1-9][0-9]{0,18}))?)$");
    private final PlatoService platos;
    private final ConversacionesAgente chats;

    private final PedidoService pedidos;
    private final CotizarDeliveryService delivery;
    private static final Pattern DIRECCION = Pattern.compile(
            "^(?:(?:quiero )?delivery a|direccion|dirección|envialo a|envíalo a) (.+)(?:[,;]\\s*(?:distrito\\s+(?:de\\s+)?)?|\\s+distrito\\s+(?:de\\s+)?)(.+?)[.!?]*$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern CALLE = Pattern.compile("^(?:(?:quiero )?delivery a|direccion|dirección|envialo a|envíalo a) (.+)$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern DISTRITO = Pattern.compile("^(?:el )?distrito(?: es| de)? (.+?)[.!?]*$");

    record Borrador(Map<Long, Map<Long, Integer>> locales, Map<Long, BigDecimal> preciosConfirmados, Long pedidoAnteriorId,
                    CotizarDeliveryService.Cotizacion envio, boolean pendienteDireccion, String direccionPendiente) {
        Borrador(Map<Long, Map<Long, Integer>> locales, Map<Long, BigDecimal> preciosConfirmados,
                 Long pedidoAnteriorId, CotizarDeliveryService.Cotizacion envio) {
            this(locales, preciosConfirmados, pedidoAnteriorId, envio, false, null);
        }
        Borrador(Map<Long, Map<Long, Integer>> locales, Map<Long, BigDecimal> preciosConfirmados, Long pedidoAnteriorId) {
            this(locales, preciosConfirmados, pedidoAnteriorId, null);
        }
        Borrador(Map<Long, Map<Long, Integer>> locales, Map<Long, BigDecimal> preciosConfirmados) {
            this(locales, preciosConfirmados, null);
        }
        Borrador(Map<Long, Map<Long, Integer>> locales) { this(locales, null); }
    }
    record Paso(ChatIAResponseDTO respuesta, Borrador borrador, UUID confirmacion, Long restauranteAplicado) {
        Paso(ChatIAResponseDTO respuesta, Borrador borrador, UUID confirmacion) {
            this(respuesta, borrador, confirmacion, null);
        }
        Paso(ChatIAResponseDTO respuesta, Borrador borrador) { this(respuesta, borrador, null); }
    }

    static boolean solicitaDelivery(String texto) {
        return texto.matches("^(?:quiero (?:un )?|revisar pedido por |prepara )?delivery$");
    }

    Paso consultar(String texto, Long restaurante, UUID chat, Borrador anterior) {
        return consultar(texto, texto, restaurante, chat, anterior);
    }

    Paso consultar(String texto, String original, Long restaurante, UUID chat, Borrador anterior) {
        texto = texto.strip().replaceAll("[.!?]+$", "");
        if (anterior != null && texto.matches("sigamos|continuemos|retoma (?:el )?carrito")) {
            if (anterior.pedidoAnteriorId() != null) return repetir(anterior.pedidoAnteriorId().toString(), anterior, null);
            texto = anterior.pendienteDireccion() ? "quiero delivery" : "ver carrito";
        }
        var repetir = REPETIR.matcher(texto);
        if (repetir.matches()) return repetir(repetir.group(1), anterior, null);
        if (texto.matches("^(?:combinar|reemplazar|usar) (?:el )?carrito$")) {
            if (anterior == null || anterior.pedidoAnteriorId() == null) {
                return pregunta("Primero dime qué pedido anterior quieres repetir.");
            }
            return repetir(anterior.pedidoAnteriorId().toString(), anterior,
                    texto.startsWith("usar") ? "usar" : texto.startsWith("combinar") ? "combinar" : "reemplazar");
        }
        if (texto.matches("(?:agrega|agregame|anade) (?:[1-9][0-9]?|un|uno|una|dos|tres|cuatro|cinco)")) {
            texto += " ese";
        }
        var cambio = CAMBIO.matcher(texto);
        boolean ver = texto.matches("^(ver|muestra|muestrame) (mi |el )?carrito$|^mi carrito$");
        boolean coincide = cambio.matches();
        boolean revisar = texto.matches("^(?:revisar|revisa|prepara) (?:mi |el )?pedido para recoger$|^(?:quiero |pedido para )?recoger$");
        var direccion = DIRECCION.matcher(original.strip());
        boolean conDireccion = direccion.matches();
        var calleSola = CALLE.matcher(original.strip());
        boolean conCalle = !conDireccion && calleSola.matches();
        var distritoSolo = DISTRITO.matcher(texto);
        boolean conDistrito = anterior != null && anterior.direccionPendiente() != null && distritoSolo.matches();
        boolean solicitarEnvio = solicitaDelivery(texto);
        if (!ver && !coincide && !revisar && !solicitarEnvio && !conDireccion && !conCalle && !conDistrito) return null;
        if (coincide && texto.matches(".*\\b(reserva|reservas|pedido|pedidos)\\b.*")) return null;
        if (restaurante == null) return pregunta("Elige un restaurante para preparar tu pedido.");

        var locales = new LinkedHashMap<Long, Map<Long, Integer>>();
        if (anterior != null) locales.putAll(anterior.locales());
        var lineas = new LinkedHashMap<>(locales.getOrDefault(restaurante, Map.of()));
        var carta = platos.listarPorRestaurante(restaurante);
        if (revisar || solicitarEnvio || conDireccion || conCalle || conDistrito) {
            if (lineas.isEmpty()) return pregunta("Agrega algún plato al carrito para preparar el pedido.");
            var precios = new LinkedHashMap<Long, BigDecimal>();
            for (var plato : carta) {
                if (lineas.containsKey(plato.getId()) && Boolean.TRUE.equals(plato.getDisponible()) && plato.getPrecio() != null) {
                    precios.put(plato.getId(), plato.getPrecio());
                }
            }
            if (precios.size() != lineas.size()) {
                return pregunta("Algún plato de tu carrito ya no está disponible. Revisa la carta y ajusta tu pedido.");
            }
            var resumen = carta.stream().filter(plato -> lineas.containsKey(plato.getId()))
                    .map(plato -> lineas.get(plato.getId()) + " × " + plato.getNombre())
                    .collect(java.util.stream.Collectors.joining(", "));
            if (solicitarEnvio || conDireccion || conCalle || conDistrito) {
                var carrito = mostrar(restaurante, locales, lineas, carta, "Este es tu carrito.");
                List<String> distritos;
                try {
                    distritos = delivery.distritos(restaurante);
                } catch (BusinessRuleException error) {
                    return new Paso(new ChatIAResponseDTO(Estado.CLARIFICATION_REQUIRED, error.getMessage()), carrito.borrador());
                }
                if (distritos.isEmpty()) return new Paso(new ChatIAResponseDTO(Estado.CLARIFICATION_REQUIRED,
                        "El restaurante todavía no tiene distritos y tarifas configurados. Puedes revisar el pedido para recoger."),
                        carrito.borrador());
                String calle = conDireccion ? direccion.group(1).strip().replaceFirst("[,;]$", "").strip()
                        : conCalle ? calleSola.group(1).strip() : anterior == null ? null : anterior.direccionPendiente();
                if (calle != null && calle.length() > 200) {
                    return formularioDelivery(carrito, distritos, "Indica una dirección de hasta 200 caracteres.", null);
                }
                if (!conDireccion && !conDistrito) {
                    return formularioDelivery(carrito, distritos, calle == null ? "Dime la dirección y el distrito de entrega."
                            : "Tengo la dirección " + calle + ". ¿En qué distrito está?", calle);
                }
                CotizarDeliveryService.Cotizacion envio;
                try {
                    envio = delivery.cotizar(restaurante, calle, conDireccion ? direccion.group(2) : distritoSolo.group(1));
                } catch (BusinessRuleException error) {
                    return formularioDelivery(carrito, distritos, error.getMessage(), calle);
                }
                var total = carrito.respuesta().carrito().subtotal().add(envio.tarifa());
                var textoEnvio = "Pedido por delivery: " + resumen + ". Entrega en " + envio.destino()
                        + ". Envío S/ " + envio.tarifa().toPlainString() + ". Total S/ " + total.toPlainString() + ".";
                var respuesta = tarjetaDelivery(carrito, textoEnvio, new DeliveryChat(distritos,
                        envio.direccion(), envio.distrito(), envio.tarifa(), total));
                return new Paso(respuesta, new Borrador(carrito.borrador().locales(), Map.copyOf(precios), null, envio),
                        UUID.randomUUID());
            }
            var paso = mostrar(restaurante, locales, lineas, carta, "Pedido para recoger: " + resumen + ".");
            return new Paso(paso.respuesta(), new Borrador(paso.borrador().locales(), Map.copyOf(precios)), UUID.randomUUID());
        }
        if (ver) {
            var paso = mostrar(restaurante, locales, lineas, carta, "Este es tu carrito.");
            return anterior == null ? new Paso(paso.respuesta(), null) : paso;
        }
        var accion = cambio.group(1);
        var referencia = cambio.group(3).strip();
        var seleccion = buscar(carta, referencia, chat);
        if (seleccion.size() != 1) {
            if (referencia.equals("ese")) return pregunta("¿Qué plato quieres agregar? Puedes decir su nombre o elegirlo en la carta.");
            return pregunta(seleccion.isEmpty() ? "No encontré ese plato en la carta del restaurante."
                    : "Encontré varios platos con ese nombre. Indícame el nombre completo.");
        }
        var plato = seleccion.getFirst();
        int cantidad = cantidad(cambio.group(2));
        if (accion.equals("quita") || accion.equals("elimina")) {
            if (!lineas.containsKey(plato.getId())) return pregunta("Ese plato no está en tu carrito.");
            int restante = cambio.group(2) == null ? 0 : lineas.get(plato.getId()) - cantidad;
            if (restante <= 0) lineas.remove(plato.getId());
            else lineas.put(plato.getId(), restante);
        } else {
            if (!Boolean.TRUE.equals(plato.getDisponible()) || plato.getPrecio() == null) {
                return pregunta("Ese plato no está disponible para el pedido.");
            }
            int total = accion.equals("pon") ? cantidad : lineas.getOrDefault(plato.getId(), 0) + cantidad;
            if (total < 1 || total > 99) return pregunta("Indica una cantidad entre 1 y 99.");
            lineas.put(plato.getId(), total);
        }
        return mostrar(restaurante, locales, lineas, carta, "Actualicé " + plato.getNombre() + " en tu carrito.");
    }

    private Paso repetir(String numero, Borrador anterior, String decision) {
        com.restopilot.backend.modules.pedidos.dto.PedidoResponseDTO pedido;
        try {
            pedido = numero == null
                    ? pedidos.getMisPedidos(PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "fechaCreacion", "id")))
                            .stream().findFirst().orElse(null)
                    : pedidos.getById(Long.valueOf(numero));
        } catch (ResourceNotFoundException | NumberFormatException error) {
            pedido = null;
        }
        if (pedido == null) return pregunta("No encontré ese pedido en tu historial.");

        var restaurante = pedido.restauranteId();
        var carta = platos.listarPorRestaurante(restaurante);
        var locales = new LinkedHashMap<Long, Map<Long, Integer>>();
        if (anterior != null) locales.putAll(anterior.locales());
        var carritoActual = locales.getOrDefault(restaurante, Map.of());
        var lineas = new LinkedHashMap<Long, Integer>();
        if ("usar".equals(decision) && !carritoActual.isEmpty()) {
            return pregunta("Ya tienes platos en ese carrito. Elige combinar o reemplazar.");
        }
        if ("combinar".equals(decision)) lineas.putAll(carritoActual);
        var cambios = new java.util.ArrayList<String>();
        boolean tieneDisponibles = false;
        boolean hayAgotados = false;
        for (var detalle : pedido.detalles()) {
            var plato = carta.stream().filter(item -> item.getId().equals(detalle.platoId())).findFirst().orElse(null);
            if (plato == null || !Boolean.TRUE.equals(plato.getDisponible()) || plato.getPrecio() == null) {
                hayAgotados = true;
                cambios.add(detalle.nombrePlatoSnapshot() + " ya no está disponible.");
                continue;
            }
            tieneDisponibles = true;
            int cantidad = lineas.getOrDefault(plato.getId(), 0) + detalle.cantidad();
            if (cantidad > 99) {
                return pregunta("La cantidad de " + plato.getNombre() + " supera 99 unidades. Ajusta el carrito o elige reemplazarlo.");
            }
            lineas.put(plato.getId(), cantidad);
            if (detalle.precioUnitario() != null && plato.getPrecio().compareTo(detalle.precioUnitario()) != 0) {
                cambios.add(plato.getNombre() + " pasó de S/ " + detalle.precioUnitario() + " a S/ " + plato.getPrecio() + ".");
            }
        }
        boolean vistaPrevia = decision == null;
        var localesOriginales = Map.copyOf(locales);
        var texto = vistaPrevia ? "Revisé tu pedido #" + pedido.id() + " de " + pedido.restauranteNombre() + "."
                : "Actualicé tu carrito de " + pedido.restauranteNombre() + ".";
        var paso = mostrar(restaurante, locales, lineas, carta, texto);
        var tarjeta = paso.respuesta().carrito();
        var instrucciones = !tieneDisponibles
                ? "Puedo mostrarte la carta de este restaurante para elegir sustitutos."
                : vistaPrevia && !carritoActual.isEmpty() ? "¿Quieres combinar o reemplazar el carrito?"
                : vistaPrevia ? "Puedes decir «usar carrito» para agregar los platos disponibles."
                : "Puedes ajustar las cantidades, ver la carta o revisar el pedido para recoger.";
        var mensaje = texto + " " + String.join(" ", cambios) + " " + instrucciones;
        var sustitutos = hayAgotados && (!vistaPrevia || !tieneDisponibles)
                ? carta.stream().filter(item -> Boolean.TRUE.equals(item.getDisponible()) && item.getPrecio() != null
                        && !lineas.containsKey(item.getId())).limit(5).map(item -> HerramientasCliente.tarjetaCarta(item, null)).toList()
                : List.<ChatIAResponseDTO.PlatoChat>of();
        var respuesta = new ChatIAResponseDTO(Estado.ANSWER, mensaje, null, null, null, null, null, null,
                sustitutos, null, null, new CarritoChat(restaurante, tarjeta.lineas(), tarjeta.subtotal(),
                        vistaPrevia && tieneDisponibles ? pedido.id() : null, cambios, !carritoActual.isEmpty()));
        if (vistaPrevia && tieneDisponibles) {
            return new Paso(respuesta, new Borrador(localesOriginales, null, pedido.id()));
        }
        if (!tieneDisponibles) return new Paso(respuesta, new Borrador(localesOriginales), null, restaurante);
        return new Paso(respuesta, paso.borrador(), null, restaurante);
    }

    ChatIAResponseDTO confirmar(Long restaurante, Borrador borrador) {
        var detalles = borrador.locales().get(restaurante).entrySet().stream()
                .map(linea -> new DetallePedidoRequestDTO(linea.getKey(), linea.getValue(), null)).toList();
        var envio = borrador.envio();
        var modalidad = envio == null ? TipoEntrega.RECOGER : TipoEntrega.DELIVERY;
        var solicitud = new PedidoRequestDTO(restaurante, modalidad, null, envio == null ? null : envio.destino(), detalles);
        var pedido = pedidos.crearPedido(solicitud, borrador.preciosConfirmados(), envio);
        return new ChatIAResponseDTO(Estado.ANSWER, "Registré el pedido #" + pedido.id()
                + (envio == null ? " para recoger. Está " : " por delivery. Está ")
                + pedido.estado().name().toLowerCase(java.util.Locale.ROOT) + ".", null, pedido.id());
    }

    private static Paso formularioDelivery(Paso carrito, List<String> distritos, String mensaje, String calle) {
        var ejemplo = calle == null ? "dirección Av. Lima 123, distrito " : "distrito ";
        return new Paso(tarjetaDelivery(carrito, mensaje + " Por voz puedes decir «" + ejemplo + distritos.getFirst() + "».",
                new DeliveryChat(distritos, calle, null, null, null)),
                new Borrador(carrito.borrador().locales(), null, null, null, true, calle));
    }

    private static ChatIAResponseDTO tarjetaDelivery(Paso paso, String mensaje, DeliveryChat envio) {
        var carrito = paso.respuesta().carrito();
        return new ChatIAResponseDTO(Estado.ANSWER, mensaje, null, null, null, null, null, null,
                null, null, null, new CarritoChat(carrito.restauranteId(), carrito.lineas(), carrito.subtotal(),
                        null, List.of(), false, envio));
    }

    private Paso mostrar(Long restaurante, Map<Long, Map<Long, Integer>> locales, Map<Long, Integer> lineas,
                         List<PlatoResponseDTO> carta, String texto) {
        locales.put(restaurante, Map.copyOf(lineas));
        var tarjetas = lineas.entrySet().stream().flatMap(item -> carta.stream()
                .filter(plato -> plato.getId().equals(item.getKey()) && plato.getPrecio() != null)
                .limit(1).map(plato -> new LineaCarrito(plato.getId(), plato.getNombre(), item.getValue(), plato.getPrecio())))
                .toList();
        var subtotal = tarjetas.stream().map(item -> item.precio().multiply(BigDecimal.valueOf(item.cantidad())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        String mensaje = tarjetas.isEmpty() ? "El carrito de este restaurante está vacío."
                : texto + " Subtotal S/ " + subtotal.toPlainString() + ".";
        return new Paso(new ChatIAResponseDTO(Estado.ANSWER, mensaje, null, null, null, null, null, null,
                null, null, null, new CarritoChat(restaurante, tarjetas, subtotal)), new Borrador(Map.copyOf(locales)));
    }

    private List<PlatoResponseDTO> buscar(List<PlatoResponseDTO> carta, String texto, UUID chat) {
        if (texto.matches("#[1-9][0-9]{0,18}")) {
            try {
                long id = Long.parseLong(texto.substring(1));
                return carta.stream().filter(item -> item.getId() == id).toList();
            } catch (NumberFormatException error) {
                return List.of();
            }
        }
        if (texto.matches("(primero|segundo|tercero|ese)")) {
            if (chat == null) return List.of();
            var opciones = chats.ultimosPlatos(chat);
            int indice = switch (texto) { case "segundo" -> 1; case "tercero" -> 2; default -> 0; };
            if (indice < opciones.size() && (!texto.equals("ese") || opciones.size() == 1)) {
                var id = opciones.get(indice).id();
                return carta.stream().filter(item -> item.getId().equals(id)).toList();
            }
            return List.of();
        }
        var exactos = carta.stream().filter(item -> normalizar(item.getNombre()).equals(texto)).toList();
        return exactos.isEmpty() ? carta.stream().filter(item -> normalizar(item.getNombre()).contains(texto)).toList() : exactos;
    }

    private static String normalizar(String texto) {
        return java.text.Normalizer.normalize(texto, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT).strip();
    }

    private static int cantidad(String texto) {
        if (texto == null) return 1;
        return switch (texto) {
            case "un", "uno", "una" -> 1;
            case "dos" -> 2;
            case "tres" -> 3;
            case "cuatro" -> 4;
            case "cinco" -> 5;
            default -> Integer.parseInt(texto);
        };
    }

    private static Paso pregunta(String texto) {
        return new Paso(new ChatIAResponseDTO(Estado.CLARIFICATION_REQUIRED, texto), null);
    }
}
