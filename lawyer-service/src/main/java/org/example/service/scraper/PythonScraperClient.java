package org.example.service.scraper;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.config.AppProperties;
import org.example.service.scraper.ScrapeFailedException.Reason;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * Runs scrapping-service/scrapper/main.py as a child process and reads its JSON.
 * Contract (see the scraper README): stdout = JSON only; stderr = progress and the CAPTCHA
 * prompt; exit 0 = ok, anything else = a failure whose kind is the exit code (see Reason).
 */
@Component
public class PythonScraperClient implements ScraperClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(PythonScraperClient.class);
    private static final TypeReference<List<ScrapedCase>> CASE_LIST = new TypeReference<>() {
    };

    private final AppProperties.Scraper config;
    private final ObjectMapper objectMapper;

    private final String python;
    private final File scriptDir;

    public PythonScraperClient(AppProperties properties, ObjectMapper objectMapper) {
        this.config = properties.scraper();
        this.objectMapper = objectMapper;
        // Resolve relative paths NOW, against the directory the app runs in. The child process
        // starts inside scriptDir, so a relative "../.venv/bin/python" would be looked up from there.
        this.scriptDir = Path.of(config.scriptDir()).toAbsolutePath().normalize().toFile();
        this.python = config.python().contains(File.separator)
                ? Path.of(config.python()).toAbsolutePath().normalize().toString()
                : config.python();   // a bare name like "python3" is found on the PATH
        LOGGER.info("Scraper: {} {}/main.py", python, scriptDir);
    }

    @Override
    public List<ScrapedCase> scrapeByBarNumber(String state, String district, List<String> courtComplexCodes,
                                               String barNumber, Set<String> skipDetails) {
        if (courtComplexCodes.isEmpty()) {
            throw new ScrapeFailedException(Reason.BAD_INPUT, "No court complex to search");
        }
        List<String> command = new ArrayList<>(List.of(
                python, "main.py",
                "--state", state,
                "--district", district,
                "--bar", barNumber));
        for (String code : courtComplexCodes) {
            // repeated, not comma-separated: complex names can contain commas
            command.add("--court-complex");
            command.add(code);
        }
        if (!skipDetails.isEmpty()) {
            command.add("--skip-details");
            command.add(String.join(",", skipDetails));
        }
        String complexes = String.join(",", courtComplexCodes);
        // app.scraper.timeout is per complex: each one waits for a human to solve a CAPTCHA
        Duration timeout = config.timeout().multipliedBy(courtComplexCodes.size());
        LOGGER.info("Scraping complexes {} for {} in one browser session (one CAPTCHA each)", complexes, barNumber);

        Process process = start(command);
        // Read stdout on another thread while waiting: if nobody reads it, a large JSON output
        // fills the OS pipe buffer and the Python process blocks forever.
        CompletableFuture<String> stdout = CompletableFuture.supplyAsync(() -> readAll(process.getInputStream()));
        try {
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new ScrapeFailedException(Reason.TIMED_OUT, "Scraper timed out after " + timeout
                        + " for complexes " + complexes);
            }
            int exitCode = process.exitValue();
            String json = stdout.get();
            if (exitCode == 0) {
                return parse(json, complexes);
            }
            Reason reason = Reason.fromExitCode(exitCode);
            throw new ScrapeFailedException(reason, "Scraper failed for complexes " + complexes
                    + ": " + reason + " (exit " + exitCode + "; the scraper's own message is in the log above)");
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();   // keep the interrupt visible to the caller
            throw new ScrapeFailedException(Reason.UNEXPECTED, "Interrupted while scraping complexes " + complexes, e);
        } catch (ExecutionException e) {
            throw new ScrapeFailedException(Reason.BAD_OUTPUT, "Could not read scraper output", e.getCause());
        }
    }

    private Process start(List<String> command) {
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(scriptDir)
                // stderr goes straight to this app's console: progress lines and the CAPTCHA prompt
                .redirectError(ProcessBuilder.Redirect.INHERIT);
        try {
            return builder.start();
        } catch (IOException e) {
            throw new ScrapeFailedException(Reason.NOT_STARTED, "Could not start the scraper " + command + " in " + scriptDir
                    + ". Check app.scraper.python and app.scraper.script-dir.", e);
        }
    }

    private List<ScrapedCase> parse(String json, String complexes) {
        try {
            List<ScrapedCase> cases = objectMapper.readValue(json, CASE_LIST);
            LOGGER.info("Complexes {}: {} case(s)", complexes, cases.size());
            return cases;
        } catch (IOException e) {
            throw new ScrapeFailedException(Reason.BAD_OUTPUT, "Scraper output is not valid JSON for complexes " + complexes, e);
        }
    }

    private static String readAll(InputStream in) {
        try (in) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
