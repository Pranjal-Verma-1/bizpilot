package com.bizpilot.customers;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CustomerRepository extends JpaRepository<CustomerEntity, UUID> {

  List<CustomerEntity> findAllByWorkspaceIdOrderByNameAscCreatedAtAsc(UUID workspaceId);

  Optional<CustomerEntity> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
}
