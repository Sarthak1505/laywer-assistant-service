package org.example.web;

import org.example.constants.SecurityConstants;
import org.example.domain.repository.LawyerDueSummary;
import org.example.service.refresh.RefreshPlan;
import org.example.service.refresh.RefreshPlanner;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Read-only view of what tonight's refresh would do. For the operator and for testing LA-9;
 * the scheduler (LA-12) calls the same RefreshPlanner.
 */
@RestController
@RequestMapping("/v1/admin")
@PreAuthorize(SecurityConstants.HAS_ROLE_ADMIN)
public class AdminDueCasesController {

    private final RefreshPlanner planner;

    public AdminDueCasesController(RefreshPlanner planner) {
        this.planner = planner;
    }

    @GetMapping("/due-cases")
    public List<LawyerDueSummary> lawyersWithDueCases() {
        return planner.lawyersWithDueCases();
    }

    @GetMapping("/lawyers/{lawyerId}/due-cases")
    public RefreshPlan planFor(@PathVariable UUID lawyerId) {
        return planner.planFor(lawyerId);
    }
}
