package com.metaarch.orgaccess.identity;

import java.util.List;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MembershipRepository extends JpaRepository<Membership, Long> {
  @EntityGraph(attributePaths = {"role", "role.permissions"})
  List<Membership> findByUserUsernameIgnoreCase(String username);

  @EntityGraph(attributePaths = {"user", "role"})
  List<Membership> findByStoreIdIgnoreCaseAndRole_Name(String storeId, String roleName);

  @Lock(LockModeType.PESSIMISTIC_READ)
  @Query("select m from Membership m where lower(m.storeId) = lower(:storeId) and m.role.name = :roleName")
  List<Membership> findStoreManagersForUpdate(@Param("storeId") String storeId, @Param("roleName") String roleName);

  @EntityGraph(attributePaths = {"user", "role"})
  List<Membership> findByLocationIdIgnoreCaseAndRole_Name(String locationId, String roleName);

  @EntityGraph(attributePaths = {"role", "role.permissions"})
  List<Membership> findByUserId(Long userId);

  @EntityGraph(attributePaths = {"user", "role"})
  List<Membership> findByOrganizationIdIgnoreCase(String organizationId);
}
