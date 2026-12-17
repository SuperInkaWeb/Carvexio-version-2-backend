package com.saas.automotriz.repository;

import com.saas.automotriz.model.BusinessInvitation;
import com.saas.automotriz.model.BusinessInvitationStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BusinessInvitationRepository extends JpaRepository<BusinessInvitation, Long> {

    Optional<BusinessInvitation> findByToken(String token);

    List<BusinessInvitation> findByBusiness_Id(Long businessId);

    Optional<BusinessInvitation> findByBusiness_IdAndEmailIgnoreCaseAndStatus(
            Long businessId, String email, BusinessInvitationStatus status);
}
