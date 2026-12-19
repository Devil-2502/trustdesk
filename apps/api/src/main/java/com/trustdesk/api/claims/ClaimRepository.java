package com.trustdesk.api.claims;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ClaimRepository extends JpaRepository<Claim, Long> {

    List<Claim> findAllByOrderByFramework();

    /** JPQL để tenant filter có tác dụng. */
    @Query("select c from Claim c where c.framework = :framework")
    Optional<Claim> findVisible(Framework framework);
}
