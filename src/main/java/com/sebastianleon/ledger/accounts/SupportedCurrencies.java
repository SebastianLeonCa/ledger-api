package com.sebastianleon.ledger.accounts;

import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import java.util.Currency;
import org.springframework.stereotype.Component;

@Component
public class SupportedCurrencies {

  private final AccountProperties props;

  public SupportedCurrencies(AccountProperties props) {
    this.props = props;
  }

  /** Convierte el código a {@link Currency} o falla con UNSUPPORTED_CURRENCY. */
  public Currency require(String code) {
    if (code == null || !props.supportedCurrencies().contains(code)) {
      throw new ApiException(
          ErrorCode.UNSUPPORTED_CURRENCY,
          "Supported currencies: " + String.join(", ", props.supportedCurrencies()));
    }
    return Currency.getInstance(code);
  }
}
