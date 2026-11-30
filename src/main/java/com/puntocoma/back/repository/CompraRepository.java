package com.puntocoma.back.repository;

import com.puntocoma.back.entity.Compra;
import com.puntocoma.back.entity.CompraItem;
import com.puntocoma.back.entity.FormatoLibro;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CompraRepository extends JpaRepository<Compra, Long> {

    @EntityGraph(attributePaths = "items")
    List<Compra> findByUsuarioIdOrderByFechaDescIdDesc(Long usuarioId);

    @EntityGraph(attributePaths = "items")
    Optional<Compra> findWithItemsById(Long id);

    @EntityGraph(attributePaths = "items")
    List<Compra> findByFechaGreaterThanEqualAndFechaLessThanOrderByFechaDescIdDesc(java.time.LocalDateTime desde, java.time.LocalDateTime hasta);

    long countByUsuarioId(Long usuarioId);

    @Query("select count(ci) > 0 from CompraItem ci where ci.compra.usuario.id = :usuarioId and ci.libro.id = :libroId")
    boolean haComprado(@Param("usuarioId") Long usuarioId, @Param("libroId") Long libroId);

    @Query("select ci from CompraItem ci join fetch ci.compra c where c.usuario.id = :usuarioId and ci.formato = :formato order by c.fecha desc, ci.id desc")
    List<CompraItem> itemsPorFormato(@Param("usuarioId") Long usuarioId, @Param("formato") FormatoLibro formato);
}
