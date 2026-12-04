package com.mes.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.domain.PrintedForm;
import com.mes.domain.ProductionOrder;
import com.mes.domain.Recipe;
import com.mes.domain.RecipeItem;
import com.mes.ocr.form.FieldKind;
import com.mes.ocr.form.FormLayout;
import com.mes.pdf.ChecklistPdfGenerator;
import com.mes.qr.QrCodeService;
import com.mes.repository.PrintedFormRepository;
import com.mes.security.CurrentUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChecklistFormServiceTest {

    @Mock private PrintedFormRepository printedForms;
    @Mock private CurrentUser currentUser;

    private ChecklistPdfGenerator generator;
    private ChecklistFormService service;

    private final ProductionOrder order = ProductionOrder.builder()
            .id(UUID.randomUUID()).orderNo("245").plannedQty(BigDecimal.valueOf(240))
            .recipe(Recipe.builder().id(UUID.randomUUID()).code("TF-01").name("Тестформ").version(2)
                    .items(List.of(item("Вода", "150", 1), item("Добавка", "2.45", 2))).build())
            .build();

    private static RecipeItem item(String name, String target, int seq) {
        return RecipeItem.builder().id(UUID.randomUUID()).materialId(UUID.randomUUID()).materialCode(name)
                .targetQty(new BigDecimal(target)).unit("кг").sequenceNo(seq)
                .tolerancePlus(BigDecimal.ONE).toleranceMinus(BigDecimal.ZERO).build();
    }

    @BeforeEach
    void setUp() {
        ObjectMapper json = new ObjectMapper();
        generator = spy(new ChecklistPdfGenerator(new QrCodeService(json)));
        service = new ChecklistFormService(generator, printedForms, json, currentUser);
    }

    private PrintedForm printAndCapture() {
        when(currentUser.username()).thenReturn("planner");
        service.print(order);
        ArgumentCaptor<PrintedForm> saved = ArgumentCaptor.forClass(PrintedForm.class);
        verify(printedForms).save(saved.capture());
        return saved.getValue();
    }

    @Test
    void print_registersTheFormUnderTheNumberPrintedInTheQrCode() {
        PrintedForm form = printAndCapture();

        verify(generator).render(order, form.getId());
        assertEquals(order.getId(), form.getProductionOrderId());
        assertEquals("planner", form.getPrintedBy());
        assertEquals(1, form.getPageCount());
    }

    /** Разметка читается из базы такой же, какой её построил генератор: клетки, дробные знаки, привязка к строкам. */
    @Test
    void savedLayout_isReadBackExactly() {
        PrintedForm form = printAndCapture();
        when(printedForms.findById(form.getId())).thenReturn(Optional.of(form));

        FormLayout read = service.layout(order.getId(), form.getId()).orElseThrow();

        FormLayout printed = generator.render(order, form.getId()).layout();
        assertEquals(printed, read);
        assertTrue(read.fields().stream().anyMatch(f -> f.kind() == FieldKind.WEIGHT && f.fractionDigits() == 2));
    }

    @Test
    void formOfAnotherOrder_isNotUsed() {
        PrintedForm form = printAndCapture();
        when(printedForms.findById(form.getId())).thenReturn(Optional.of(form));

        assertTrue(service.layout(UUID.randomUUID(), form.getId()).isEmpty());
    }

    @Test
    void withoutFormNumber_theLatestFormOfTheOrderIsUsed() {
        PrintedForm form = printAndCapture();
        when(printedForms.findFirstByProductionOrderIdOrderByPrintedAtDesc(order.getId())).thenReturn(Optional.of(form));

        assertTrue(service.layout(order.getId(), null).isPresent());
    }
}
