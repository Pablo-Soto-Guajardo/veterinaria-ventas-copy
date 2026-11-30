package cl.duoc.ventas.client;

import cl.duoc.ventas.exception.RecursoNoEncontradoException;
import cl.duoc.ventas.exception.ReglaNegocioException;
import cl.duoc.ventas.exception.ServicioNoDisponibleException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

// Cliente REST del microservicio de Catálogo (comunicación entre microservicios).
// - Se identifica con la clave de servicio (header X-Api-Key), no con el JWT del usuario.
// - Tiene tiempos máximos de espera: si Catálogo está caído o lento, Ventas no se
//   queda colgado; lanza ServicioNoDisponibleException y responde 503.
@Component
public class CatalogoClient {
  private static final Logger log = LoggerFactory.getLogger(CatalogoClient.class);
  static final String NO_DISPONIBLE =
    "El catálogo no está disponible en este momento. Intenta la compra en unos minutos.";

  private final RestClient http;

  // Lo que se envía al catálogo y lo que responde (mismos campos que su API de inventario).
  public record ItemStock(String codigo, Integer cantidad) {}
  public record SolicitudStock(List<ItemStock> items) {}
  public record ProductoReservado(String codigo, String nombre, String categoria,
    String categoriaNombre, Integer precioUnitario, Integer cantidad, String imagen) {}
  public record ReservaStock(boolean aprobada, String motivo, List<ProductoReservado> items) {}

  public CatalogoClient(
      @Value("${app.catalogo.url}") String url,
      @Value("${app.servicio.api-key:}") String apiKey,
      @Value("${app.catalogo.timeout-conexion-ms:2000}") long timeoutConexion,
      @Value("${app.catalogo.timeout-lectura-ms:5000}") long timeoutLectura) {
    SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
    fabrica.setConnectTimeout(Duration.ofMillis(timeoutConexion));
    fabrica.setReadTimeout(Duration.ofMillis(timeoutLectura));
    this.http = RestClient.builder()
      .baseUrl(url)
      .requestFactory(fabrica)
      .defaultHeader("X-Api-Key", apiKey)
      .build();
  }

  // Pide al catálogo revisar y descontar el stock. Devuelve el precio vigente
  // y los datos de cada producto para guardar la boleta.
  public ReservaStock reservar(Map<String, Integer> cantidades) {
    try {
      ReservaStock reserva = http.post()
        .uri("/api/v1/inventario/reservas")
        .contentType(MediaType.APPLICATION_JSON)
        .body(solicitud(cantidades))
        .retrieve()
        .body(ReservaStock.class);
      if (reserva == null || reserva.items() == null) {
        throw new ServicioNoDisponibleException(NO_DISPONIBLE);
      }
      return reserva;
    } catch (HttpClientErrorException.NotFound e) {
      throw new RecursoNoEncontradoException(mensaje(e, "Producto no encontrado"));
    } catch (HttpClientErrorException.BadRequest e) {
      throw new ReglaNegocioException(mensaje(e, "Datos de la compra no válidos"));
    } catch (RestClientException e) {
      log.warn("Catálogo no respondió al reservar stock: {}", e.getMessage());
      throw new ServicioNoDisponibleException(NO_DISPONIBLE);
    }
  }

  // Devuelve unidades al stock (pago rechazado o venta anulada).
  public void devolver(Map<String, Integer> cantidades) {
    try {
      http.post()
        .uri("/api/v1/inventario/devoluciones")
        .contentType(MediaType.APPLICATION_JSON)
        .body(solicitud(cantidades))
        .retrieve()
        .toBodilessEntity();
    } catch (RestClientException e) {
      log.warn("Catálogo no respondió al devolver stock: {}", e.getMessage());
      throw new ServicioNoDisponibleException(
        "El catálogo no está disponible para devolver el stock. Intenta de nuevo en unos minutos.");
    }
  }

  private static SolicitudStock solicitud(Map<String, Integer> cantidades) {
    return new SolicitudStock(cantidades.entrySet().stream()
      .map(e -> new ItemStock(e.getKey(), e.getValue())).toList());
  }

  // Extrae el mensaje { "error": "..." } que responde el catálogo.
  private static String mensaje(RestClientResponseException e, String porDefecto) {
    Matcher m = Pattern.compile("\"error\"\\s*:\\s*\"([^\"]*)\"").matcher(e.getResponseBodyAsString());
    return m.find() ? m.group(1) : porDefecto;
  }
}
