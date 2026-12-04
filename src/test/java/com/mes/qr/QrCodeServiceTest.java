package com.mes.qr;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class QrCodeServiceTest {

    private final QrCodeService qrCodeService = new QrCodeService(new ObjectMapper());

    @Test
    void generateThenDecode_roundTripsOrderWithoutFormId() {
        // Этот UUID приводил к пропуску QR при первом сканировании.
        UUID orderId = UUID.fromString("dd9da64b-7b38-4f91-7c91-34888c547aa0");
        OrderQrPayload payload = new OrderQrPayload(orderId, "ORD-2026-042", "SM-17", 3);

        BufferedImage qrImage = qrCodeService.generate(payload);

        assertEquals(Optional.of(payload), qrCodeService.decode(qrImage, OrderQrPayload.class));
    }

    @Test
    void decode_distinguishesTwoPrintsOfTheSameOrder() {
        UUID orderId = UUID.fromString("6e6a4d89-4709-5549-5513-3401cd5132bc");
        // Первый QR вызывал ошибку формата при первом сканировании.
        OrderQrPayload first = new OrderQrPayload(orderId, "ORD-2026-042", "SM-17", 3,
                UUID.fromString("50ad813c-cbc2-47aa-7157-24a52018a4ef"));
        OrderQrPayload second = new OrderQrPayload(orderId, "ORD-2026-042", "SM-17", 3,
                UUID.fromString("81fd5c88-44e9-6c72-fb8d-ece56be3a185"));

        assertEquals(Optional.of(first), qrCodeService.decode(qrCodeService.generatePng(first), OrderQrPayload.class));
        assertEquals(Optional.of(second), qrCodeService.decode(qrCodeService.generatePng(second), OrderQrPayload.class));
    }

    @Test
    void decode_onPlainImageWithoutQr_returnsEmpty() {
        BufferedImage blank = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
        Optional<OrderQrPayload> decoded = qrCodeService.decode(blank, OrderQrPayload.class);
        assertTrue(decoded.isEmpty());
    }

    @Test
    void generatePng_producesValidPngBytes() {
        OrderQrPayload payload = new OrderQrPayload(UUID.randomUUID(), "ORD-1", "R-1", 1);
        byte[] png = qrCodeService.generatePng(payload);

        assertTrue(png.length > 0);
        // Сигнатура PNG
        assertEquals((byte) 0x89, png[0]);
        assertEquals('P', png[1]);
        assertEquals('N', png[2]);
        assertEquals('G', png[3]);
    }
}
