# Veterinaria San Marcos – Ventas API (microservicio)

Microservicio de **ventas**: compras, boletas y estados de las órdenes.
Es uno de los tres microservicios del backend:

| Microservicio | Puerto | Base de datos | Responsabilidad |
|---------------|--------|---------------|-----------------|
| veterinaria-auth | 8081 | `veterinaria_auth` | Usuarios, roles, login y JWT |
| veterinaria-catalogo | 8082 | `veterinaria_catalogo` | Categorías, productos y stock |
| **veterinaria-ventas** | **8083** | **`veterinaria_ventas`** | **Compras, boletas y estados de órdenes** |

| Dato | Valor |
|------|-------|
| Swagger | http://localhost:8083/swagger-ui/index.html (botón **Authorize** para pegar el JWT) |
| Tecnologías | Java 17, Spring Boot 4.1.2, Spring Security, Spring Data JPA, RestClient, JJWT 0.12.6, springdoc 3.2.0 |

## Modelo de datos

```
USUARIO ┄┄> BOLETA 1 ── N DETALLE_BOLETA ┄┄> PRODUCTO
(Auth)                                      (Catálogo)
```

- `boleta` (numero, fecha, estado, usuario_correo, datos del cliente, envío, total, pago)
- `detalle_boleta` (id, boleta_numero, producto_codigo, nombre_producto, categoria_id,
  categoria_nombre, imagen, precio_unitario, cantidad, subtotal)

Usuario y producto viven en **otros microservicios**, por eso no hay llaves foráneas hacia ellos
(líneas punteadas). La boleta guarda el correo del JWT y cada detalle guarda una **foto del
producto** al momento de la compra. Gracias a eso, las boletas, "Mis compras", las órdenes y los
reportes funcionan **aunque Catálogo esté caído**.

## Compra entre microservicios (`POST /api/v1/boletas`)

1. Agrupa los ítems y llama a Catálogo `POST /api/v1/inventario/reservas` (con `X-Api-Key`).
   Catálogo revisa y descuenta el stock de forma atómica y devuelve el precio vigente.
2. Si no hay stock, la boleta queda `Rechazada` con el motivo.
3. Cobra con la pasarela simulada (`4000 0000 0000 0002` = rechazada).
4. Si el pago se rechaza, **devuelve el stock** a Catálogo (compensación) y la boleta queda `Rechazada`.
5. Si se aprueba, queda `Pagada`.

**Tolerancia a fallos:** `CatalogoClient` tiene tiempos máximos (2 s para conectar, 5 s para
responder). Si Catálogo no responde, la compra devuelve **503** con un mensaje claro y no se
guarda nada; el resto de Ventas sigue respondiendo normalmente. Anular una venta también
devuelve el stock; si Catálogo está caído, responde 503 y la boleta no cambia de estado.

## Endpoints y permisos

| Método | Ruta | ADMIN | VENDEDOR | CLIENTE | Sin token |
|--------|------|:-----:|:--------:|:-------:|:---------:|
| POST | `/api/v1/boletas` | ✔ | 403 | ✔ | 401 |
| GET | `/api/v1/boletas` (`?correo=`) | ✔ | ✔ | 403 | 401 |
| GET | `/api/v1/boletas/mias` | ✔ | ✔ | ✔ | 401 |
| GET | `/api/v1/boletas/{numero}` | ✔ | ✔ | solo las suyas | 401 |
| PUT | `/api/v1/boletas/{numero}/estado` | ✔ | 403 | 403 | 401 |
| DELETE | `/api/v1/boletas/{numero}` | ✔ | 403 | 403 | 401 |

Estados: `Pagada → Enviada → Entregada`, o `Anulada`. Solo se eliminan boletas `Rechazada` o `Anulada`.

## Ejecutar en Windows (PowerShell)

Primero inicia **veterinaria-auth** y **veterinaria-catalogo**. En otra terminal:

```powershell
$env:JWT_SECRET = Get-Content "$HOME\jwt_secret.txt"   # el mismo de Auth
$env:VENTAS_DB_USER = "ventas_app"
$env:VENTAS_DB_PASSWORD = "TU_CLAVE"
.\mvnw.cmd spring-boot:run
```

Variables opcionales: `CATALOGO_URL` (por defecto `http://localhost:8082`) y `SERVICIO_API_KEY`
(en local tiene un valor de desarrollo igual al de Catálogo; en producción es obligatorio).

## Pruebas

```powershell
.\mvnw.cmd test
```

- `BoletaServiceTest` (**Mockito**, Catálogo simulado): compra aprobada con el precio de Catálogo,
  sin stock, pago rechazado con devolución de stock, Catálogo caído (no guarda nada), anulación con
  devolución y anulación con Catálogo caído.
- `VentasApiIntegrationTest`: Ventas con H2 y un **Catálogo falso** (JDK HttpServer). Compra 201,
  pago rechazado que devuelve stock, **Catálogo caído → compra 503 pero las boletas siguen
  disponibles**, permisos por rol y token de otro emisor.
