package org.example.util;

import org.example.constants.RegexPatterns;

import java.util.regex.Pattern;

/**
 * Validation checks shared across the service (onboarding, change detection, the WhatsApp bot
 * later). The rules themselves live in {@link RegexPatterns}; this class compiles them once and
 * gives each a null-safe check. Add a new check here instead of creating a one-off util class.
 */
public final class ValidationUtil {

    // Compiled once at class load; Pattern is thread-safe and reusable
    private static final Pattern CNR = Pattern.compile(RegexPatterns.CNR);
    private static final Pattern BAR_NUMBER = Pattern.compile(RegexPatterns.BAR_NUMBER);
    private static final Pattern WHATSAPP_NUMBER = Pattern.compile(RegexPatterns.WHATSAPP_NUMBER);
    private static final Pattern COURT_COMPLEX_CODE = Pattern.compile(RegexPatterns.COURT_COMPLEX_CODE);

    private ValidationUtil() {
        // static helpers only
    }

    /** A complete, upper-case 16-character CNR like "HRGRA00004132026". */
    public static boolean isValidCnr(String value) {
        return matches(CNR, value);
    }

    /** A bar registration number like "PH/2624/2024" (surrounding spaces allowed). */
    public static boolean isValidBarNumber(String value) {
        return matches(BAR_NUMBER, value);
    }

    /** A WhatsApp number: 10 to 13 digits, optionally starting with +. */
    public static boolean isValidWhatsappNumber(String value) {
        return matches(WHATSAPP_NUMBER, value);
    }

    /** A 7-digit eCourts court complex code like "1140025". */
    public static boolean isValidCourtComplexCode(String value) {
        return matches(COURT_COMPLEX_CODE, value);
    }

    /** The one place every check goes through: null never matches, the whole value must match. */
    private static boolean matches(Pattern pattern, String value) {
        return value != null && pattern.matcher(value).matches();
    }
}
