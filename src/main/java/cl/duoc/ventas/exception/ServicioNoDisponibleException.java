package cl.duoc.ventas.exception;

// Otro microservicio (Catálogo) no respondió. Se traduce a 503 Service Unavailable:
// la venta no se puede completar ahora, pero el resto de Ventas sigue funcionando.
public class ServicioNoDisponibleException extends RuntimeException {
  public ServicioNoDisponibleException(String mensaje) {
    super(mensaje);
  }
}
