package com.mes.pdf;

import com.mes.ocr.form.FieldBox;
import com.mes.ocr.form.FormLayout;
import com.mes.ocr.form.FormMarkers;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.io.IOException;

/**
 * Что система рисует на листе бланка поверх содержимого: угловые метки, QR-код и клетки полей.
 * Верстка листа, — и для бланка из рецептуры, и для шаблона (ADR 0011).
 * Поля задаются в координатах разметки ({@link FieldBox}, от верха листа).
 */
public final class FormOverlay {

    /** QR-код — в правом верхнем углу, на том же отступе от края, что и содержимое листа. */
    public static final float QR_MARGIN = 40f;

    private FormOverlay() {
    }

    /** Маркеры ArUco по углам листа {@code page} (с нуля). */
    public static void markers(PDPageContentStream stream, float pageWidth, float pageHeight, int page) throws IOException {
        for (int corner = 0; corner < 4; corner++) {
            double[] origin = FormLayout.markerOrigin(corner, pageWidth, pageHeight);
            FormMarkers.draw((x, top, w, h, gray) -> {
                stream.setNonStrokingColor((float) gray);
                stream.addRect((float) x, (float) (pageHeight - top - h), (float) w, (float) h);
                stream.fill();
            }, page, corner, origin[0], origin[1], FormLayout.MARKER_SIZE);
        }
        stream.setNonStrokingColor(0f);
    }

    public static void qr(PDPageContentStream stream, PDImageXObject qr, float pageWidth, float pageHeight, float size)
            throws IOException {
        stream.drawImage(qr, pageWidth - QR_MARGIN - size, pageHeight - QR_MARGIN - size, size, size);
    }

    /** Клетка светло-серой рамкой ({@link FormLayout#CELL_GRAY}); координаты PDF, низ клетки — {@code bottom}. */
    public static void cell(PDPageContentStream stream, float x, float bottom, float width, float height) throws IOException {
        stream.setStrokingColor(FormLayout.CELL_GRAY);
        stream.setLineWidth(FormLayout.CELL_LINE_WIDTH);
        stream.addRect(x, bottom, width, height);
        stream.stroke();
        stream.setStrokingColor(0f);
    }

    /** Клетки поля и напечатанная запятая перед дробными клетками. */
    public static void cells(PDPageContentStream stream, float pageHeight, FieldBox field, PDFont commaFont)
            throws IOException {
        for (FieldBox.Cell c : field.cells()) {
            cell(stream, c.x(), pageHeight - c.y() - c.height(), c.width(), c.height());
        }
        if (field.fractionDigits() == 0 || field.integerCells() == 0) {
            return;
        }
        FieldBox.Cell lastInteger = field.cells().get(field.integerCells() - 1);
        FieldBox.Cell firstFraction = field.cells().get(field.integerCells());
        float gapLeft = lastInteger.x() + lastInteger.width();
        float size = 14;
        float x = gapLeft + (firstFraction.x() - gapLeft - commaFont.getStringWidth(",") / 1000 * size) / 2;
        float baseline = pageHeight - lastInteger.y() - lastInteger.height() + 1.5f;
        stream.setNonStrokingColor(0f);
        stream.beginText();
        stream.setFont(commaFont, size);
        stream.newLineAtOffset(x, baseline);
        stream.showText(",");
        stream.endText();
    }
}
