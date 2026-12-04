package com.mes.pdf;

import com.mes.domain.ProductionOrder;
import com.mes.domain.Recipe;
import com.mes.domain.RecipeControlPoint;
import com.mes.domain.RecipeItem;
import com.mes.domain.RecipeStage;
import com.mes.ocr.form.FieldBox;
import com.mes.ocr.form.FieldKind;
import com.mes.ocr.form.FormLayout;
import com.mes.qr.OrderQrPayload;
import com.mes.qr.QrCodeService;
import lombok.RequiredArgsConstructor;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.stereotype.Component;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Печатный чек-лист процесса производства по образцу заводского бланка (ADR 0009),
 * плюс QR-код задания, угловые метки и клетки под вес (ADR 0008).
 */
@Component
@RequiredArgsConstructor
public class ChecklistPdfGenerator {

    private static final float QR_SIZE = 90f;
    /** Клетки 19 пт и по 7,5 пт до линий таблицы — линии не попадают в вырезку клетки. */
    private static final float ROW_HEIGHT = 34f;
    private static final float HEADER_TOP_ROW = 24f;
    private static final float HEADER_SUB_ROW = 13f;
    /** Больше запаса, с которым вырезается клетка, — линии колонки не попадают в вырезку. */
    private static final float FACT_PADDING = 8f;
    private static final float LOT_LINE_LIFT = 7f;

    /** Больше пяти клеток до запятой (99 999 кг) бланку не нужно. */
    static final int MAX_INTEGER_CELLS = 5;

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final QrCodeService qrCodeService;

    /** Бланк к печати и его разметка: где на каких листах поля. Разметку сохраняет сервис печати. */
    public record Printed(byte[] pdf, FormLayout layout) {
    }

    private enum Col { NO, NAME, PERCENT, NORM, FACT, LOT, RPM_NORM, RPM_FACT, MIN_NORM, MIN_FACT, NOTE, MARKS }

    /** {@code group} — общий заголовок над несколькими колонками («Содержание» над «%» и «кг*»). */
    private record Column(Col kind, String title, String group, float x, float width) {
        float right() {
            return x + width;
        }
    }

    /** {@code formId} печатается в QR-коде: по нему при чтении находится сохранённая разметка этого листа. */
    public Printed render(ProductionOrder order, UUID formId) {
        Recipe recipe = order.getRecipe();
        List<FieldBox> fields = new ArrayList<>();
        OrderQrPayload payload = new OrderQrPayload(
                order.getId(), order.getOrderNo(), recipe.getCode(), recipe.getVersion(), formId);
        BufferedImage qrImage = qrCodeService.generate(payload);

        boolean showLot = !Boolean.FALSE.equals(recipe.getRequireRawMaterialLot());
        boolean showMix = recipe.getItems().stream()
                .anyMatch(i -> i.getMixSpeedNorm() != null || i.getMixMinutesNorm() != null);

        try (PDDocument document = new PDDocument();
             PdfPageWriter w = new PdfPageWriter(document, PdfPageWriter.A4_LANDSCAPE)) {

            PDImageXObject qr = LosslessFactory.createFromImage(document, qrImage);
            w.drawImageTopRight(qr, QR_SIZE);
            w.setRunningTitle("Чек-лист процесса производства — задание №" + order.getOrderNo()
                    + ", " + recipe.getCode() + " «" + recipe.getName() + "»");
            writeHeader(w, order);
            writeFillingSample(w);

            List<Column> columns = columns(w, showLot, showMix);
            List<RecipeItem> items = recipe.getItems().stream()
                    .sorted(Comparator.comparing(RecipeItem::getSequenceNo,
                            Comparator.nullsLast(Comparator.naturalOrder())))
                    .toList();

            if (recipe.getStages().isEmpty()) {
                writeTable(w, columns, items, null, fields);
                writeToleranceNote(w, items);
            } else {
                for (RecipeStage stage : recipe.getStages()) {
                    List<RecipeItem> stageItems = items.stream()
                            .filter(i -> i.getStage() != null && stage.getStageNo().equals(i.getStage().getStageNo()))
                            .toList();
                    // Стадия начинается на текущем листе, если влезают заголовок и хотя бы три строки.
                    w.ensureSpace(20 + HEADER_TOP_ROW + HEADER_SUB_ROW + Math.min(3, stageItems.size()) * ROW_HEIGHT);
                    w.skip(14);
                    w.text(PdfPageWriter.MARGIN, "Стадия " + stage.getStageNo() + " – " + stage.getName()
                            + (stage.getPlannedQty() != null ? ", " + plain(stage.getPlannedQty()) + " кг" : ""), 11, true, 0);
                    w.skip(6);
                    writeTable(w, columns, stageItems, stage.getPlannedQty(), fields);
                    writeToleranceNote(w, stageItems);
                    writeControl(w, "!!! КОНТРОЛЬ:", controlPoints(recipe, stage.getStageNo()));
                }
            }
            writeControl(w, "!!! КОНТРОЛЬ ГОТОВОГО ПРОДУКТА «" + recipe.getName() + "»:", controlPoints(recipe, null));
            writeDeviationNotes(w);

            float pageWidth = w.width();
            float pageHeight = w.height();
            int pageCount = w.pageIndex() + 1;
            w.close();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return new Printed(out.toByteArray(), new FormLayout(pageWidth, pageHeight, pageCount, List.copyOf(fields)));
        } catch (IOException e) {
            throw new RuntimeException("Не удалось сформировать PDF чек-листа", e);
        }
    }

