package cl.duoc.ventas.config;

import cl.duoc.ventas.model.*;
import cl.duoc.ventas.repository.BoletaRepository;
import java.time.LocalDateTime;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.*;

// Carga tres boletas de ejemplo la primera vez que se inicia el servicio (si la
// tabla está vacía). Son las mismas de la Evaluación 2. Cada detalle guarda la
// "foto" del producto, porque los productos viven en el microservicio de Catálogo.
@Configuration
public class DatosIniciales {
  private static final String IMG_ME004 = "https://images.unsplash.com/photo-1583511655857-d19b40a7a54e?w=600&auto=format&fit=crop&q=60";
  private static final String IMG_HI001 = "https://images.unsplash.com/photo-1548767797-d8c844163c4c?w=600&auto=format&fit=crop&q=60";
  private static final String IMG_AL002 = "https://images.unsplash.com/photo-1568640347023-a616a30bc3bd?w=600&auto=format&fit=crop&q=60";
  private static final String IMG_EDU001 = "https://images.unsplash.com/photo-1601758228041-f3b2795255f1?w=600&auto=format&fit=crop&q=60";
  private static final String IMG_ME013 = "https://images.unsplash.com/photo-1548767797-d8c844163c4c?w=600&auto=format&fit=crop&q=60";

  @Bean CommandLineRunner ventasIniciales(BoletaRepository boletas) {
    return args -> {
      if (boletas.count() > 0) return;

      Boleta b1 = boleta("2026-09-20T12:32:00", EstadoBoleta.PAGADA, "Los Crisantemos 120, Edificio Norte",
        "Depto 603", "Dejar con conserjería.", "1111", "AUT-584211", null);
      detalle(b1, "ME004", "Nexgard (Afoxolaner)", "antiparasitarios", "Antiparasitarios", IMG_ME004, 9500, 2);
      detalle(b1, "HI001", "Kit cepillo dental doble", "higiene", "Higiene y cuidado", IMG_HI001, 2490, 1);
      boletas.save(b1);

      Boleta b2 = boleta("2026-10-01T09:05:00", EstadoBoleta.ENVIADA, "Los Crisantemos 120, Edificio Norte",
        "Depto 603", "", "1111", "AUT-610934", null);
      detalle(b2, "AL002", "Dieta gastrointestinal canina", "alimentos", "Alimentos clínicos", IMG_AL002, 28990, 1);
      detalle(b2, "EDU001", "Guía de primeros auxilios y vacunación", "educacion", "Educación", IMG_EDU001, 0, 1);
      boletas.save(b2);

      Boleta b3 = boleta("2026-10-03T16:47:00", EstadoBoleta.RECHAZADA, "Los Crisantemos 120, Edificio Norte",
        "", "", "0002", null, "Tarjeta rechazada por el emisor.");
      detalle(b3, "ME013", "Apoquel 16mg (Oclacitinib)", "dermatologia", "Dermatología", IMG_ME013, 19800, 1);
      boletas.save(b3);
    };
  }

  private Boleta boleta(String fecha, String estado, String calle, String depto,
      String indicaciones, String digitos, String autorizacion, String motivo) {
    Boleta b = new Boleta();
    b.setFecha(LocalDateTime.parse(fecha));
    b.setEstado(estado);
    b.setUsuarioCorreo("cliente@gmail.com");
    b.setClienteNombre("Javiera");
    b.setClienteApellidos("Rojas Fuentes");
    b.setEnvioCalle(calle);
    b.setEnvioDepartamento(depto);
    b.setEnvioRegion("RM");
    b.setEnvioComuna("Providencia");
    b.setEnvioIndicaciones(indicaciones);
    b.setPagoMedio("Tarjeta");
    b.setPagoUltimosDigitos(digitos);
    b.setPagoCodigoAutorizacion(autorizacion);
    b.setPagoMotivo(motivo);
    b.setTotal(0);
    return b;
  }

  private void detalle(Boleta boleta, String codigo, String nombre, String categoria,
      String categoriaNombre, String imagen, int precio, int cantidad) {
    DetalleBoleta d = new DetalleBoleta();
    d.setProductoCodigo(codigo);
    d.setNombreProducto(nombre);
    d.setCategoriaId(categoria);
    d.setCategoriaNombre(categoriaNombre);
    d.setImagen(imagen);
    d.setPrecioUnitario(precio);
    d.setCantidad(cantidad);
    d.setSubtotal(precio * cantidad);
    boleta.agregarDetalle(d);
    boleta.setTotal(boleta.getTotal() + d.getSubtotal());
  }
}
