package org.example.service.scraper;

import org.example.config.AppProperties;
import org.example.service.scraper.ScrapeFailedException.Reason;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs the real process handling against a fake scraper: a shell script saved as "main.py"
 * and started with /bin/sh instead of Python. No browser, no eCourts.
 * Arguments arrive as $1.. : --state Haryana --district Gurugram --court-complex CODE --bar BAR [--skip-details X]
 */
class PythonScraperClientTest {

    @TempDir
    Path scriptDir;

    private PythonScraperClient client(String script, Duration timeout) throws IOException {
        Files.writeString(scriptDir.resolve("main.py"), script);
        AppProperties properties = new AppProperties(
                new AppProperties.Coverage("Haryana", "Gurugram", List.of()),
                new AppProperties.Scraper("/bin/sh", scriptDir.toString(), timeout),
                new AppProperties.Admin(""), null);
        return new PythonScraperClient(properties, Jackson2ObjectMapperBuilder.json().build());
    }

    private PythonScraperClient client(String script) throws IOException {
        return client(script, Duration.ofSeconds(10));
    }

    @Test
    void parsesTheJsonAndPassesTheArguments() throws IOException {
        // Arguments: --state Haryana --district Gurugram --bar BAR (--court-complex CODE)... [--skip-details X]
        // Echoes the complex ($8) and the bar number ($6) back, proving they were passed in order
        String script = """
                echo "progress goes to stderr" >&2
                echo "[{\\"cnr\\":\\"HRGRA00004132026\\",\\"caseNumber\\":\\"$8\\",\\"advocate\\":\\"$6\\",\\"nextHearingDate\\":\\"2026-12-04\\",\\"detailsFetched\\":true}]"
                """;
        List<ScrapedCase> cases = client(script).scrapeByBarNumber("Haryana", "Gurugram", List.of("1140025"), "PH/2624/2024");

        assertThat(cases).hasSize(1);
        assertThat(cases.get(0).caseNumber()).isEqualTo("1140025");
        assertThat(cases.get(0).advocate()).isEqualTo("PH/2624/2024");
        assertThat(cases.get(0).nextHearingDate()).isEqualTo(LocalDate.of(2026, 12, 4));
    }

    @Test
    void passesSkipDetailsOnlyWhenGiven() throws IOException {
        // $9 and ${10} exist only when --skip-details is passed ($10 would mean "$1" followed by "0")
        String script = "echo \"[{\\\"cnr\\\":\\\"$9=${10}\\\"}]\"";
        assertThat(client(script).scrapeByBarNumber("Haryana", "Gurugram", List.of("1140025"), "PH/2624/2024",
                Set.of("HRGRA00005482025")).get(0).cnr()).isEqualTo("--skip-details=HRGRA00005482025");
        assertThat(client(script).scrapeByBarNumber("Haryana", "Gurugram", List.of("1140025"), "PH/2624/2024")
                .get(0).cnr()).isEqualTo("=");
    }

    @Test
    void passesEveryComplexAsItsOwnOption() throws IOException {
        // Two complexes -> $7 $8 and $9 ${10}; a name with a comma stays one argument
        String script = "echo \"[{\\\"cnr\\\":\\\"$8|${10}\\\"}]\"";
        assertThat(client(script).scrapeByBarNumber("Haryana", "Gurugram",
                List.of("1140024", "Judicial Complex, Sohna"), "PH/2624/2024").get(0).cnr())
                .isEqualTo("1140024|Judicial Complex, Sohna");
    }

    @Test
    void noComplexIsBadInput() throws IOException {
        PythonScraperClient client = client("echo '[]'");
        assertThatThrownBy(() -> client.scrapeByBarNumber("Haryana", "Gurugram", List.of(), "PH/2624/2024"))
                .isInstanceOfSatisfying(ScrapeFailedException.class, e -> assertThat(e.reason()).isEqualTo(Reason.BAD_INPUT));
    }

    @Test
    void emptyResultIsAnEmptyList() throws IOException {
        assertThat(client("echo '[]'").scrapeByBarNumber("Haryana", "Gurugram", List.of("1140025"), "PH/2624/2024")).isEmpty();
    }

