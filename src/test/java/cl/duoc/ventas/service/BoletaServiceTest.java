package cl.duoc.ventas.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import cl.duoc.ventas.client.CatalogoClient;
import cl.duoc.ventas.client.CatalogoClient.ProductoReservado;
import cl.duoc.ventas.client.CatalogoClient.ReservaStock;
import cl.duoc.ventas.dto.BoletaRequest;
import cl.duoc.ventas.dto.BoletaResponse;
import cl.duoc.ventas.exception.ReglaNegocioException;
import cl.duoc.ventas.exception.ServicioNoDisponibleException;
import cl.duoc.ventas.model.*;
import cl.duoc.ventas.repository.BoletaRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

// Prueba unitaria de la lógica de compra. El microservicio de Catálogo se simula
// con un mock de CatalogoClient: así se prueba qué hace Ventas en cada respuesta.
@ExtendWith(MockitoExtension.class)
class BoletaServiceTest {
  @Mock BoletaRepository boletas;
  @Mock CatalogoClient catalogo;
  @Mock PagoService pagos;
  @InjectMocks BoletaService service;

  private BoletaRequest compra(int cantidad, String tarjeta) {
    return new BoletaRequest(
      new BoletaRequest.Cliente("Javiera", "Rojas"),
      new BoletaRequest.Envio("Calle 1", "", "RM", "Providencia", ""),
      List.of(new BoletaRequest.Item("me005", cantidad)),
      tarjeta);
  }

  // Bravecto: precio vigente 16.900 (oferta), como lo calcula Catálogo.
  private ReservaStock reserva(boolean aprobada, String motivo, int cantidad) {
    return new ReservaStock(aprobada, motivo, List.of(new ProductoReservado("ME005", "Bravecto",
      "antiparasitarios", "Antiparasitarios", 16900, cantidad, "img.jpg")));
  }

  @Test
  void compraAprobadaUsaElPrecioDeCatalogoYQuedaPagada() {
    when(catalogo.reservar(Map.of("ME005", 2))).thenReturn(reserva(true, null, 2));
    when(pagos.cobrar(anyString(), anyInt()))
      .thenReturn(new PagoService.ResultadoPago(true, "AUT-123456", null));
    when(boletas.save(any(Boleta.class))).thenAnswer(inv -> inv.getArgument(0));

    BoletaResponse boleta = service.crear(compra(2, "4111111111111111"), "cliente@gmail.com");

    assertEquals("Pagada", boleta.estado());
    assertEquals(33800, boleta.total());           // 2 x 16.900
    assertEquals("Bravecto", boleta.items().get(0).nombre());
    assertEquals("Antiparasitarios", boleta.items().get(0).categoriaNombre());
    assertEquals("1111", boleta.pago().ultimosDigitos());
    verify(catalogo, never()).devolver(any());
  }

  @Test
  void sinStockLaBoletaQuedaRechazadaYNoSeCobra() {
    when(catalogo.reservar(any())).thenReturn(reserva(false, "Stock insuficiente para Bravecto.", 20));
    when(boletas.save(any(Boleta.class))).thenAnswer(inv -> inv.getArgument(0));

    BoletaResponse boleta = service.crear(compra(20, "4111111111111111"), "cliente@gmail.com");

    assertEquals("Rechazada", boleta.estado());
    assertTrue(boleta.pago().motivo().contains("Stock insuficiente"));
    verify(pagos, never()).cobrar(anyString(), anyInt());
    verify(catalogo, never()).devolver(any());
  }

  @Test
  void pagoRechazadoDevuelveElStockAlCatalogo() {
    when(catalogo.reservar(any())).thenReturn(reserva(true, null, 1));
    when(pagos.cobrar(anyString(), anyInt()))
      .thenReturn(new PagoService.ResultadoPago(false, null, "Tarjeta rechazada por el emisor."));
    when(boletas.save(any(Boleta.class))).thenAnswer(inv -> inv.getArgument(0));

    BoletaResponse boleta = service.crear(compra(1, "4000000000000002"), "cliente@gmail.com");

    assertEquals("Rechazada", boleta.estado());
    verify(catalogo).devolver(Map.of("ME005", 1));
  }

  @Test
  void siCatalogoEstaCaidoLaCompraFallaSinGuardarNada() {
    when(catalogo.reservar(any())).thenThrow(new ServicioNoDisponibleException("Catálogo caído"));

    assertThrows(ServicioNoDisponibleException.class,
      () -> service.crear(compra(1, "4111111111111111"), "cliente@gmail.com"));
    verify(pagos, never()).cobrar(anyString(), anyInt());
    verify(boletas, never()).save(any());
  }

  @Test
  void anularUnaVentaDevuelveElStockAlCatalogo() {
    Boleta boleta = new Boleta();
    boleta.setNumero(1L);
    boleta.setEstado(EstadoBoleta.PAGADA);
    DetalleBoleta d = new DetalleBoleta();
    d.setProductoCodigo("ME005");
    d.setCantidad(3);
    boleta.agregarDetalle(d);
    when(boletas.findById(1L)).thenReturn(Optional.of(boleta));

    service.cambiarEstado(1L, EstadoBoleta.ANULADA);

    assertEquals(EstadoBoleta.ANULADA, boleta.getEstado());
    verify(catalogo).devolver(Map.of("ME005", 3));
  }

  @Test
  void siCatalogoEstaCaidoNoSeAnulaLaVenta() {
    Boleta boleta = new Boleta();
    boleta.setNumero(1L);
    boleta.setEstado(EstadoBoleta.PAGADA);
    DetalleBoleta d = new DetalleBoleta();
    d.setProductoCodigo("ME005");
    d.setCantidad(1);
    boleta.agregarDetalle(d);
    when(boletas.findById(1L)).thenReturn(Optional.of(boleta));
    doThrow(new ServicioNoDisponibleException("Catálogo caído")).when(catalogo).devolver(any());

    assertThrows(ServicioNoDisponibleException.class,
      () -> service.cambiarEstado(1L, EstadoBoleta.ANULADA));
    assertEquals(EstadoBoleta.PAGADA, boleta.getEstado());
  }

  @Test
  void noPermiteCambiosDeEstadoInvalidos() {
    Boleta boleta = new Boleta();
    boleta.setNumero(2L);
    boleta.setEstado(EstadoBoleta.RECHAZADA);
    when(boletas.findById(2L)).thenReturn(Optional.of(boleta));

    assertThrows(ReglaNegocioException.class,
      () -> service.cambiarEstado(2L, EstadoBoleta.ENVIADA));
  }
}
