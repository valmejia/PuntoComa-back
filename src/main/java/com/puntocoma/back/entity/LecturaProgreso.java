package com.puntocoma.back.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** HU-09: posición de lectura de un usuario en un libro digital (para retomar donde se quedó). */
@Entity
@Table(name = "lectura_progreso", uniqueConstraints = @UniqueConstraint(columnNames = {"usuario_id", "libro_id"}))
public class LecturaProgreso {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "libro_id", nullable = false)
    private Libro libro;

    /** Página actual, empezando en 1. */
    @Column(nullable = false)
    private int pagina = 1;

    @Column(name = "total_paginas", nullable = false)
    private int totalPaginas = 1;

    @Column(nullable = false)
    private LocalDateTime actualizado;

    @PrePersist
    @PreUpdate
    void tocar() {
        actualizado = LocalDateTime.now();
    }

    public int porcentaje() {
        return totalPaginas <= 0 ? 0 : (int) Math.round(pagina * 100.0 / totalPaginas);
    }

    public Long getId() { return id; }
    public Usuario getUsuario() { return usuario; }
    public void setUsuario(Usuario usuario) { this.usuario = usuario; }
    public Libro getLibro() { return libro; }
    public void setLibro(Libro libro) { this.libro = libro; }
    public int getPagina() { return pagina; }
    public void setPagina(int pagina) { this.pagina = pagina; }
    public int getTotalPaginas() { return totalPaginas; }
    public void setTotalPaginas(int totalPaginas) { this.totalPaginas = totalPaginas; }
    public LocalDateTime getActualizado() { return actualizado; }
}