    @Test
    void exitCodesBecomeReasons() throws IOException {
        assertReason("exit 2", Reason.BAD_INPUT);
        assertReason("exit 3", Reason.SITE_UNAVAILABLE);
        assertReason("exit 4", Reason.BLOCKED);
        assertReason("exit 5", Reason.LAYOUT_CHANGED);
        assertReason("exit 6", Reason.CAPTCHA_NOT_SOLVED);
        assertReason("exit 1", Reason.UNEXPECTED);
        assertReason("exit 42", Reason.UNEXPECTED);   // an exit code we don't know yet
    }

    @Test
    void invalidJsonIsBadOutput() throws IOException {
        assertReason("echo 'Type the CAPTCHA...'", Reason.BAD_OUTPUT);   // e.g. a prompt printed to stdout by mistake
    }

    @Test
    void slowScraperIsKilledAfterTheTimeout() throws IOException {
        PythonScraperClient slow = client("sleep 5", Duration.ofMillis(300));
        assertThatThrownBy(() -> slow.scrapeByBarNumber("Haryana", "Gurugram", List.of("1140025"), "PH/2624/2024"))
                .isInstanceOfSatisfying(ScrapeFailedException.class, e -> assertThat(e.reason()).isEqualTo(Reason.TIMED_OUT));
    }

    @Test
    void missingPythonIsNotStarted() {
        AppProperties properties = new AppProperties(
                new AppProperties.Coverage("Haryana", "Gurugram", List.of()),
                new AppProperties.Scraper("/no/such/python", scriptDir.toString(), Duration.ofSeconds(5)),
                new AppProperties.Admin(""), null);
        PythonScraperClient broken = new PythonScraperClient(properties, Jackson2ObjectMapperBuilder.json().build());
        assertThatThrownBy(() -> broken.scrapeByBarNumber("Haryana", "Gurugram", List.of("1140025"), "PH/2624/2024"))
                .isInstanceOfSatisfying(ScrapeFailedException.class, e -> assertThat(e.reason()).isEqualTo(Reason.NOT_STARTED));
    }

    @Test
    void relativePathsAreResolvedAgainstTheAppDirectoryNotTheScriptDirectory() throws IOException {
        // The real config uses ../scrapping-service/.venv/bin/python; the child runs inside the
        // script directory, so an unresolved relative python path would point to the wrong place.
        Path fakeVenv = Files.createDirectories(scriptDir.resolve("venv/bin"));
        Path fakePython = fakeVenv.resolve("python");
        Files.writeString(fakePython, "#!/bin/sh\nexec /bin/sh \"$@\"\n");
        fakePython.toFile().setExecutable(true);
        Path scripts = Files.createDirectories(scriptDir.resolve("scrapper"));
        Files.writeString(scripts.resolve("main.py"), "echo '[]'");

        Path appDir = Path.of("").toAbsolutePath();
        AppProperties properties = new AppProperties(
                new AppProperties.Coverage("Haryana", "Gurugram", List.of()),
                new AppProperties.Scraper(appDir.relativize(fakePython).toString(),
                        appDir.relativize(scripts).toString(), Duration.ofSeconds(10)),
                new AppProperties.Admin(""), null);
        PythonScraperClient relative = new PythonScraperClient(properties, Jackson2ObjectMapperBuilder.json().build());

        assertThat(relative.scrapeByBarNumber("Haryana", "Gurugram", List.of("1140025"), "PH/2624/2024")).isEmpty();
    }

    @Test
    void reasonsKnowWhetherRetryingLaterHelps() {
        assertThat(Reason.SITE_UNAVAILABLE.retryLater()).isTrue();
        assertThat(Reason.CAPTCHA_NOT_SOLVED.retryLater()).isTrue();
        assertThat(Reason.BLOCKED.retryLater()).isFalse();          // needs a long pause, not a quick retry
        assertThat(Reason.LAYOUT_CHANGED.retryLater()).isFalse();   // needs a code fix
    }

    private void assertReason(String script, Reason expected) throws IOException {
        PythonScraperClient client = client(script);
        assertThatThrownBy(() -> client.scrapeByBarNumber("Haryana", "Gurugram", List.of("1140025"), "PH/2624/2024"))
                .isInstanceOfSatisfying(ScrapeFailedException.class, e -> assertThat(e.reason()).isEqualTo(expected));
    }
}
