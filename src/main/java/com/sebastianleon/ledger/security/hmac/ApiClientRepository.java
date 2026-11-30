package com.sebastianleon.ledger.security.hmac;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ApiClientRepository extends JpaRepository<ApiClient, UUID> {

  Optional<ApiClient> findByKeyIdAndStatus(String keyId, ApiClientStatus status);

  List<ApiClient> findByOwnerIdOrderByCreatedAtAsc(UUID ownerId);
}
