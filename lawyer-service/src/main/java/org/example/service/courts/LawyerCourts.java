package org.example.service.courts;

import java.util.List;
import java.util.UUID;

/**
 * A lawyer's tracked courts after a change, by name ("gurugram", "sohna", "pataudi").
 *
 * @param discoveryQueued true when a search of the added court was queued (the worker runs it
 *                        within 30 s: a CAPTCHA to type); false if nothing changed or a discovery
 *                        job was already waiting for this lawyer
 */
public record LawyerCourts(UUID lawyerId, List<String> courts, boolean discoveryQueued) {
}
