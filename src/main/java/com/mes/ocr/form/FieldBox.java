package com.mes.ocr.form;

import java.util.List;
import java.util.UUID;

/**
 * Рукописное поле на бланке. Координаты — пункты от левого <b>верхнего</b> угла страницы, как у пикселей фото.
 * Вес пишется по цифре в клетку ({@code cells}), запятая — перед последними {@code fractionDigits} клетками.
 *
 * @param targetId к чему относится значение: для веса и лота — строка рецептуры
 */
public record FieldBox(int page, UUID targetId, FieldKind kind, float x, float y, float width, float height,
                       List<Cell> cells, int fractionDigits) {

    public FieldBox {
        cells = List.copyOf(cells);
        if (fractionDigits < 0 || fractionDigits > cells.size()) {
            throw new IllegalArgumentException("Дробных клеток больше, чем клеток в поле");
        }
    }

    /** Поле на линии, без клеток. */
    public FieldBox(int page, UUID targetId, FieldKind kind, float x, float y, float width, float height) {
        this(page, targetId, kind, x, y, width, height, List.of(), 0);
    }

    /** Поле из клеток; прямоугольник поля — их общая рамка. */
    public static FieldBox ofCells(int page, UUID targetId, FieldKind kind, List<Cell> cells, int fractionDigits) {
        if (cells.isEmpty()) {
            throw new IllegalArgumentException("Поле из клеток без клеток");
        }
        float left = Float.MAX_VALUE, top = Float.MAX_VALUE, right = -Float.MAX_VALUE, bottom = -Float.MAX_VALUE;
        for (Cell c : cells) {
            left = Math.min(left, c.x());
            top = Math.min(top, c.y());
            right = Math.max(right, c.x() + c.width());
            bottom = Math.max(bottom, c.y() + c.height());
        }
        return new FieldBox(page, targetId, kind, left, top, right - left, bottom - top, cells, fractionDigits);
    }

    public boolean hasCells() {
        return !cells.isEmpty();
    }

    public int integerCells() {
        return cells.size() - fractionDigits;
    }

    public record Cell(float x, float y, float width, float height) {
    }
}
