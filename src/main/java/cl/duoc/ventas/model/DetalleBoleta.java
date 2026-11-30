package cl.duoc.ventas.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Tabla DETALLE_BOLETA: una línea de la boleta.
// El producto vive en otro microservicio (Catálogo), por eso no hay llave foránea:
// se guarda una "foto" del producto al momento de la compra (código, nombre,
// categoría, imagen y precio cobrado). Así las boletas se pueden ver aunque
// Catálogo esté caído, y un cambio de precio futuro no altera las ventas pasadas.
@Entity @Table(name = "detalle_boleta")
@Getter @Setter @NoArgsConstructor
public class DetalleBoleta {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(optional = false)
  @JoinColumn(name = "boleta_numero")
  private Boleta boleta;

  @Column(name = "producto_codigo", nullable = false, length = 20)
  private String productoCodigo;

  @Column(nullable = false, length = 100)
  private String nombreProducto;

  @Column(length = 60)
  private String categoriaId;

  @Column(length = 50)
  private String categoriaNombre;

  @Column(length = 500)
  private String imagen;

  @Column(nullable = false)
  private Integer precioUnitario;

  @Column(nullable = false)
  private Integer cantidad;

  @Column(nullable = false)
  private Integer subtotal;
}
