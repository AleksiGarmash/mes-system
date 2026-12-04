package com.mes.repository;

import com.mes.domain.PrintedForm;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PrintedFormRepository extends JpaRepository<PrintedForm, UUID> {

    Optional<PrintedForm> findFirstByProductionOrderIdOrderByPrintedAtDesc(UUID productionOrderId);
}
