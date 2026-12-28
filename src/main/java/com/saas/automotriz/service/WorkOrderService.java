package com.saas.automotriz.service;

import com.saas.automotriz.dto.VehicleDTO;
import com.saas.automotriz.dto.WorkOrderDTO;
import com.saas.automotriz.model.Branch;
import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.User;
import com.saas.automotriz.model.Vehicle;
import com.saas.automotriz.model.WorkOrder;
import com.saas.automotriz.model.WorkOrderStatus;
import com.saas.automotriz.repository.BranchRepository;
import com.saas.automotriz.repository.UserRepository;
import com.saas.automotriz.repository.VehicleRepository;
import com.saas.automotriz.repository.WorkOrderRepository;
import com.saas.automotriz.request.CreateWorkOrderRequest;
import com.saas.automotriz.security.BusinessAccessGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Lógica de negocio de las órdenes de trabajo (E6-01).
 *
 * <p>Concentra la autorización (empresa + rol vía {@link BusinessAccessGuard}), las invariantes de
 * dominio (el vehículo debe pertenecer al cliente), el aislamiento multiempresa y el mapeo a DTO.
 * El controlador solo delega aquí (§4 Clean Architecture).
 */
@Service
@RequiredArgsConstructor
public class WorkOrderService {

    private static final ZoneId PERU_ZONE = ZoneId.of("America/Lima");

    private final WorkOrderRepository workOrderRepository;
    private final UserRepository userRepository;
    private final VehicleRepository vehicleRepository;
    private final BranchRepository branchRepository;
    private final BusinessAccessGuard accessGuard;

    /** Registra la recepción de un vehículo en el taller del usuario autenticado. */
    @Transactional
    public WorkOrderDTO create(User user, CreateWorkOrderRequest request) {
        Business business = accessGuard.requireWorkOrders(user);

        User client = userRepository.findById(request.getClientId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cliente no encontrado"));

        // Invariante de dominio: el vehículo debe pertenecer al cliente indicado.
        // Una sola consulta valida existencia y pertenencia a la vez.
        Vehicle vehicle = vehicleRepository.findByIdAndClient(request.getVehicleId(), client)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "El vehículo no pertenece al cliente indicado"));

        WorkOrder workOrder = new WorkOrder();
        workOrder.setBusiness(business);
        workOrder.setBranch(resolveOwnedBranch(request.getLocalId(), business));
        workOrder.setClient(client);
        workOrder.setVehicle(vehicle);
        workOrder.setReceptionDate(LocalDateTime.now(PERU_ZONE));
        workOrder.setMileageAtReception(request.getMileageAtReception());
        workOrder.setReportedIssue(request.getReportedIssue().trim());
        workOrder.setNotes(request.getNotes());
        workOrder.setStatus(WorkOrderStatus.RECIBIDO);

        return toDTO(workOrderRepository.save(workOrder));
    }

    /** Lista paginada de las órdenes de la empresa; opcionalmente filtrada por sucursal. */
    @Transactional(readOnly = true)
    public Page<WorkOrderDTO> list(User user, Long localId, Pageable pageable) {
        Business business = accessGuard.requireWorkOrders(user);
        Page<WorkOrder> page = localId != null
                ? workOrderRepository.findByBusinessAndBranchId(business, localId, pageable)
                : workOrderRepository.findByBusiness(business, pageable);
        return page.map(this::toDTO);
    }

    /** Devuelve una orden por id, verificando que pertenezca a la empresa del que llama (OWASP A01). */
    @Transactional(readOnly = true)
    public WorkOrderDTO get(User user, Long id) {
        Business business = accessGuard.requireWorkOrders(user);
        WorkOrder workOrder = workOrderRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Orden de trabajo no encontrada"));
        accessGuard.requireSameBusiness(business, workOrder.getBusiness().getId());
        return toDTO(workOrder);
    }

    /**
     * Resuelve la sucursal solo si pertenece a la empresa; rechaza una sucursal ajena o inexistente
     * (ID-009, OWASP A01). Devuelve null cuando no se indica ninguna.
     */
    private Branch resolveOwnedBranch(Long localId, Business business) {
        if (localId == null) {
            return null;
        }
        return branchRepository.findById(localId)
                .filter(branch -> branch.getBusiness().getId().equals(business.getId()))
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "La sucursal no existe o no pertenece a tu empresa"));
    }

    private WorkOrderDTO toDTO(WorkOrder workOrder) {
        WorkOrderDTO dto = new WorkOrderDTO();
        dto.setId(workOrder.getId());
        dto.setBusinessId(workOrder.getBusiness().getId());
        dto.setBusinessName(workOrder.getBusiness().getName());
        if (workOrder.getBranch() != null) {
            dto.setLocalId(workOrder.getBranch().getId());
        }
        dto.setClientId(workOrder.getClient().getId());
        dto.setClientName(workOrder.getClient().getName());
        dto.setVehicle(toVehicleDTO(workOrder.getVehicle()));
        dto.setReceptionDate(workOrder.getReceptionDate());
        dto.setMileageAtReception(workOrder.getMileageAtReception());
        dto.setReportedIssue(workOrder.getReportedIssue());
        dto.setNotes(workOrder.getNotes());
        dto.setStatus(workOrder.getStatus().name());
        dto.setCreatedAt(workOrder.getCreatedAt());
        return dto;
    }

    private VehicleDTO toVehicleDTO(Vehicle vehicle) {
        VehicleDTO dto = new VehicleDTO();
        dto.setId(vehicle.getId());
        dto.setVehicleType(vehicle.getVehicleType());
        dto.setPlate(vehicle.getPlate());
        dto.setVin(vehicle.getVin());
        dto.setMileage(vehicle.getMileage());
        dto.setYearsOfUse(vehicle.getYearsOfUse());
        return dto;
    }
}
