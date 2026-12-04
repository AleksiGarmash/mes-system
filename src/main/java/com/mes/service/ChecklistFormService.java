package com.mes.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.domain.PrintedForm;
import com.mes.domain.ProductionOrder;
import com.mes.ocr.form.FormLayout;
import com.mes.pdf.ChecklistPdfGenerator;
import com.mes.repository.PrintedFormRepository;
import com.mes.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Печать бланков и их разметка. Каждый напечатанный лист получает номер (он в QR-коде), разметка
 * сохраняется: фото читается по ней, даже если рецептуру или вёрстку бланка потом изменили (ADR 0011).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChecklistFormService {

    private final ChecklistPdfGenerator generator;
    private final PrintedFormRepository printedForms;
    private final ObjectMapper objectMapper;
    private final CurrentUser currentUser;

    @Transactional
    public byte[] print(ProductionOrder order) {
        UUID formId = UUID.randomUUID();
        ChecklistPdfGenerator.Printed printed = generator.render(order, formId);
        printedForms.save(PrintedForm.builder()
                .id(formId)
                .productionOrderId(order.getId())
                .pageCount(printed.layout().pageCount())
                .layout(toJson(printed.layout()))
                .printedBy(currentUser.username())
                .printedAt(Instant.now())
                .build());
        return printed.pdf();
    }

    /**
     * Разметка бланка задания: по номеру из QR-кода, а если QR не прочитан ({@code formId == null}) —
     * последнего напечатанного для задания. Пусто, если бланк не найден или напечатан для другого задания.
     */
    @Transactional(readOnly = true)
    public Optional<FormLayout> layout(UUID orderId, UUID formId) {
        Optional<PrintedForm> form = formId != null
                ? printedForms.findById(formId)
                : printedForms.findFirstByProductionOrderIdOrderByPrintedAtDesc(orderId);
        return form.filter(f -> f.getProductionOrderId().equals(orderId))
                .map(f -> fromJson(f.getLayout()));
    }

    private String toJson(FormLayout layout) {
        try {
            return objectMapper.writeValueAsString(layout);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Разметка бланка не сериализуется", e);
        }
    }

    private FormLayout fromJson(String json) {
        try {
            return objectMapper.readValue(json, FormLayout.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Сохранённая разметка бланка повреждена", e);
        }
    }
}
