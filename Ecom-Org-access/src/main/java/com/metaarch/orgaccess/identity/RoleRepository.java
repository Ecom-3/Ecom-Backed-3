package com.metaarch.orgaccess.identity;

import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RoleRepository extends JpaRepository<Role, Long> {
  Optional<Role> findByName(String name);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select r from Role r where r.name = :name")
  Optional<Role> findByNameForUpdate(@Param("name") String name);
}
