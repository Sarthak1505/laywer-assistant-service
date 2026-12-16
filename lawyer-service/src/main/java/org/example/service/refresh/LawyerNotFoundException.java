package org.example.service.refresh;

import java.util.UUID;

public class LawyerNotFoundException extends RuntimeException {

    public LawyerNotFoundException(UUID lawyerId) {
        super("No lawyer with id " + lawyerId);
    }
}
