package com.restopilot.backend.modules.pedidos.service;

import com.restopilot.backend.core.exception.BusinessRuleException;
import com.restopilot.backend.modules.pedidos.entity.CoberturaDelivery;
import com.restopilot.backend.modules.pedidos.repository.CoberturaDeliveryRepository;
import com.restopilot.backend.modules.restaurante.repository.RestauranteRepository;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CotizarDeliveryService {
    private final CoberturaDeliveryRepository coberturas;
    private final RestauranteRepository restaurantes;

    public record Cotizacion(String direccion, String distrito, BigDecimal tarifa) {
        public String destino() { return direccion + ", " + distrito; }
    }

    @Transactional(readOnly = true)
    public List<String> distritos(Long local) {
        var restaurante = restaurantes.findById(local)
                .orElseThrow(() -> new BusinessRuleException("El restaurante no está disponible."));
        if (!Boolean.TRUE.equals(restaurante.getActivo()) || !Boolean.TRUE.equals(restaurante.getAceptaDelivery())) {
            throw new BusinessRuleException("Este restaurante no ofrece delivery.");
        }
        return coberturas.findByRestauranteIdOrderByDistrito(local).stream().map(CoberturaDelivery::getDistrito).toList();
    }

    @Transactional(readOnly = true)
    public Cotizacion cotizar(Long local, String direccion, String distrito) {
        var opciones = distritos(local);
        var clave = normalizar(distrito);
        if (!opciones.contains(clave)) throw new BusinessRuleException("El restaurante no tiene cobertura para ese distrito.");
        var cotizacion = coberturas.findByRestauranteIdAndDistrito(local, clave)
                .map(cobertura -> new Cotizacion(direccion.strip(), clave, cobertura.getTarifa()))
                .orElseThrow(() -> new BusinessRuleException("El restaurante no tiene cobertura para ese distrito."));
        if (cotizacion.direccion().isBlank() || cotizacion.destino().length() > 255) {
            throw new BusinessRuleException("Indica una dirección completa de hasta 255 caracteres incluyendo el distrito.");
        }
        return cotizacion;
    }

    @Transactional
    public void revalidar(Long local, Cotizacion cotizacion) {
        var cobertura = coberturas.buscarTarifaVigente(local, cotizacion.distrito())
                .orElseThrow(() -> new BusinessRuleException("Cambió la cobertura. Vuelve a cotizar el envío."));
        if (cobertura.getTarifa().compareTo(cotizacion.tarifa()) != 0) {
            throw new BusinessRuleException("Cambió la tarifa de envío. Vuelve a cotizar antes de confirmar.");
        }
    }

    private static String normalizar(String texto) {
        return Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).strip().replaceAll("\\s+", " ");
    }
}