    private void writeHeader(PdfPageWriter w, ProductionOrder order) throws IOException {
        Recipe recipe = order.getRecipe();
        float left = PdfPageWriter.MARGIN;
        float right = w.width() - PdfPageWriter.MARGIN - QR_SIZE - 10;
        float top = w.y();
        float mid = left + (right - left) * 0.55f;
        w.box(left, top, right - left, QR_SIZE);

        float leftWidth = mid - left - 16, rightWidth = right - mid - 6;

        float line = top - 22;
        w.textAt(left + 6, line, "Чек-лист процесса производства", 12, true, 0f);
        float x = label(w, mid, line, "Партия №: ");
        w.underline(x, line - 2, 70);
        x = label(w, x + 84, line, "Объем партии: ");
        w.textFit(x, line, plain(order.getPlannedQty()) + " кг", 10, false, right - 6 - x);
        line -= 24;
        x = label(w, left + 6, line, "Наименование продукции: ");
        w.textFit(x, line, recipe.getName(), 10, false, left + 6 + leftWidth - x);
        x = label(w, mid, line, "Дата ");
        w.textFit(x, line, "«____» ______________ 20___ г.", 10, false, rightWidth);
        line -= 24;
        x = label(w, left + 6, line, "Рецептура № (ТИ/КО): ");
        w.textFit(x, line, recipe.getCode() + ", версия " + recipe.getVersion(), 10, false, left + 6 + leftWidth - x);
        String task = "№" + order.getOrderNo() + (order.getPlannedDate() != null
                ? ", план на " + DATE.format(order.getPlannedDate().atZone(ZoneOffset.UTC)) : "");
        x = label(w, mid, line, "Задание ");
        w.textFit(x, line, task, 10, false, right - 6 - x);

        float rowTop = top - QR_SIZE - 8;
        float fullRight = w.width() - PdfPageWriter.MARGIN;
        w.box(left, rowTop, fullRight - left, 26);
        line = rowTop - 17;
        x = label(w, left + 6, line, "Приготовление продукции:   Время начала ");
        w.underline(x, line - 2, 80);
        x = label(w, x + 96, line, "Время окончания ");
        w.underline(x, line - 2, 80);
        x = label(w, x + 96, line, "Ф.И.О. оператора: ");
        w.underline(x, line - 2, fullRight - 8 - x);
        w.setY(rowTop - 26);
    }

    /** Подпись жирным; возвращает, где она кончилась. */
    private static float label(PdfPageWriter w, float x, float baseline, String text) throws IOException {
        w.textAt(x, baseline, text, 10, true, 0f);
        return x + w.textWidth(text, 10, true);
    }

