package com.puntocoma.back.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Compra pagada con el pago simulado (HU-07). Guarda una copia de precios y títulos al momento de pagar. */
@Entity
@Table(name = "compras")
public class Compra {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Folio legible, por ejemplo TK-000123. */
    @Column(unique = true, length = 20)
    private String referencia;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario;

    @Column(nullable = false)
    private LocalDateTime fecha;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EstadoCompra estado = EstadoCompra.PAGADA;

    @Enumerated(EnumType.STRING)
    @Column(name = "modalidad_entrega", nullable = false, length = 20)
    private ModalidadEntrega modalidadEntrega;

    /** HU-10: el vendedor actualiza la entrega de los pedidos físicos. Null en compras anteriores al Sprint 4. */
    @Enumerated(EnumType.STRING)
    @Column(name = "estado_entrega", length = 20)
    private EstadoEntrega estadoEntrega;

    /** Sólo marca y últimos 4 dígitos, nunca el número completo. Ej.: "Visa •• 4242". */
    @Column(name = "metodo_pago", nullable = false, length = 40)
    private String metodoPago;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal subtotal;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal envio;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal total;

    @OneToMany(mappedBy = "compra", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<CompraItem> items = new ArrayList<>();

    @PrePersist
    void prePersist() {
        if (fecha == null) fecha = LocalDateTime.now();
    }

    public void agregarItem(CompraItem item) {
        item.setCompra(this);
        items.add(item);
    }

    public Long getId() { return id; }
    public String getReferencia() { return referencia; }
    public void setReferencia(String referencia) { this.referencia = referencia; }
    public Usuario getUsuario() { return usuario; }
    public void setUsuario(Usuario usuario) { this.usuario = usuario; }
    public LocalDateTime getFecha() { return fecha; }
    public void setFecha(LocalDateTime fecha) { this.fecha = fecha; }
    public EstadoCompra getEstado() { return estado; }
    public void setEstado(EstadoCompra estado) { this.estado = estado; }
    public ModalidadEntrega getModalidadEntrega() { return modalidadEntrega; }
    public void setModalidadEntrega(ModalidadEntrega modalidadEntrega) { this.modalidadEntrega = modalidadEntrega; }
    /** Compras previas sin estado: las digitales se consideran entregadas y las físicas pendientes. */
    public EstadoEntrega getEstadoEntrega() {
        if (estadoEntrega != null) return estadoEntrega;
        return modalidadEntrega == ModalidadEntrega.DIGITAL ? EstadoEntrega.ENTREGADA : EstadoEntrega.PENDIENTE;
    }
    public void setEstadoEntrega(EstadoEntrega estadoEntrega) { this.estadoEntrega = estadoEntrega; }
    public String getMetodoPago() { return metodoPago; }
    public void setMetodoPago(String metodoPago) { this.metodoPago = metodoPago; }
    public BigDecimal getSubtotal() { return subtotal; }
    public void setSubtotal(BigDecimal subtotal) { this.subtotal = subtotal; }
    public BigDecimal getEnvio() { return envio; }
    public void setEnvio(BigDecimal envio) { this.envio = envio; }
    public BigDecimal getTotal() { return total; }
    public void setTotal(BigDecimal total) { this.total = total; }
    public List<CompraItem> getItems() { return items; }
}
