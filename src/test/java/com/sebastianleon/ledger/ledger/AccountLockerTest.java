package com.sebastianleon.ledger.ledger;

import static com.sebastianleon.ledger.ledger.LedgerTestAccounts.userAccount;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

import com.sebastianleon.ledger.accounts.AccountRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AccountLockerTest {

  @Mock AccountRepository accounts;

  @Test
  void locksInAscendingIdOrderRegardlessOfArgumentOrder() {
    UUID low = UUID.fromString("00000000-0000-0000-0000-000000000001");
    UUID high = UUID.fromString("00000000-0000-0000-0000-000000000002");
    when(accounts.findByIdForUpdate(any()))
        .thenAnswer(
            inv -> Optional.of(userAccount(inv.getArgument(0), UUID.randomUUID(), "PEN", 0)));

    var locked = new AccountLocker(accounts).lockInIdOrder(List.of(high, low));

    InOrder order = inOrder(accounts);
    order.verify(accounts).findByIdForUpdate(low);
    order.verify(accounts).findByIdForUpdate(high);
    assertThat(locked).containsOnlyKeys(low, high);
  }
}
