package com.mes.ocr.form;

import java.util.List;

/** Разметка бланка: строится тем же кодом, что его печатает, поэтому положение полей известно заранее. */
public record FormLayout(float pageWidth, float pageHeight, int pageCount, List<FieldBox> fields) {

    /** Угловая метка — маркер ArUco ({@link FormMarkers}); все размеры в пунктах. */
    public static final float MARKER_SIZE = 20f;
    /** Печатать у самой кромки листа (обычно до 5 мм). */
    public static final float MARKER_INSET = 14f;
    /** Поле на линии: высота и положение линии от верха поля. */
    public static final float FIELD_HEIGHT = 25f;
    public static final float FIELD_LINE_OFFSET = 20f;

    /** Клетка под цифру ≈ 4,6 × 6,7 мм, как в бланках для машинного чтения. */
    public static final float CELL_WIDTH = 13f;
    public static final float CELL_HEIGHT = 19f;
    public static final float CELL_GAP = 2.5f;
    public static final float COMMA_GAP = 7f;
    /** Рамка клеток светлее чернил: оператору видна, а при чтении отсекается порогом (1 — белый). */
    public static final float CELL_GRAY = 0.72f;
    public static final float CELL_LINE_WIDTH = 0.6f;

    /** Левый верхний угол метки; {@code corner}: 0 — левый верхний угол листа, дальше по часовой. */
    public static double[] markerOrigin(int corner, double pageWidth, double pageHeight) {
        double right = pageWidth - MARKER_INSET - MARKER_SIZE;
        double bottom = pageHeight - MARKER_INSET - MARKER_SIZE;
        return switch (corner) {
            case 0 -> new double[]{MARKER_INSET, MARKER_INSET};
            case 1 -> new double[]{right, MARKER_INSET};
            case 2 -> new double[]{right, bottom};
            case 3 -> new double[]{MARKER_INSET, bottom};
            default -> throw new IllegalArgumentException("Угол листа 0–3: " + corner);
        };
    }

    /** Углы метки в порядке BoofCV: левый верхний, правый верхний, правый нижний, левый нижний. */
    public double[][] markerCorners(int corner) {
        double[] o = markerOrigin(corner, pageWidth, pageHeight);
        double s = MARKER_SIZE;
        return new double[][]{{o[0], o[1]}, {o[0] + s, o[1]}, {o[0] + s, o[1] + s}, {o[0], o[1] + s}};
    }

    public List<FieldBox> fieldsOnPage(int page) {
        return fields.stream().filter(f -> f.page() == page).toList();
    }
}
