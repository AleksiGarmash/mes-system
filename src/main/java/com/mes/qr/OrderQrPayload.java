package com.mes.qr;

import java.util.UUID;

/**
 * Полезная нагрузка QR-кода задания, печатаемого на бланке чек-листа: какое задание и рецептура
 * на листе — чтобы не полагаться на OCR для самого критичного поля документа.
 *
 * @param formId напечатанный экземпляр бланка: по нему берётся сохранённая разметка (ADR 0011);
 *               {@code null} у бланков, напечатанных до появления этого поля
 */
public record OrderQrPayload(
        UUID orderId,
        String orderNo,
        String recipeCode,
        Integer recipeVersion,
        UUID formId
) {
    public OrderQrPayload(UUID orderId, String orderNo, String recipeCode, Integer recipeVersion) {
        this(orderId, orderNo, recipeCode, recipeVersion, null);
    }
}
