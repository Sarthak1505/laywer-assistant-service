package org.example.constants;

import org.example.domain.entity.enums.CaseStatus;

import java.util.Set;

public final class CaseConstants {

    private CaseConstants() {
        // constants only
    }

    /**
     * Cases that are over for this court: they get no new hearing dates, so the evening refresh
     * never checks them. UNKNOWN is deliberately NOT here: when unsure, keep checking.
     */
    public static final Set<CaseStatus> CLOSED_STATUSES = Set.of(CaseStatus.DISPOSED, CaseStatus.TRANSFERRED);
}
