package com.restopilot.backend.modules.notificaciones.service;

import com.restopilot.backend.core.exception.BusinessRuleException;
import com.restopilot.backend.modules.auth.entity.Rol;
import com.restopilot.backend.modules.notificaciones.entity.CasoAvisoOperativo;
import com.restopilot.backend.modules.notificaciones.entity.ReglaAvisoOperativo;
import com.restopilot.backend.modules.notificaciones.entity.ReglaAvisoOperativo.Tipo;
import com.restopilot.backend.modules.notificaciones.repository.CasoAvisoOperativoRepository;
import com.restopilot.backend.modules.notificaciones.repository.ReglaAvisoOperativoRepository;
import com.restopilot.backend.modules.pedidos.entity.EstadoPedido;
import com.restopilot.backend.modules.pedidos.repository.PedidoRepository;
import com.restopilot.backend.modules.reservas.entity.EstadoReserva;
import com.restopilot.backend.modules.reservas.repository.ReservaRepository;
import com.restopilot.backend.modules.restaurante.repository.RestauranteRepository;
import com.restopilot.backend.security.AccesoRestaurante;
import com.restopilot.backend.security.CurrentUser;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AvisosOperativosService {
    private final ReglaAvisoOperativoRepository reglas;
    private final CasoAvisoOperativoRepository casos;
    private final RestauranteRepository restaurantes;
    private final PedidoRepository pedidos;
    private final ReservaRepository reservas;
    private final NotificacionService notificaciones;
    private final AccesoRestaurante acceso;
    private final CurrentUser currentUser;
    private final com.restopilot.backend.modules.auth.repository.UsuarioRepository usuarios;
    private final Clock reloj;

    public record Regla(Tipo tipo, int minutos, LocalDateTime venceEn, boolean activa, List<Long> casos) {}

    @Transactional
    public Regla configurar(Long local, Tipo tipo, Integer minutos) {
        acceso.exigirGestion(local);
        var usuario = currentUser.get().getId();
        var restaurante = restaurantes.findByIdForUpdate(local)
                .orElseThrow(() -> new BusinessRuleException("El restaurante ya no está disponible."));
        var regla = reglas.findByRestauranteIdAndUsuarioIdOrderByTipo(local, usuario).stream()
                .filter(item -> item.getTipo() == tipo).findFirst().orElse(null);
        var ahora = LocalDateTime.now(reloj);
        if (minutos == null) {
            if (regla == null) throw new BusinessRuleException("No tienes una regla de ese tipo.");
            regla.desactivar();
        } else {
            if (minutos < 1 || minutos > 240) throw new BusinessRuleException("Indica un umbral entre 1 y 240 minutos.");
            var fin = restaurante.getHoraCierre() == null ? ahora.toLocalDate().plusDays(1).atStartOfDay()
                    : ahora.toLocalDate().atTime(restaurante.getHoraCierre());
            if (!fin.isAfter(ahora)) throw new BusinessRuleException("El turno de hoy ya terminó.");
            if (regla == null) regla = new ReglaAvisoOperativo(local, usuario, tipo);
            regla.activar(minutos, fin);
        }
        return resumen(reglas.save(regla), ahora);
    }

    @Transactional(readOnly = true)
    public List<Regla> consultar(Long local) {
        acceso.exigirGestion(local);
        var ahora = LocalDateTime.now(reloj);
        return reglas.findByRestauranteIdAndUsuarioIdOrderByTipo(local, currentUser.get().getId())
                .stream().map(regla -> resumen(regla, ahora)).toList();
    }

    @Transactional
    public void actualizarCampana(Long local, Long usuarioId) {
        if (restaurantes.findByIdForUpdate(local).isEmpty()) return;
        var usuario = usuarios.findById(usuarioId).orElse(null);
        if (usuario == null || !usuario.isEnabled() || usuario.getRestaurante() == null
                || !local.equals(usuario.getRestaurante().getId())
                || (usuario.getRol() != Rol.DUENO && usuario.getRol() != Rol.ADMINISTRADOR)) return;
        var ahora = LocalDateTime.now(reloj);

        for (var regla : reglas.findByRestauranteIdAndUsuarioIdOrderByTipo(local, usuario.getId())) {
            if (!vigente(regla, ahora)) continue;
            var notificadas = casos.casosNotificados(regla.getId(), ahora.toLocalDate());
            for (var caso : candidatos(regla, ahora)) {
                if (notificadas.contains(caso)) continue;
                casos.save(new CasoAvisoOperativo(regla.getId(), ahora.toLocalDate(), caso));
                String mensaje = regla.getTipo() == Tipo.PEDIDO_DEMORADO
                        ? "Pedido #" + caso + " demorado. Lleva al menos " + regla.getMinutos() + " minutos abierto."
                        : "Reserva #" + caso + " próxima. Empieza dentro de " + regla.getMinutos() + " minutos.";
                notificaciones.enviar(usuario.getId(), mensaje);
            }
        }
    }

    private Regla resumen(ReglaAvisoOperativo regla, LocalDateTime ahora) {
        boolean activa = vigente(regla, ahora);
        return new Regla(regla.getTipo(), regla.getMinutos(), regla.getVenceEn(), activa,
                activa ? candidatos(regla, ahora) : List.of());
    }

    private static boolean vigente(ReglaAvisoOperativo regla, LocalDateTime ahora) {
        return regla.isActiva() && regla.getVenceEn().isAfter(ahora);
    }

    private List<Long> candidatos(ReglaAvisoOperativo regla, LocalDateTime ahora) {
        return switch (regla.getTipo()) {
            case PEDIDO_DEMORADO -> pedidos.casosDemorados(regla.getRestauranteId(),
                    List.of(EstadoPedido.PENDIENTE, EstadoPedido.EN_PREPARACION), ahora.minusMinutes(regla.getMinutos()));
            case RESERVA_PROXIMA -> reservas.findByRestauranteIdAndFechaOrderByHoraInicioAsc(regla.getRestauranteId(), ahora.toLocalDate())
                    .stream().filter(r -> r.getEstado() == EstadoReserva.CONFIRMADA && r.getLlegadaRegistradaEn() == null)
                    .filter(r -> {
                        var inicio = r.getFecha().atTime(r.getHoraInicio());
                        return !inicio.isBefore(ahora) && !inicio.isAfter(ahora.plusMinutes(regla.getMinutos()));
                    }).map(r -> r.getId()).toList();
        };
    }
}
