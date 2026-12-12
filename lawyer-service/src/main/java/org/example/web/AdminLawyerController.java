package org.example.web;

import jakarta.validation.Valid;
import org.example.constants.ApiPaths;
import org.example.constants.SecurityConstants;
import org.example.service.onboarding.OnboardingRequest;
import org.example.service.onboarding.OnboardingResult;
import org.example.service.onboarding.OnboardingService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/**
 * Founder-assisted onboarding (Release 1.0). Access: ROLE_ADMIN via "Authorization: Bearer
 * <ADMIN_TOKEN>" (see SecurityConfig). Not on OnboardingService: the WhatsApp bot will call the same service
 * for self-serve onboarding, and a lawyer is not an admin.
 *
 * The request stays open while the scraper runs,
 * which includes a human typing one CAPTCHA per court complex in the browser window that opens.
 */
@RestController
@RequestMapping(ApiPaths.ADMIN_LAWYERS)
@PreAuthorize(SecurityConstants.HAS_ROLE_ADMIN)   // second check, next to the code; the first is the URL rule in SecurityConfig
public class AdminLawyerController {

    private final OnboardingService onboarding;

    public AdminLawyerController(OnboardingService onboarding) {
        this.onboarding = onboarding;
    }

    @PostMapping
    public ResponseEntity<OnboardingResult> onboard(@Valid @RequestBody OnboardingRequest request) {
        OnboardingResult result = onboarding.onboard(request);
        return ResponseEntity.created(URI.create(ApiPaths.ADMIN_LAWYERS + "/" + result.lawyerId())).body(result);
    }
}
