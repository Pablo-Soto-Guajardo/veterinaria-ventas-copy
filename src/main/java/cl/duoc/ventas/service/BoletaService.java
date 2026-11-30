package cl.duoc.ventas.service;

import cl.duoc.ventas.client.CatalogoClient;
import cl.duoc.ventas.client.CatalogoClient.ProductoReservado;
import cl.duoc.ventas.client.CatalogoClient.ReservaStock;
import cl.duoc.ventas.dto.*;
import cl.duoc.ventas.exception.*;
import cl.duoc.ventas.model.*;
import cl.duoc.ventas.repository.BoletaRepository;
import java.time.LocalDateTime;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Lógica de negocio del microservicio de Ventas: registrar compras y gestionar órdenes.
// El stock y los precios pertenecen al microservicio de Catálogo; aquí solo se
// consultan por REST (CatalogoClient). Esta base de datos guarda únicamente ventas.
@Service
public class BoletaService {
  private static final Logger log = LoggerFactory.getLogger(BoletaService.class);

  private final BoletaRepository boletas;
  private final CatalogoClient catalogo;
  private final PagoService pagos;

  public BoletaService(BoletaRepository boletas, CatalogoClient catalogo, PagoService pagos) {
    this.boletas = boletas;
    this.catalogo = catalogo;
    this.pagos = pagos;
  }

  /*
   * Flujo de una compra entre microservicios:
   * 1. Agrupa los ítems repetidos.
   * 2. Pide a Catálogo reservar el stock. Catálogo revisa y descuenta de forma
   *    atómica y devuelve el precio vigente de cada producto (no el del cliente).
   *    Si Catálogo está caído: 503 y no se guarda nada.
   * 3. Si no había stock, la boleta queda "Rechazada" con el motivo.
   * 4. Cobra con la pasarela simulada. Si se rechaza, se DEVUELVE el stock a
   *    Catálogo (compensación) y la boleta queda "Rechazada".
   * 5. Si se aprueba, la boleta queda "Pagada".
   */
  @Transactional
  public BoletaResponse crear(BoletaRequest request, String correoUsuario) {
    Map<String, Integer> cantidades = new LinkedHashMap<>();
    for (BoletaRequest.Item item : request.items()) {
      cantidades.merge(item.codigo().trim().toUpperCase(), item.cantidad(), Integer::sum);
    }

    ReservaStock reserva = catalogo.reservar(cantidades);

    Boleta boleta = nuevaBoleta(request, correoUsuario);
    int total = 0;
    for (ProductoReservado producto : reserva.items()) {
      DetalleBoleta detalle = new DetalleBoleta();
      detalle.setProductoCodigo(producto.codigo());
      detalle.setNombreProducto(producto.nombre());
      detalle.setCategoriaId(producto.categoria());
      detalle.setCategoriaNombre(producto.categoriaNombre());
      detalle.setImagen(producto.imagen());
      detalle.setPrecioUnitario(producto.precioUnitario());
      detalle.setCantidad(producto.cantidad());
      detalle.setSubtotal(producto.precioUnitario() * producto.cantidad());
      boleta.agregarDetalle(detalle);
      total += detalle.getSubtotal();
    }
    boleta.setTotal(total);

    boolean stockReservado = reserva.aprobada();
    if (!stockReservado) {
      rechazar(boleta, reserva.motivo());
    } else {
      PagoService.ResultadoPago pago = pagos.cobrar(request.numeroTarjeta(), total);
      if (pago.aprobado()) {
        boleta.setEstado(EstadoBoleta.PAGADA);
        boleta.setPagoCodigoAutorizacion(pago.codigoAutorizacion());
      } else {
        devolverStockSinFallar(cantidades);
        stockReservado = false;
        rechazar(boleta, pago.motivo());
      }
    }

    try {
      return BoletaResponse.desde(boletas.save(boleta));
    } catch (RuntimeException e) {
      // Si la venta no se pudo guardar, el stock reservado vuelve al catálogo.
      if (stockReservado) devolverStockSinFallar(cantidades);
      throw e;
    }
  }

  private Boleta nuevaBoleta(BoletaRequest request, String correoUsuario) {
    Boleta boleta = new Boleta();
    boleta.setFecha(LocalDateTime.now());
    boleta.setUsuarioCorreo(correoUsuario.toLowerCase());
    boleta.setClienteNombre(request.cliente().nombre().trim());
    boleta.setClienteApellidos(request.cliente().apellidos().trim());
    boleta.setEnvioCalle(request.envio().calle().trim());
    boleta.setEnvioDepartamento(texto(request.envio().departamento()));
    boleta.setEnvioRegion(request.envio().region());
    boleta.setEnvioComuna(request.envio().comuna());
    boleta.setEnvioIndicaciones(texto(request.envio().indicaciones()));
    boleta.setPagoMedio("Tarjeta");
    String digitos = request.numeroTarjeta().replace(" ", "");
    boleta.setPagoUltimosDigitos(digitos.substring(Math.max(0, digitos.length() - 4)));
    return boleta;
  }

