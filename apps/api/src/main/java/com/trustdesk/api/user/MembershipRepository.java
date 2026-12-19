package com.trustdesk.api.user;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface MembershipRepository extends JpaRepository<Membership, Long> {

    Optional<Membership> findByUserIdAndTenantId(Long userId, Long tenantId);

    /** Lấy kèm tenant trong một truy vấn, tránh lỗi N+1 khi liệt kê các tenant của user. */
    @Query("select m from Membership m join fetch m.tenant where m.user.id = :userId")
    List<Membership> findAllByUserIdWithTenant(Long userId);
}
