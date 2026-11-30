package cl.duoc.ventas.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

// Swagger: http://localhost:8083/swagger-ui/index.html
// El botón Authorize permite pegar el JWT para probar los endpoints protegidos.
@Configuration
@OpenAPIDefinition(
  info = @Info(
    title = "Veterinaria San Marcos - Ventas API",
    version = "2.0",
    description = "Microservicio de ventas: compras, boletas y estados de las órdenes. "
      + "Requiere el JWT emitido por Auth (botón Authorize)"),
  security = @SecurityRequirement(name = "bearerAuth")
)
@SecurityScheme(
  name = "bearerAuth",
  type = SecuritySchemeType.HTTP,
  scheme = "bearer",
  bearerFormat = "JWT"
)
public class OpenApiConfig {}
