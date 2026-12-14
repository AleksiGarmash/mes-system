package com.mes.ocr.form;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Распознаватель подготовленных полей (чернила на белом): сейчас Tesseract, позже — модель цифр. */
public interface FieldRecognizer {

    /** Поле на линии: номер партии или вес. */
    Optional<Recognized> recognize(BufferedImage field, FieldKind kind);

    /**
     * Цифры клеток: для каждого поля — его заполненные клетки слева направо, на выходе по цифре
     * (или пусто) на клетку. Поля всей страницы приходят одной пачкой.
     */
    default List<List<Optional<Recognized>>> recognizeDigits(List<List<BufferedImage>> fields) {
        List<List<Optional<Recognized>>> result = new ArrayList<>();
        for (List<BufferedImage> cells : fields) {
            List<Optional<Recognized>> digits = new ArrayList<>();
            for (BufferedImage cell : cells) {
                digits.add(recognize(cell, FieldKind.WEIGHT).filter(r -> r.text().matches("\\d")));
            }
            result.add(digits);
        }
        return result;
    }

    /** Текст и уверенность 0–1. */
    record Recognized(String text, double confidence) {
    }
}
