package com.sebastianleon.ledger.audit;

import com.sebastianleon.ledger.audit.dto.ActivityPage;
import com.sebastianleon.ledger.security.CurrentUser;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ActivityController {

  private final ActivityService activityService;

  ActivityController(ActivityService activityService) {
    this.activityService = activityService;
  }

  /**
   * Lo que el usuario hizo (logins, transferencias, cambios de 2FA...), lo más reciente primero.
   */
  @GetMapping("/api/v1/me/activity")
  ActivityPage activity(
      Authentication authentication,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    return activityService.activity(CurrentUser.id(authentication), cursor, limit);
  }
}
