package cl.duoc.ventas.repository;

import cl.duoc.ventas.model.Boleta;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BoletaRepository extends JpaRepository<Boleta, Long> {
  List<Boleta> findAllByOrderByNumeroDesc();
  List<Boleta> findByUsuarioCorreoIgnoreCaseOrderByNumeroDesc(String correo);
}
