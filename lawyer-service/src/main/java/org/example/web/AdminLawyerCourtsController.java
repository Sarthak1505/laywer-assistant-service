package org.example.web;

import jakarta.validation.constraints.Pattern;
import org.example.constants.RegexPatterns;
import org.example.constants.SecurityConstants;
import org.example.constants.ValidationMessages;
import org.example.service.courts.LawyerCourts;
import org.example.service.courts.LawyerCourtsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * The courts a lawyer practises in (LA-12): adding one searches it straight away (a CAPTCHA in
 * the worker's browser within 30 s); removing one stops new-case discovery there. The code is
 * validated on the path variable (Spring MVC method validation): a bad one is 400 before the
 * service runs.
 */
@RestController
@RequestMapping("/v1/admin/lawyers")
@PreAuthorize(SecurityConstants.HAS_ROLE_ADMIN)
public class AdminLawyerCourtsController {

    @Autowired
    private LawyerCourtsService lawyerCourtsService;

    @PostMapping("/{lawyerId}/courts/{courtComplexCode}")
    public LawyerCourts add(@PathVariable UUID lawyerId,
                            @PathVariable @Pattern(regexp = RegexPatterns.COURT_COMPLEX_CODE, message = ValidationMessages.COURT_COMPLEX_CODE)
                            String courtComplexCode) {
        return lawyerCourtsService.add(lawyerId, courtComplexCode);
    }

    @DeleteMapping("/{lawyerId}/courts/{courtComplexCode}")
    public LawyerCourts remove(@PathVariable UUID lawyerId,
                               @PathVariable @Pattern(regexp = RegexPatterns.COURT_COMPLEX_CODE, message = ValidationMessages.COURT_COMPLEX_CODE)
                               String courtComplexCode) {
        return lawyerCourtsService.remove(lawyerId, courtComplexCode);
    }
}
