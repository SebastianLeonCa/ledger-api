package com.sebastianleon.ledger.audit;

import com.sebastianleon.ledger.audit.dto.ActivityPage;
import com.sebastianleon.ledger.audit.dto.ActivityResponse;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.common.pagination.TimeCursor;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class ActivityService {

  static final int DEFAULT_LIMIT = 50;
  static final int MAX_LIMIT = 100;

  private final AuditRepository repository;

  ActivityService(AuditRepository repository) {
    this.repository = repository;
  }

  public ActivityPage activity(UUID userId, String cursor, Integer limit) {
    int pageSize = limit == null ? DEFAULT_LIMIT : limit;
    if (pageSize < 1 || pageSize > MAX_LIMIT) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED, "limit must be between 1 and " + MAX_LIMIT);
    }
    TimeCursor after = cursor == null ? null : TimeCursor.decode(cursor);
    List<ActivityResponse> rows = repository.findPage(userId, after, pageSize + 1);
    boolean hasMore = rows.size() > pageSize;
    List<ActivityResponse> items = hasMore ? rows.subList(0, pageSize) : rows;
    String next =
        hasMore ? new TimeCursor(items.getLast().createdAt(), items.getLast().id()).encode() : null;
    return new ActivityPage(List.copyOf(items), next);
  }
}
