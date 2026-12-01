package com.sebastianleon.ledger.ledger;

import com.sebastianleon.ledger.accounts.AccountService;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.common.pagination.TimeCursor;
import com.sebastianleon.ledger.ledger.dto.TransactionPage;
import com.sebastianleon.ledger.ledger.dto.TransactionResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionHistoryService {

  static final int DEFAULT_LIMIT = 50;
  static final int MAX_LIMIT = 100;

  private final AccountService accountService;
  private final TransactionHistoryRepository history;

  TransactionHistoryService(AccountService accountService, TransactionHistoryRepository history) {
    this.accountService = accountService;
    this.history = history;
  }

  @Transactional(readOnly = true)
  public TransactionPage history(UUID userId, UUID accountId, String cursor, Integer limit) {
    int pageSize = limit == null ? DEFAULT_LIMIT : limit;
    if (pageSize < 1 || pageSize > MAX_LIMIT) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED, "limit must be between 1 and " + MAX_LIMIT);
    }
    accountService.get(userId, accountId); // 404 si no existe o no es del usuario
    TimeCursor after = cursor == null ? null : TimeCursor.decode(cursor);

    // Pedimos uno de más para saber si hay otra página sin hacer un COUNT.
    List<TransactionResponse> rows = history.findPage(accountId, after, pageSize + 1);
    boolean hasMore = rows.size() > pageSize;
    List<TransactionResponse> items = hasMore ? rows.subList(0, pageSize) : rows;
    String nextCursor =
        hasMore
            ? new TimeCursor(items.getLast().createdAt(), items.getLast().postingId()).encode()
            : null;
    return new TransactionPage(List.copyOf(items), nextCursor);
  }
}
