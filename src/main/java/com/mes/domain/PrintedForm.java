package com.mes.domain;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Напечатанный бланк чек-листа. Номер назначается до печати — он попадает в QR-код листа;
 * {@code layout} — разметка полей (JSON {@link com.mes.ocr.form.FormLayout}), по ней читается фото (ADR 0011).
 */
@Entity
@Table(name = "printed_forms")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PrintedForm {

    @Id
    private UUID id;

    @Column(name = "production_order_id", nullable = false)
    private UUID productionOrderId;

    @Column(name = "page_count", nullable = false)
    private int pageCount;

    @Column(name = "layout", nullable = false, columnDefinition = "TEXT")
    private String layout;

    @Column(name = "printed_by", nullable = false, length = 255)
    private String printedBy;

    @Column(name = "printed_at", nullable = false)
    private Instant printedAt;
}
