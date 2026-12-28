package org.example.web;

import org.example.constants.SecurityConstants;
import org.example.service.courts.LawyerCourts;
import org.example.service.courts.LawyerCourtsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * The courts a lawyer practises in (LA-12): adding one searches it straight away (a CAPTCHA in
 * the worker's browser within 30 s); removing one stops new-case discovery there. Courts are
 * named the way lawyers say them ({@code /courts/pataudi}); a name we don't cover is 400.
 */
@RestController
@RequestMapping("/v1/admin/lawyers")
@PreAuthorize(SecurityConstants.HAS_ROLE_ADMIN)
public class AdminLawyerCourtsController {

    @Autowired
    private LawyerCourtsService lawyerCourtsService;

    @PostMapping("/{lawyerId}/courts/{courtName}")
    public LawyerCourts add(@PathVariable UUID lawyerId, @PathVariable String courtName) {
        return lawyerCourtsService.add(lawyerId, courtName);
    }

    @DeleteMapping("/{lawyerId}/courts/{courtName}")
    public LawyerCourts remove(@PathVariable UUID lawyerId, @PathVariable String courtName) {
        return lawyerCourtsService.remove(lawyerId, courtName);
    }
}
