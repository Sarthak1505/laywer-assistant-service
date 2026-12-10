# scrapping-service

Python + Selenium scraper for the public eCourts district-court portal
(`services.ecourts.gov.in/ecourtindia_v6`). Given an advocate's bar
registration number and court complex, it returns every pending case with
its details (next hearing date, stage, court, judge, hearing/order counts).

One search needs one CAPTCHA; every case's details are then opened in the
same session without another CAPTCHA.

## Setup

```sh
cd scrapping-service
python3 -m venv .venv
.venv/bin/pip install -r requirements.txt
```

Needs Google Chrome installed locally (Selenium Manager fetches the matching driver).

## Run

```sh
cd scrapper
../.venv/bin/python main.py --state Haryana --district Gurugram --court-complex "Judicial Complex, Sohna" --bar PH/2624/2024 --pretty
```

A Chrome window opens; type the CAPTCHA in it, then press Enter in the terminal.

`--court-complex` takes either the complex's name or its code (`--court-complex 1140025`), which is what `lawyer-service` stores in `Lawyer.courtComplexCodes`. An unknown value fails with the list of complexes available in that district.

| Stream | Content |
|---|---|
| stdout | only the JSON list of cases (camelCase keys matching `LegalCase`) |
| stderr | progress messages, the CAPTCHA prompt, errors |
| exit code | `0` success, `1` scrape failed, `2` bad arguments |

## Layout

| File | Job |
|---|---|
| `scrapper/config.py` | URL, timeouts, delay between case pages, headless switch |
| `scrapper/browser.py` | start/stop Chrome (`with open_browser() as driver:`) |
| `scrapper/search.py` | fill the Advocate → Bar Code form, CAPTCHA, Go |
| `scrapper/parser.py` | results table → cases, detail page → detail fields |
| `scrapper/scraper.py` | the flow: search once, then open each case |
| `scrapper/normalizer.py` | pure clean-up functions (dates, names, court/judge, CNR) |
| `scrapper/main.py` | command-line entry point, prints JSON |

## Tests

```sh
cd scrapper
../.venv/bin/pytest
```

No browser or network needed: they cover the normalizer and argument parsing.

## Known limitations

- The CAPTCHA is solved manually (stdin prompt).
- A wrong CAPTCHA currently ends in a timeout rather than a clear message.
- Only the first petitioner/respondent from the results list is captured.
- Disposed cases are reported with `caseStatus: "UNKNOWN"` (not seen yet).