    private static void writeFillingSample(PdfPageWriter w) throws IOException {
        w.skip(22);
        String text = "Фактический вес пишите по одной цифре в клетку, целую часть — вплотную к запятой. Образец:";
        w.text(PdfPageWriter.MARGIN, text, 9, false, 0);
        float left = PdfPageWriter.MARGIN + w.textWidth(text, 9, false) + 8;
        float bottom = w.y() - 5;
        CellGrid grid = CellGrid.of(4, 1, left, 5 * FormLayout.CELL_WIDTH + 3 * FormLayout.CELL_GAP + FormLayout.COMMA_GAP);
        FieldBox sample = cells(w, null, grid, 4, 1, bottom);
        w.fieldCells(sample);
        String[] digits = {"", "1", "5", "0", "8"};
        for (int i = 0; i < digits.length; i++) {
            FieldBox.Cell c = sample.cells().get(i);
            if (!digits[i].isEmpty()) {
                float x = c.x() + (c.width() - w.textWidth(digits[i], 13, false)) / 2;
                w.textAt(x, bottom + 4, digits[i], 13, false, 0.3f);
            }
        }
        w.skip(12);
    }

    /** Наименование и примечания делят остаток ширины; хватает места — добавляется колонка «Отметки». */
    private static List<Column> columns(PdfPageWriter w, boolean showLot, boolean showMix) {
        record Spec(Col kind, String title, String group, float width) {
        }
        List<Spec> fixed = new ArrayList<>();
        fixed.add(new Spec(Col.NO, "№", null, 20));
        fixed.add(new Spec(Col.NAME, "Наименование компонентов", null, 0));
        fixed.add(new Spec(Col.PERCENT, "%", "Содержание", 40));
        fixed.add(new Spec(Col.NORM, "кг*", "Содержание", 50));
        fixed.add(new Spec(Col.FACT, "Факт, кг", null, 120));
        if (showLot) {
            fixed.add(new Spec(Col.LOT, "Партия сырья", null, 84));
        }
        if (showMix) {
            fixed.add(new Spec(Col.RPM_NORM, "норма", "Обороты вала, об/мин", 62));
            fixed.add(new Spec(Col.RPM_FACT, "факт", "Обороты вала, об/мин", 46));
            fixed.add(new Spec(Col.MIN_NORM, "норма", "Длительность перемеш., мин", 44));
            fixed.add(new Spec(Col.MIN_FACT, "факт", "Длительность перемеш., мин", 40));
        }
        float total = w.width() - 2 * PdfPageWriter.MARGIN;
        float rest = total - (float) fixed.stream().mapToDouble(Spec::width).sum();
        float marks = rest >= 140 + 100 + 70 ? 70 : 0;
        float name = Math.min(170, Math.max(120, (rest - marks) * 0.55f));
        float note = rest - marks - name;

        List<Column> columns = new ArrayList<>();
        float x = PdfPageWriter.MARGIN;
        for (Spec spec : fixed) {
            float width = spec.kind() == Col.NAME ? name : spec.width();
            columns.add(new Column(spec.kind(), spec.title(), spec.group(), x, width));
            x += width;
        }
        columns.add(new Column(Col.NOTE, "Примечания", null, x, note));
        x += note;
        if (marks > 0) {
            columns.add(new Column(Col.MARKS, "Отметки", null, x, marks));
        }
        return columns;
    }

