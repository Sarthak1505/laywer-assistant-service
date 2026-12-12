package org.example.service.onboarding;

public class DuplicateLawyerException extends RuntimeException {

    public DuplicateLawyerException(String barNumber) {
        super("A lawyer with bar number " + barNumber + " is already onboarded");
    }
}
