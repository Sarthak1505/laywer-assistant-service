package org.example.constants;

/**
 * The 400 messages for input that doesn't match {@link RegexPatterns}, one per pattern, so the
 * same input gets the same message on every endpoint. Plain String constants: usable in
 * annotations, e.g. {@code @Pattern(regexp = RegexPatterns.BAR_NUMBER, message = ValidationMessages.BAR_NUMBER)}.
 */
public final class ValidationMessages {

    private ValidationMessages() {
    }

    public static final String BAR_NUMBER = "must look like PH/XXXX/2099 (state code / number / year)";

    public static final String WHATSAPP_NUMBER = "must be 10 to 13 digits, optionally starting with +";

    public static final String COURT_COMPLEX_CODE = "court complex codes are 7 digits, e.g. 1140025";
}
