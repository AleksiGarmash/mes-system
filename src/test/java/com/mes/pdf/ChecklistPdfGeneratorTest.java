package com.mes.pdf;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.domain.ProductionOrder;
import com.mes.domain.Recipe;
import com.mes.domain.RecipeItem;
import com.mes.domain.RecipeStage;
import com.mes.ocr.form.FieldBox;
import com.mes.ocr.form.FieldKind;
import com.mes.ocr.form.FormLayout;
import com.mes.qr.OrderQrPayload;
import com.mes.qr.QrCodeService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChecklistPdfGeneratorTest {

    private final QrCodeService qrCodeService = new QrCodeService(new ObjectMapper());
    private final ChecklistPdfGenerator generator = new ChecklistPdfGenerator(qrCodeService);

    @Test
    void rasterizedPrintPreservesItsOwnFormId() {
        ProductionOrder order = order(List.of(item("Вода", "150", 1, null)), List.of());
        order.setId(UUID.fromString("6e6a4d89-4709-5549-5513-3401cd5132bc"));
        List<UUID> printIds = List.of(
                UUID.fromString("50ad813c-cbc2-47aa-7157-24a52018a4ef"),
                UUID.fromString("81fd5c88-44e9-6c72-fb8d-ece56be3a185"));
        PdfPageRasterizer rasterizer = new PdfPageRasterizer();

        for (UUID printId : printIds) {
            var printed = generator.render(order, printId);
            var firstPage = rasterizer.rasterize(printed.pdf()).getFirst();
            OrderQrPayload qr = qrCodeService.decode(firstPage, OrderQrPayload.class).orElseThrow();

            assertEquals(order.getId(), qr.orderId());
            assertEquals(printId, qr.formId());
        }
    }

    @Test
    void integerCells_areThePlanDigitsPlusOneSpare_atMostFive() {
        assertEquals(2, ChecklistPdfGenerator.integerCells(new BigDecimal("2.45")));
        assertEquals(3, ChecklistPdfGenerator.integerCells(new BigDecimal("90")));
        assertEquals(4, ChecklistPdfGenerator.integerCells(new BigDecimal("150.000")));
        assertEquals(5, ChecklistPdfGenerator.integerCells(new BigDecimal("1200")));
        assertEquals(5, ChecklistPdfGenerator.integerCells(new BigDecimal("25000")));
        assertEquals(2, ChecklistPdfGenerator.integerCells(new BigDecimal("0.85")));
    }

    @Test
    void fractionCells_followThePlan_twoForSmallDoses_oneOtherwise() {
        assertEquals(2, ChecklistPdfGenerator.fractionDigits(new BigDecimal("2.4")));
        assertEquals(1, ChecklistPdfGenerator.fractionDigits(new BigDecimal("150.000")));
        assertEquals(2, ChecklistPdfGenerator.fractionDigits(new BigDecimal("12.25")));
        assertEquals(3, ChecklistPdfGenerator.fractionDigits(new BigDecimal("0.125")));
        assertEquals(3, ChecklistPdfGenerator.fractionDigits(new BigDecimal("1.0005")));
    }

    /** Большая основа и малая добавка в одной таблице с колонками перемешивания — самый широкий случай. */
    @Test
    void widestCellsStillFitInTheFactColumn() {
        RecipeItem base = item("Основа", "1200", 1, "200");
        RecipeItem additive = item("Добавка", "2.45", 2, null);
        ProductionOrder order = ProductionOrder.builder().id(UUID.randomUUID()).orderNo("7")
                .plannedQty(BigDecimal.valueOf(1300))
                .recipe(Recipe.builder().id(UUID.randomUUID()).code("TF-02").name("Тестформ-2").version(1)
                        .items(List.of(base, additive)).build())
                .build();

        FormLayout layout = layout(order);
        List<FieldBox> weights = layout.fields().stream()
                .filter(f -> f.kind() == FieldKind.WEIGHT).toList();
        FieldBox lot = layout.fields().stream()
                .filter(f -> f.kind() == FieldKind.LOT).findFirst().orElseThrow();

        assertEquals(2, weights.size());
        // Колонка «Факт» (120 пт) стоит сразу перед «Партией сырья»; линия партии начинается в 4 пт от края
        // колонки, а поле партии — на 2 пт левее линии. Клетки — не ближе 8 пт к линиям таблицы.
        float factRight = lot.x() + 2 - 4;
        float factLeft = factRight - 120;
        for (FieldBox f : weights) {
            assertTrue(f.x() + f.width() <= factRight - 8 + 0.01, "клетки не ближе 8 пт к правой линии колонки");
            assertTrue(f.x() >= factLeft + 8 - 0.01, "клетки не ближе 8 пт к левой линии колонки");
            for (FieldBox.Cell c : f.cells()) {
                assertTrue(c.width() >= 10, "клетка не уже 10 пт: " + c.width());
                assertEquals(FormLayout.CELL_HEIGHT, c.height(), 1e-3);
            }
        }
    }

    @Test
    void blankIsLandscapeLikeThePlantChecklist() {
        FormLayout layout = layout(order(List.of(item("Вода", "150", 1, null)), List.of()));
        assertTrue(layout.pageWidth() > layout.pageHeight());
    }

    @Test
    void toleranceFootnoteDescribesTheRangeOfAllowedOverdosing() {
        RecipeItem a = item("А", "100", 1, null);
        RecipeItem b = item("Б", "50", 2, null);
        b.setTolerancePlus(new BigDecimal("2"));
        assertEquals("* – допускается отклонение дозировки в сторону увеличения максимум на 1–2 % от массы компонента",
                ChecklistPdfGenerator.toleranceNote(List.of(a, b)));
        b.setToleranceMinus(new BigDecimal("0.5"));
        assertTrue(ChecklistPdfGenerator.toleranceNote(List.of(a, b)).contains("в сторону уменьшения — до 0,5 %"));
    }

    /** Стадия, не влезающая в остаток первого листа, начинается на нём, а не оставляет лист пустым. */
    @Test
    void longStageStartsOnTheFirstPage() {
        RecipeStage stage = stage(1);
        List<RecipeItem> items = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            items.add(item("Компонент " + i, "100", i, null, stage));
        }
        FormLayout layout = layout(order(items, List.of(stage)));
        assertEquals(0, page(layout, items.get(0).getId()));
        assertTrue(layout.pageCount() > 1);
    }

    /** Таблица стадии не начинается внизу листа одной строкой: первые три строки — на одном листе. */
    @Test
    void stageTableStartsWithAtLeastThreeRowsOnAPage() {
        for (int before = 1; before <= 12; before++) {
            RecipeStage first = stage(1);
            RecipeStage second = stage(2);
            List<RecipeItem> items = new ArrayList<>();
            for (int i = 1; i <= before; i++) {
                items.add(item("Компонент " + i, "100", i, null, first));
            }
            List<RecipeItem> next = new ArrayList<>();
            for (int i = 1; i <= 4; i++) {
                next.add(item("Добавка " + i, "50", before + i, null, second));
            }
            items.addAll(next);
            FormLayout layout = layout(order(items, List.of(first, second)));
            int start = page(layout, next.get(0).getId());
            assertEquals(start, page(layout, next.get(2).getId()), "после " + before + " строк первой стадии");
        }
    }

    private FormLayout layout(ProductionOrder order) {
        return generator.render(order, UUID.randomUUID()).layout();
    }

    private static RecipeStage stage(int no) {
        return RecipeStage.builder().id(UUID.randomUUID()).stageNo(no).name("Стадия " + no)
                .plannedQty(new BigDecimal("900")).build();
    }

    private static RecipeItem item(String name, String target, int seq, String mixSpeed, RecipeStage stage) {
        RecipeItem item = item(name, target, seq, mixSpeed);
        item.setStage(stage);
        return item;
    }

    private static int page(FormLayout layout, UUID itemId) {
        return layout.fields().stream().filter(f -> f.targetId().equals(itemId) && f.kind() == FieldKind.WEIGHT)
                .findFirst().orElseThrow().page();
    }

    private static ProductionOrder order(List<RecipeItem> items, List<RecipeStage> stages) {
        return ProductionOrder.builder().id(UUID.randomUUID()).orderNo("8").plannedQty(BigDecimal.valueOf(900))
                .recipe(Recipe.builder().id(UUID.randomUUID()).code("TF-03").name("Тестформ-3").version(1)
                        .requireRawMaterialLot(false).items(items).stages(stages).build())
                .build();
    }

    private static RecipeItem item(String name, String target, int seq, String mixSpeed) {
        return RecipeItem.builder().id(UUID.randomUUID()).materialId(UUID.randomUUID()).materialCode(name)
                .targetQty(new BigDecimal(target)).unit("кг").sequenceNo(seq).mixSpeedNorm(mixSpeed)
                .tolerancePlus(BigDecimal.ONE).toleranceMinus(BigDecimal.ZERO).build();
    }
}