    private void writeTable(PdfPageWriter w, List<Column> columns, List<RecipeItem> items, BigDecimal stageQty,
                            List<FieldBox> fields) throws IOException {
        int maxInteger = 1, maxFraction = 1;
        BigDecimal total = BigDecimal.ZERO;
        for (RecipeItem item : items) {
            maxInteger = Math.max(maxInteger, integerCells(item.getTargetQty()));
            maxFraction = Math.max(maxFraction, fractionDigits(item.getTargetQty()));
            total = total.add(item.getTargetQty() != null ? item.getTargetQty() : BigDecimal.ZERO);
        }
        BigDecimal base = stageQty != null && stageQty.signum() > 0 ? stageQty : total;
        Column fact = column(columns, Col.FACT);
        CellGrid grid = CellGrid.of(maxInteger, maxFraction, fact.x() + FACT_PADDING, fact.width() - 2 * FACT_PADDING);

        writeTableHeader(w, columns);
        int number = 0;
        for (RecipeItem item : items) {
            if (w.ensureSpace(ROW_HEIGHT)) {
                writeTableHeader(w, columns);
            }
            number++;
            float top = w.y();
            float bottom = top - ROW_HEIGHT;
            for (Column c : columns) {
                w.box(c.x(), top, c.width(), ROW_HEIGHT);
            }
            boolean stageResult = item.getSourceStageNo() != null;
            String name = (item.getMaterialCode() != null ? item.getMaterialCode() : String.valueOf(item.getMaterialId()))
                    + (stageResult ? " (продукт стадии " + item.getSourceStageNo() + ")" : "");
            for (Column c : columns) {
                switch (c.kind()) {
                    case NO -> centered(w, c, top, String.valueOf(number), 9);
                    case NAME -> w.cellText(c.x(), top, c.width(), ROW_HEIGHT,
                            w.wrap(name, 9.5f, stageResult, c.width() - 8, 2), 9.5f, stageResult, false);
                    case PERCENT -> centered(w, c, top, percent(item.getTargetQty(), base), 9);
                    case NORM -> centered(w, c, top, plain(item.getTargetQty())
                            + (item.getUnit() != null && !"кг".equals(item.getUnit()) ? " " + item.getUnit() : ""), 9.5f);
                    case FACT -> fields.add(writeWeightCells(w, item, grid, bottom));
                    case LOT -> {
                        float lineY = bottom + LOT_LINE_LIFT;
                        w.underline(c.x() + 4, lineY, c.width() - 8);
                        if (!stageResult) {
                            fields.add(lotZone(w, item, c.x() + 4, lineY, c.width() - 8));
                        }
                    }
                    case RPM_NORM -> centered(w, c, top, item.getMixSpeedNorm() != null ? item.getMixSpeedNorm() : "–", 8.5f);
                    case MIN_NORM -> centered(w, c, top,
                            item.getMixMinutesNorm() != null ? String.valueOf(item.getMixMinutesNorm()) : "–", 9);
                    case NOTE -> {
                        if (item.getNote() != null) {
                            w.cellText(c.x(), top, c.width(), ROW_HEIGHT, w.wrap(item.getNote(), 8, false, c.width() - 8, 3),
                                    8, false, false);
                        }
                    }
                    default -> {
                        // факт оборотов и времени, отметки — пустые ячейки под запись
                    }
                }
            }
            w.setY(bottom);
        }
    }

    private static void centered(PdfPageWriter w, Column c, float top, String text, float size) throws IOException {
        w.cellText(c.x(), top, c.width(), ROW_HEIGHT, w.wrap(text, size, false, c.width() - 6, 2), size, false, true);
    }

    private void writeTableHeader(PdfPageWriter w, List<Column> columns) throws IOException {
        float top = w.y();
        float height = HEADER_TOP_ROW + HEADER_SUB_ROW;
        int i = 0;
        while (i < columns.size()) {
            Column c = columns.get(i);
            if (c.group() == null) {
                w.box(c.x(), top, c.width(), height);
                w.cellText(c.x(), top, c.width(), height, w.wrap(c.title(), 8, true, c.width() - 6, 3), 8, true, true);
                i++;
                continue;
            }
            int j = i;
            while (j < columns.size() && Objects.equals(columns.get(j).group(), c.group())) {
                Column sub = columns.get(j);
                w.box(sub.x(), top - HEADER_TOP_ROW, sub.width(), HEADER_SUB_ROW);
                w.cellText(sub.x(), top - HEADER_TOP_ROW, sub.width(), HEADER_SUB_ROW, List.of(sub.title()), 8, true, true);
                j++;
            }
            float width = columns.get(j - 1).right() - c.x();
            w.box(c.x(), top, width, HEADER_TOP_ROW);
            w.cellText(c.x(), top, width, HEADER_TOP_ROW, w.wrap(c.group(), 8, true, width - 6, 2), 8, true, true);
            i = j;
        }
        w.setY(top - height);
    }

    private static Column column(List<Column> columns, Col kind) {
        return columns.stream().filter(c -> c.kind() == kind).findFirst().orElseThrow();
    }

    /** Где пишут номер партии: от 20 пт над линией до 5 пт под ней; координаты — от верха листа. */
    private static FieldBox lotZone(PdfPageWriter w, RecipeItem item, float x, float lineY, float lineLength) {
        float top = w.height() - (lineY + FormLayout.FIELD_LINE_OFFSET);
        return new FieldBox(w.pageIndex(), item.getId(), FieldKind.LOT, x - 2, top, lineLength + 4, FormLayout.FIELD_HEIGHT);
    }