  private void rechazar(Boleta boleta, String motivo) {
    boleta.setEstado(EstadoBoleta.RECHAZADA);
    boleta.setPagoMotivo(motivo);
  }

  // Compensación: si Catálogo no responde justo ahora, se registra en el log para
  // ajustar el stock a mano; la boleta igual queda rechazada (el cliente no pagó).
  private void devolverStockSinFallar(Map<String, Integer> cantidades) {
    try {
      catalogo.devolver(cantidades);
    } catch (RuntimeException e) {
      log.error("No se pudo devolver el stock {} al catálogo. Requiere ajuste manual.", cantidades, e);
    }
  }

  // ADMIN y VENDEDOR: todas las boletas, o las de un cliente con ?correo=
  // No depende de Catálogo: funciona aunque ese microservicio esté caído.
  @Transactional(readOnly = true)
  public List<BoletaResponse> listar(String correo) {
    List<Boleta> lista = (correo == null || correo.isBlank())
      ? boletas.findAllByOrderByNumeroDesc()
      : boletas.findByUsuarioCorreoIgnoreCaseOrderByNumeroDesc(correo.trim());
    return lista.stream().map(BoletaResponse::desde).toList();
  }

  @Transactional(readOnly = true)
  public List<BoletaResponse> listarPropias(String correo) {
    return listar(correo);
  }

  // Personal (ADMIN/VENDEDOR) ve cualquier boleta; un cliente solo las suyas.
  @Transactional(readOnly = true)
  public BoletaResponse buscar(Long numero, Authentication auth) {
    Boleta boleta = buscarEntidad(numero);
    boolean esPersonal = tieneRol(auth, "ROLE_ADMIN") || tieneRol(auth, "ROLE_VENDEDOR");
    if (!esPersonal && !boleta.getUsuarioCorreo().equalsIgnoreCase(auth.getName())) {
      throw new AccesoDenegadoException("No puedes ver boletas de otros clientes");
    }
    return BoletaResponse.desde(boleta);
  }

  // Solo ADMIN. Al anular una venta, Catálogo devuelve el stock al inventario.
  // Si Catálogo está caído, responde 503 y la boleta NO cambia de estado,
  // para que inventario y ventas nunca queden descuadrados.
  @Transactional
  public BoletaResponse cambiarEstado(Long numero, String nuevoEstado) {
    Boleta boleta = buscarEntidad(numero);
    if (!EstadoBoleta.TODOS.contains(nuevoEstado)) {
      throw new ReglaNegocioException("Estado no válido: " + nuevoEstado);
    }
    if (!EstadoBoleta.puedeCambiar(boleta.getEstado(), nuevoEstado)) {
      throw new ReglaNegocioException("No se puede pasar de " + boleta.getEstado() + " a " + nuevoEstado);
    }
    if (EstadoBoleta.ANULADA.equals(nuevoEstado) && EstadoBoleta.esVenta(boleta.getEstado())) {
      Map<String, Integer> cantidades = new LinkedHashMap<>();
      for (DetalleBoleta d : boleta.getDetalles()) {
        cantidades.merge(d.getProductoCodigo(), d.getCantidad(), Integer::sum);
      }
      catalogo.devolver(cantidades);
    }
    boleta.setEstado(nuevoEstado);
    return BoletaResponse.desde(boleta);
  }

  // Solo se eliminan boletas sin efecto en el inventario (rechazadas o anuladas).
  @Transactional
  public void eliminar(Long numero) {
    Boleta boleta = buscarEntidad(numero);
    if (EstadoBoleta.esVenta(boleta.getEstado())) {
      throw new ReglaNegocioException("Solo se pueden eliminar boletas rechazadas o anuladas. "
        + "Primero anula la venta.");
    }
    boletas.delete(boleta);
  }

  private Boleta buscarEntidad(Long numero) {
    return boletas.findById(numero)
      .orElseThrow(() -> new RecursoNoEncontradoException("Boleta no encontrada: " + numero));
  }

  private static boolean tieneRol(Authentication auth, String rol) {
    return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals(rol));
  }

  static String texto(String valor) {
    return valor == null ? "" : valor.trim();
  }
}
