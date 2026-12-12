package org.example.constants;

/**
 * Every regular expression the service validates input with, in one place.
 *
 * Plain String constants (not compiled Patterns) so they can be used in annotations such as
 * {@code @Pattern(regexp = RegexPatterns.BAR_NUMBER)}. Code checks go through
 * {@link org.example.util.ValidationUtil}, which compiles them once.
 */
public final class RegexPatterns {

    private RegexPatterns() {
        // constants only
    }

    /**
     * CNR (Case Number Record), e.g. HRGRA00004132026: state (2 letters) + district (2 letters)
     * + court code (2, may contain a letter) + serial (6 digits) + year (4 digits).
     * Same rule as the scraper's normalizer.py, written from real CNRs.
     */
    public static final String CNR = "[A-Z]{4}[A-Z0-9]{2}\\d{10}";

    /**
     * Bar registration number as typed on the eCourts form, e.g. PH/2624/2024:
     * state code (1-6 letters) / number (1-8 digits) / year (4 digits). Surrounding spaces allowed.
     */
    public static final String BAR_NUMBER = "^\\s*[A-Za-z]{1,6}/\\d{1,8}/\\d{4}\\s*$";

    /** WhatsApp number: 10 to 13 digits, optionally starting with + (e.g. 9800000000, +919800000000). */
    public static final String WHATSAPP_NUMBER = "^\\+?\\d{10,13}$";

    /** eCourts court complex code: 7 digits, e.g. 1140025 (Judicial Complex, Sohna). */
    public static final String COURT_COMPLEX_CODE = "^\\d{7}$";
}