    private static FieldBox writeWeightCells(PdfPageWriter w, RecipeItem item, CellGrid grid, float rowBottom)
            throws IOException {
        float bottom = rowBottom + (ROW_HEIGHT - FormLayout.CELL_HEIGHT) / 2;
        FieldBox field = cells(w, item.getId(), grid, integerCells(item.getTargetQty()),
                fractionDigits(item.getTargetQty()), bottom);
        w.fieldCells(field);
        return field;
    }

    /** Клетки числа по сетке таблицы; {@code bottom} — низ клеток в координатах PDF. */
    private static FieldBox cells(PdfPageWriter w, UUID targetId, CellGrid grid, int integer, int fraction, float bottom) {
        float top = w.height() - (bottom + FormLayout.CELL_HEIGHT);
        List<FieldBox.Cell> cells = new ArrayList<>();
        for (int i = 0; i < integer; i++) {
            cells.add(new FieldBox.Cell(grid.integerCellX(i, integer), top, grid.cellWidth(), FormLayout.CELL_HEIGHT));
        }
        for (int i = 0; i < fraction; i++) {
            cells.add(new FieldBox.Cell(grid.fractionCellX(i), top, grid.cellWidth(), FormLayout.CELL_HEIGHT));
        }
        return FieldBox.ofCells(w.pageIndex(), targetId, FieldKind.WEIGHT, cells, fraction);
    }

    /** Сноска к «кг*» о допуске дозировки — из допусков строк рецептуры (ADR 0004). */
    private static void writeToleranceNote(PdfPageWriter w, List<RecipeItem> items) throws IOException {
        String note = toleranceNote(items);
        if (note == null) {
            return;
        }
        w.ensureSpace(14);
        w.skip(11);
        w.text(PdfPageWriter.MARGIN, note, 8, false, w.width() - 2 * PdfPageWriter.MARGIN);
    }

    static String toleranceNote(List<RecipeItem> items) {
        BigDecimal plusMin = null, plusMax = null, minusMax = BigDecimal.ZERO;
        for (RecipeItem item : items) {
            BigDecimal plus = item.getTolerancePlus();
            if (plus != null && plus.signum() > 0) {
                plusMin = plusMin == null || plus.compareTo(plusMin) < 0 ? plus : plusMin;
                plusMax = plusMax == null || plus.compareTo(plusMax) > 0 ? plus : plusMax;
            }
            BigDecimal minus = item.getToleranceMinus();
            if (minus != null && minus.compareTo(minusMax) > 0) {
                minusMax = minus;
            }
        }
        if (plusMax == null && minusMax.signum() == 0) {
            return null;
        }
        StringBuilder sb = new StringBuilder("* – допускается отклонение дозировки");
        if (plusMax != null) {
            sb.append(" в сторону увеличения максимум на ")
                    .append(plusMin.compareTo(plusMax) == 0 ? plain(plusMax) : plain(plusMin) + "–" + plain(plusMax))
                    .append(" %");
        }
        if (minusMax.signum() > 0) {
            sb.append(plusMax != null ? ", в сторону уменьшения — до " : " в сторону уменьшения до ")
                    .append(plain(minusMax)).append(" %");
        }
        return sb.append(" от массы компонента").toString();
    }

