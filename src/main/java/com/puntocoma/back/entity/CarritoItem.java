package com.puntocoma.back.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** Libro en el carrito de un usuario (HU-06). Se guarda en el servidor para que no se pierda. */
@Entity
@Table(name = "carrito_items", uniqueConstraints = @UniqueConstraint(columnNames = {"usuario_id", "libro_id"}))
public class CarritoItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "libro_id", nullable = false)
    private Libro libro;

    @Column(nullable = false)
    private int cantidad = 1;

    @Column(name = "fecha_agregado", nullable = false)
    private LocalDateTime fechaAgregado;

    @PrePersist
    void prePersist() {
        if (fechaAgregado == null) fechaAgregado = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public Usuario getUsuario() { return usuario; }
    public void setUsuario(Usuario usuario) { this.usuario = usuario; }
    public Libro getLibro() { return libro; }
    public void setLibro(Libro libro) { this.libro = libro; }
    public int getCantidad() { return cantidad; }
    public void setCantidad(int cantidad) { this.cantidad = cantidad; }
    public LocalDateTime getFechaAgregado() { return fechaAgregado; }
}
