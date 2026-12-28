package com.saas.automotriz.repository;

import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.WorkOrder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Acceso a datos de órdenes de trabajo. Las consultas se acotan siempre por empresa
 * para preservar el aislamiento multiempresa (OWASP A01) y pagina los listados (§8).
 */
public interface WorkOrderRepository extends JpaRepository<WorkOrder, Long> {

    Page<WorkOrder> findByBusiness(Business business, Pageable pageable);

    Page<WorkOrder> findByBusinessAndBranchId(Business business, Long branchId, Pageable pageable);
}
