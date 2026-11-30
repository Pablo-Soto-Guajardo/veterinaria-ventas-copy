package cl.duoc.ventas;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// Prueba de integración del microservicio de Ventas.
// - Levanta Ventas con H2 y lo llama por HTTP con JWT firmados con el secreto de prueba.
// - El microservicio de Catálogo se reemplaza por un servidor HTTP falso (JDK HttpServer)
//   que se puede "apagar" para probar que Ventas sigue funcionando sin él.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class VentasApiIntegrationTest {
  @Value("${local.server.port}") int puerto;
  @Value("${app.jwt.secret}") String secreto;
  private final HttpClient cliente = HttpClient.newHttpClient();

  static HttpServer catalogoFalso;
  static final AtomicBoolean catalogoCaido = new AtomicBoolean(false);
  static final AtomicInteger devoluciones = new AtomicInteger();

  @DynamicPropertySource
  static void catalogo(DynamicPropertyRegistry registro) {
    try {
      catalogoFalso = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    catalogoFalso.createContext("/api/v1/inventario/reservas", ex -> {
      if (!autorizado(ex)) return;
      responder(ex, 200, """
        {"aprobada":true,"motivo":null,"items":[{"codigo":"HI002","nombre":"Limpiador ótico",
         "categoria":"higiene","categoriaNombre":"Higiene y cuidado","precioUnitario":6500,
         "cantidad":1,"imagen":""}]}
        """);
    });
    catalogoFalso.createContext("/api/v1/inventario/devoluciones", ex -> {
      if (!autorizado(ex)) return;
      devoluciones.incrementAndGet();
      ex.sendResponseHeaders(204, -1);
      ex.close();
    });
    catalogoFalso.start();
    registro.add("app.catalogo.url", () -> "http://localhost:" + catalogoFalso.getAddress().getPort());
  }

  // El catálogo falso exige la clave de servicio, igual que el real.
  // Si está "caído", responde 503 a todo.
  private static boolean autorizado(HttpExchange ex) throws IOException {
    ex.getRequestBody().readAllBytes();
    if (catalogoCaido.get()) {
      responder(ex, 503, "{\"error\":\"caído\"}");
      return false;
    }
    if (!"clave-de-prueba".equals(ex.getRequestHeaders().getFirst("X-Api-Key"))) {
      responder(ex, 401, "{\"error\":\"sin clave\"}");
      return false;
    }
    return true;
  }

  private static void responder(HttpExchange ex, int estado, String json) throws IOException {
    byte[] cuerpo = json.getBytes(StandardCharsets.UTF_8);
    ex.getResponseHeaders().add("Content-Type", "application/json");
    ex.sendResponseHeaders(estado, cuerpo.length);
    ex.getResponseBody().write(cuerpo);
    ex.close();
  }

  @AfterEach
  void encenderCatalogo() {
    catalogoCaido.set(false);
  }

  @AfterAll
  static void detenerCatalogo() {
    catalogoFalso.stop(0);
  }

  private String token(String correo, String rol, String issuer) {
    Date ahora = new Date();
    return Jwts.builder().issuer(issuer).subject(correo).claim("rol", rol)
      .issuedAt(ahora).expiration(new Date(ahora.getTime() + 60_000))
      .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(secreto))).compact();
  }

  private String token(String correo, String rol) {
    return token(correo, rol, "veterinaria-auth");
  }

  private HttpResponse<String> enviar(String metodo, String ruta, String json, String token)
      throws Exception {
    HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + puerto + ruta))
      .header("Content-Type", "application/json")
      .method(metodo, json == null ? HttpRequest.BodyPublishers.noBody()
        : HttpRequest.BodyPublishers.ofString(json));
    if (token != null) builder.header("Authorization", "Bearer " + token);
    return cliente.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static final String COMPRA = """
    {"cliente":{"nombre":"Javiera","apellidos":"Rojas"},
     "envio":{"calle":"Los Crisantemos 120","departamento":"","region":"RM","comuna":"Providencia","indicaciones":""},
     "items":[{"codigo":"HI002","cantidad":1}],
     "numeroTarjeta":"%s"}
    """;

  @Test
  void clienteCompraYVeSuBoletaPeroNoLaDeOtro() throws Exception {
    String t = token("cliente@gmail.com", "CLIENTE");
    var compra = enviar("POST", "/api/v1/boletas", COMPRA.formatted("4111 1111 1111 1111"), t);
    assertEquals(201, compra.statusCode());
    assertTrue(compra.body().contains("\"estado\":\"Pagada\""));
    assertTrue(compra.body().contains("Limpiador ótico"));

    assertEquals(200, enviar("GET", "/api/v1/boletas/mias", null, t).statusCode());
    // La boleta 1 de los datos iniciales es de cliente@gmail.com; otro cliente no puede verla.
    assertEquals(200, enviar("GET", "/api/v1/boletas/1", null, t).statusCode());
    assertEquals(403, enviar("GET", "/api/v1/boletas/1", null, token("otro@gmail.com", "CLIENTE")).statusCode());
  }

  @Test
  void pagoRechazadoDevuelveElStockAlCatalogo() throws Exception {
    int antes = devoluciones.get();
    var compra = enviar("POST", "/api/v1/boletas", COMPRA.formatted("4000 0000 0000 0002"),
      token("cliente@gmail.com", "CLIENTE"));
    assertEquals(201, compra.statusCode());
    assertTrue(compra.body().contains("\"estado\":\"Rechazada\""));
    assertEquals(antes + 1, devoluciones.get());
  }

  @Test
  void conCatalogoCaidoLaCompraResponde503PeroLasBoletasSiguenDisponibles() throws Exception {
    catalogoCaido.set(true);
    String t = token("cliente@gmail.com", "CLIENTE");

    var compra = enviar("POST", "/api/v1/boletas", COMPRA.formatted("4111 1111 1111 1111"), t);
    assertEquals(503, compra.statusCode());
    assertTrue(compra.body().contains("catálogo no está disponible"));

    // El resto del microservicio de Ventas sigue funcionando.
    assertEquals(200, enviar("GET", "/api/v1/boletas/mias", null, t).statusCode());
    assertEquals(200, enviar("GET", "/api/v1/boletas", null, token("vendedor@duoc.cl", "VENDEDOR")).statusCode());
  }

  @Test
  void vendedorPuedeVerBoletasYClienteNo() throws Exception {
    assertEquals(200, enviar("GET", "/api/v1/boletas", null, token("vendedor@duoc.cl", "VENDEDOR")).statusCode());
    assertEquals(403, enviar("GET", "/api/v1/boletas", null, token("cliente@gmail.com", "CLIENTE")).statusCode());
  }

  @Test
  void vendedorNoPuedeCambiarEstadoDeBoletas() throws Exception {
    var r = enviar("PUT", "/api/v1/boletas/1/estado", "{\"estado\":\"Enviada\"}",
      token("vendedor@duoc.cl", "VENDEDOR"));
    assertEquals(403, r.statusCode());
  }

  @Test
  void comprarSinTokenEntrega401() throws Exception {
    assertEquals(401, enviar("POST", "/api/v1/boletas", COMPRA.formatted("4111 1111 1111 1111"), null).statusCode());
  }

  @Test
  void tokenDeOtroEmisorEntrega401() throws Exception {
    String falso = token("admin@duoc.cl", "ADMIN", "otro-emisor");
    assertEquals(401, enviar("GET", "/api/v1/boletas", null, falso).statusCode());
  }
}
