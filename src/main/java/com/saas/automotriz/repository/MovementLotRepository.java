package com.saas.automotriz.repository;

import com.saas.automotriz.model.InventoryMovement;
import com.saas.automotriz.model.MovementLot;
import com.saas.automotriz.model.ProductLot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface MovementLotRepository extends JpaRepository<MovementLot, Long> {

    /** De que lotes entro o salio un movimiento. */
    @Query("select m from MovementLot m join fetch m.lot where m.movement = :movement order by m.id asc")
    List<MovementLot> findByMovement(@Param("movement") InventoryMovement movement);

    /** Movimientos que tocaron un lote, del mas reciente al mas antiguo. */
    @Query("select m from MovementLot m join fetch m.movement where m.lot = :lot order by m.id desc")
    List<MovementLot> findByLot(@Param("lot") ProductLot lot);
}
