package com.saas.automotriz.repository;

import com.saas.automotriz.model.BusinessMember;
import com.saas.automotriz.model.BusinessMemberStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BusinessMemberRepository extends JpaRepository<BusinessMember, Long> {

    List<BusinessMember> findByUser_IdAndStatus(Long userId, BusinessMemberStatus status);

    Optional<BusinessMember> findByBusiness_IdAndUser_Id(Long businessId, Long userId);

    // Trae el usuario en la misma consulta: la lista se mapea fuera de la sesión (evita LazyInitializationException).
    @EntityGraph(attributePaths = "user")
    List<BusinessMember> findByBusiness_Id(Long businessId);

    boolean existsByBusiness_IdAndUser_Id(Long businessId, Long userId);
}