    private static List<RecipeControlPoint> controlPoints(Recipe recipe, Integer stageNo) {
        return recipe.getControlPoints().stream()
                .filter(p -> stageNo == null ? p.getStageNo() == null : stageNo.equals(p.getStageNo()))
                .sorted(Comparator.comparing(RecipeControlPoint::getSequenceNo,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    /** По колонке на параметр: название с нормой и пустая ячейка под замер; по четыре в строке. */
    private static void writeControl(PdfPageWriter w, String title, List<RecipeControlPoint> points) throws IOException {
        if (points.isEmpty()) {
            return;
        }
        float left = PdfPageWriter.MARGIN;
        float labelWidth = 210;
        float right = w.width() - PdfPageWriter.MARGIN;
        float headerHeight = 24, valueHeight = 24;
        w.skip(8);
        for (int from = 0; from < points.size(); from += 4) {
            List<RecipeControlPoint> row = points.subList(from, Math.min(points.size(), from + 4));
            w.ensureSpace(headerHeight + valueHeight);
            float top = w.y();
            w.box(left, top, labelWidth, headerHeight + valueHeight);
            if (from == 0) {
                w.cellText(left, top, labelWidth, headerHeight + valueHeight,
                        w.wrap(title, 9, true, labelWidth - 8, 3), 9, true, false);
            }
            float width = (right - left - labelWidth) / row.size();
            float x = left + labelWidth;
            for (RecipeControlPoint p : row) {
                w.box(x, top, width, headerHeight);
                w.box(x, top - headerHeight, width, valueHeight);
                String label = p.getParameterName() + (p.getUnit() != null ? ", " + p.getUnit() : "") + " (" + range(p) + ")";
                w.cellText(x, top, width, headerHeight, w.wrap(label, 8.5f, false, width - 8, 2), 8.5f, false, false);
                x += width;
            }
            w.setY(top - headerHeight - valueHeight);
        }
    }

    private static void writeDeviationNotes(PdfPageWriter w) throws IOException {
        w.ensureSpace(90);
        w.skip(22);
        w.text(PdfPageWriter.MARGIN, "Отметки по ведению процесса (отклонения):", 10, true, 0);
        for (int i = 0; i < 3; i++) {
            w.skip(20);
            w.hline(PdfPageWriter.MARGIN, w.width() - PdfPageWriter.MARGIN, w.y(), 0.5f);
        }
    }

    /** Цифр в целой части нормы плюс одна запасная — чтобы было куда записать перевес. */
    public static int integerCells(BigDecimal target) {
        if (target == null) {
            return 3;
        }
        int digits = target.abs().setScale(0, RoundingMode.FLOOR).toPlainString().length();
        return Math.min(MAX_INTEGER_CELLS, digits + 1);
    }

    /** Знаков как в норме, но не меньше двух для доз до 10 кг (там заметна ошибка в 0,1 кг) и одного для остальных. */
    public static int fractionDigits(BigDecimal target) {
        if (target == null) {
            return 1;
        }
        int scale = Math.max(0, target.stripTrailingZeros().scale());
        int minimum = target.compareTo(BigDecimal.TEN) < 0 ? 2 : 1;
        return Math.min(3, Math.max(minimum, scale));
    }

    /** Запятая во всех строках таблицы на одной вертикали; если клеток много, они сужаются. */
    private record CellGrid(float commaLeft, float cellWidth) {

        static CellGrid of(int maxInteger, int maxFraction, float left, float available) {
            int gaps = (maxInteger - 1) + Math.max(0, maxFraction - 1);
            float fixed = gaps * FormLayout.CELL_GAP + FormLayout.COMMA_GAP;
            float width = Math.min(FormLayout.CELL_WIDTH, (available - fixed) / (maxInteger + maxFraction));
            float used = (maxInteger + maxFraction) * width + fixed;
            float start = left + (available - used) / 2;
            return new CellGrid(start + maxInteger * width + (maxInteger - 1) * FormLayout.CELL_GAP, width);
        }

        /** Клетки целой части прижаты к запятой. */
        float integerCellX(int index, int count) {
            return commaLeft - (count - index) * cellWidth - (count - 1 - index) * FormLayout.CELL_GAP;
        }

        float fractionCellX(int index) {
            return commaLeft + FormLayout.COMMA_GAP + index * (cellWidth + FormLayout.CELL_GAP);
        }
    }

    private static String percent(BigDecimal qty, BigDecimal base) {
        if (qty == null || base == null || base.signum() == 0) {
            return "";
        }
        return plain(qty.multiply(BigDecimal.valueOf(100)).divide(base, 2, RoundingMode.HALF_UP));
    }

    private static String range(RecipeControlPoint p) {
        if (p.getMinValue() != null && p.getMaxValue() != null) {
            return plain(p.getMinValue()) + " – " + plain(p.getMaxValue());
        } else if (p.getMinValue() != null) {
            return "не менее " + plain(p.getMinValue());
        } else if (p.getMaxValue() != null) {
            return "не более " + plain(p.getMaxValue());
        }
        return "—";
    }

    /** С запятой, как пишет оператор: 2,45, а не 2.45. */
    private static String plain(BigDecimal value) {
        return value == null ? "—" : value.stripTrailingZeros().toPlainString().replace('.', ',');
    }
}
