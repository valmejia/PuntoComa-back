package com.puntocoma.back.repository;

import com.puntocoma.back.entity.LecturaProgreso;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface LecturaProgresoRepository extends JpaRepository<LecturaProgreso, Long> {
    Optional<LecturaProgreso> findByUsuarioIdAndLibroId(Long usuarioId, Long libroId);
    List<LecturaProgreso> findByUsuarioId(Long usuarioId);
}
