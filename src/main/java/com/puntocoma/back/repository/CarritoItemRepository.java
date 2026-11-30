package com.puntocoma.back.repository;

import com.puntocoma.back.entity.CarritoItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CarritoItemRepository extends JpaRepository<CarritoItem, Long> {

    List<CarritoItem> findByUsuarioIdOrderByFechaAgregadoAscIdAsc(Long usuarioId);

    Optional<CarritoItem> findByUsuarioIdAndLibroId(Long usuarioId, Long libroId);

    Optional<CarritoItem> findByIdAndUsuarioId(Long id, Long usuarioId);

    @Modifying
    @Query("delete from CarritoItem c where c.usuario.id = :usuarioId")
    void vaciar(@Param("usuarioId") Long usuarioId);
}
