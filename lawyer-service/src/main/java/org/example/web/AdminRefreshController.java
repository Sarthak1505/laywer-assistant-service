package org.example.web;

import org.example.constants.SecurityConstants;
import org.example.service.refresh.RefreshResult;
import org.example.service.refresh.RefreshService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Refresh one lawyer now: search the complexes with due cases, record what changed. For the
 * operator and for testing LA-10; the job worker (LA-11) will call RefreshService directly.
 *
 * Like onboarding, the request stays open while the scraper runs, including the time a human
 * takes to type one CAPTCHA per complex in the browser window. Nothing due = no browser at all.
 */
@RestController
@PreAuthorize(SecurityConstants.HAS_ROLE_ADMIN)
public class AdminRefreshController {

    private final RefreshService refreshService;

    public AdminRefreshController(RefreshService refreshService) {
        this.refreshService = refreshService;
    }

    @PostMapping("/v1/admin/lawyers/{lawyerId}/refresh")
    public RefreshResult refresh(@PathVariable UUID lawyerId) {
        return refreshService.refresh(lawyerId);
    }
}
