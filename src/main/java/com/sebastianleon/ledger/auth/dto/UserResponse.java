package com.sebastianleon.ledger.auth.dto;

import com.sebastianleon.ledger.auth.User;
import java.time.Instant;
import java.util.UUID;

public record UserResponse(UUID id, String email, Instant createdAt) {

  public static UserResponse from(User user) {
    return new UserResponse(user.id(), user.email(), user.createdAt());
  }
}
