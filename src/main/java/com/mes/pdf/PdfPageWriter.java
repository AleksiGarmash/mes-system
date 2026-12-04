package com.mes.pdf;

import com.mes.ocr.form.FieldBox;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Помощник построчного вывода в PDF: переносит содержимое на новую страницу, когда место
 * заканчивается (рецептуры с несколькими стадиями не помещаются на одну страницу), и
 * использует встроенный шрифт DejaVu — стандартные шрифты PDF (Helvetica) не содержат кириллицы.
 */
final class PdfPageWriter implements AutoCloseable {

    static final float MARGIN = 40f;
    /** Ниже не печатаем: там угловые метки (до 34 пт от края). */
    static final float BOTTOM = 48f;
    /** Альбомный A4 — как у заводского чек-листа. */
    static final PDRectangle A4_LANDSCAPE = new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth());

    private final PDDocument document;
    private final PDRectangle pageSize;
    private final PDFont regular;
    private final PDFont bold;

    private PDPageContentStream stream;
    private PDPage page;
    private int pageIndex = -1;
    private float y;
    private String runningTitle;

    PdfPageWriter(PDDocument document) throws IOException {
        this(document, PDRectangle.A4);
    }

    PdfPageWriter(PDDocument document, PDRectangle pageSize) throws IOException {
        this.document = document;
        this.pageSize = pageSize;
        this.regular = loadFont(document, "fonts/DejaVuSans.ttf");
        this.bold = loadFont(document, "fonts/DejaVuSans-Bold.ttf");
        newPage();
    }

    private static PDFont loadFont(PDDocument document, String path) throws IOException {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return PDType0Font.load(document, in);
        }
    }

    float width() {
        return page.getMediaBox().getWidth();
    }

    float y() {
        return y;
    }

    float height() {
        return page.getMediaBox().getHeight();
    }

    /** Номер страницы с нуля — для разметки полей. */
    int pageIndex() {
        return pageIndex;
    }

    void skip(float points) {
        y -= points;
    }

    void newPage() throws IOException {
        if (stream != null) {
            stream.close();
        }
        page = new PDPage(pageSize);
        document.addPage(page);
        pageIndex++;
        stream = new PDPageContentStream(document, page);
        y = page.getMediaBox().getHeight() - MARGIN;
        FormOverlay.markers(stream, width(), height(), pageIndex);
        if (runningTitle != null && pageIndex > 0) {
            stream.setNonStrokingColor(0.35f);
            text(MARGIN, runningTitle + ", лист " + (pageIndex + 1), 8, false, width() - 2 * MARGIN);
            stream.setNonStrokingColor(0f);
            y -= 16;
        }
    }

    /** Строка вверху следующих листов: если листы разъединятся, видно, чьи они. */
    void setRunningTitle(String title) {
        this.runningTitle = title;
    }

    /** Новая страница, если до низа меньше {@code needed} пт; {@code true}, если начата. */
    boolean ensureSpace(float needed) throws IOException {
        if (y - needed < BOTTOM) {
            newPage();
            return true;
        }
        return false;
    }

    void setY(float y) {
        this.y = y;
    }

    void drawImageTopRight(PDImageXObject image, float size) throws IOException {
        FormOverlay.qr(stream, image, width(), height(), size);
    }

    /** Текст в текущей строке по горизонтали {@code x}; вертикальная позиция не меняется. */
    void text(float x, String text, float size, boolean useBold, float maxWidth) throws IOException {
        PDFont font = useBold ? bold : regular;
        String safe = fit(sanitize(text), font, size, maxWidth);
        stream.beginText();
        stream.setFont(font, size);
        stream.newLineAtOffset(x, y);
        stream.showText(safe);
        stream.endText();
    }

    /** Текст на заданной базовой линии; текущая строка не меняется. {@code gray}: 0 — чёрный. */
    void textAt(float x, float baseline, String text, float size, boolean useBold, float gray) throws IOException {
        stream.setNonStrokingColor(gray);
        stream.beginText();
        stream.setFont(useBold ? bold : regular, size);
        stream.newLineAtOffset(x, baseline);
        stream.showText(sanitize(text));
        stream.endText();
        stream.setNonStrokingColor(0f);
    }

    float textWidth(String text, float size, boolean useBold) throws IOException {
        return width(sanitize(text), useBold ? bold : regular, size);
    }

    void textFit(float x, float baseline, String text, float size, boolean useBold, float maxWidth) throws IOException {
        textAt(x, baseline, fit(sanitize(text), useBold ? bold : regular, size, maxWidth), size, useBold, 0f);
    }

    /** Перенос по словам в {@code maxLines} строк; не поместилось — многоточие. */
    List<String> wrap(String text, float size, boolean useBold, float maxWidth, int maxLines) throws IOException {
        PDFont font = useBold ? bold : regular;
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        String[] words = sanitize(text).trim().split(" +");
        for (int i = 0; i < words.length; i++) {
            String candidate = current.isEmpty() ? words[i] : current + " " + words[i];
            if (width(candidate, font, size) <= maxWidth || current.isEmpty()) {
                current.setLength(0);
                current.append(candidate);
                continue;
            }
            if (lines.size() == maxLines - 1) {
                String rest = current + " " + String.join(" ", java.util.Arrays.copyOfRange(words, i, words.length));
                lines.add(fit(rest, font, size, maxWidth));
                return lines;
            }
            lines.add(fit(current.toString(), font, size, maxWidth));
            current.setLength(0);
            current.append(words[i]);
        }
        if (!current.isEmpty()) {
            lines.add(fit(current.toString(), font, size, maxWidth));
        }
        return lines;
    }

    /** Строки по центру ячейки по вертикали; по горизонтали — по центру или от левого края. */
    void cellText(float x, float top, float width, float height, List<String> lines, float size, boolean useBold,
                  boolean centered) throws IOException {
        float leading = size + 1.5f;
        float block = lines.size() * leading - 1.5f;
        float baseline = top - (height - block) / 2 - size * 0.78f;
        for (String line : lines) {
            float lineX = centered ? x + (width - textWidth(line, size, useBold)) / 2 : x + 4;
            textAt(lineX, baseline, line, size, useBold, 0f);
            baseline -= leading;
        }
    }

    void box(float x, float top, float width, float height) throws IOException {
        stream.setStrokingColor(0f);
        stream.setLineWidth(0.6f);
        stream.addRect(x, top - height, width, height);
        stream.stroke();
    }

    void hline(float x1, float x2, float yPos, float lineWidth) throws IOException {
        stream.setLineWidth(lineWidth);
        stream.moveTo(x1, yPos);
        stream.lineTo(x2, yPos);
        stream.stroke();
    }

    /** Клетки поля с запятой — так же, как на листе по шаблону ({@link FormOverlay}). */
    void fieldCells(FieldBox field) throws IOException {
        FormOverlay.cells(stream, height(), field, bold);
    }

    /** Опускает текущую строку ниже {@code offset} пт от верха (под QR-код). */
    void keepBelow(float offset) {
        y = Math.min(y, height() - offset);
    }

    /** Строка текста от левого поля с переходом на следующую строку. */
    void line(String text, float size, boolean useBold) throws IOException {
        ensureSpace(size + 10);
        text(MARGIN, text, size, useBold, width() - 2 * MARGIN);
        y -= size + 8;
    }

    /** Приглушённый серый текст (нормы, примечания) под основной строкой. */
    void note(float x, String text, float size, float maxWidth) throws IOException {
        stream.setNonStrokingColor(0.35f);
        text(x, text, size, false, maxWidth);
        stream.setNonStrokingColor(0f);
    }

    void rule(float lineWidth) throws IOException {
        stream.setLineWidth(lineWidth);
        stream.moveTo(MARGIN, y);
        stream.lineTo(width() - MARGIN, y);
        stream.stroke();
    }

    void underline(float x, float yPos, float length) throws IOException {
        stream.setLineWidth(0.5f);
        stream.moveTo(x, yPos);
        stream.lineTo(x + length, yPos);
        stream.stroke();
    }

    private static String sanitize(String text) {
        return text == null ? "" : text.replaceAll("[\\r\\n\\t]+", " ");
    }

    /** Обрезает текст многоточием, если он не помещается в {@code maxWidth}. */
    private static String fit(String text, PDFont font, float size, float maxWidth) throws IOException {
        if (maxWidth <= 0 || width(text, font, size) <= maxWidth) {
            return text;
        }
        String ellipsis = "…";
        String cut = text;
        while (!cut.isEmpty() && width(cut + ellipsis, font, size) > maxWidth) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + ellipsis;
    }

    private static float width(String text, PDFont font, float size) throws IOException {
        return font.getStringWidth(text) / 1000f * size;
    }

    @Override
    public void close() throws IOException {
        if (stream != null) {
            stream.close();
            stream = null;
        }
    }
}
