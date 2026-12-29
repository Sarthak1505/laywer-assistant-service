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

A Chrome window opens; type the CAPTCHA in it and click **Go** in the browser (you have 5 minutes). Nothing is typed in the terminal, so the same works when `lawyer-service` starts the scraper.

`--court-complex` takes a complex's code (`1140025`, what `lawyer-service` stores) or its name, and can be **repeated** to search several complexes in one browser session: `--court-complex 1140024 --court-complex 1140025`. The page is loaded once; only the complex dropdown changes between searches, with a 20–40 s pause in between (one CAPTCHA per complex). Every requested complex is checked before the first CAPTCHA; an unknown one fails with the list of complexes available in that district. Each case in the output carries `courtComplexCode`.

| Stream | Content |
|---|---|
| stdout | only the JSON list of cases (camelCase keys matching `LegalCase`) |
| stderr | progress messages, the CAPTCHA prompt, errors |
| exit code | see below |

| Exit code | Meaning | What the caller should do |
|---|---|---|
| `0` | success | parse stdout |
| `1` | unexpected error (a bug) | log it, alert a developer |
| `2` | bad input (arguments, unknown court complex) | fix the request; don't retry |
| `3` | eCourts down or too slow (also its pop-up "Connection to server failed try after some time") | retry later with growing gaps |
| `4` | blocked by eCourts (its "Search Page not Found here" page) | pause **all** scraping from this IP for hours |
| `5` | page layout changed (an element the scraper relies on is missing) | don't retry; update the scraper |
| `6` | CAPTCHA not solved: no answer within 5 minutes, wrong 3 times, or Telegram unreachable | ask the operator; retry when someone is there |

On any non-zero exit, stdout is empty, so the caller never parses half a result.

### CAPTCHA by Telegram (server): `CAPTCHA_MODE=telegram`

```sh
CAPTCHA_MODE=telegram ../.venv/bin/python main.py --state Haryana --district Gurugram --court-complex 1140025 --bar PH/2624/2024
```

No browser window (headless Chrome). For each search the CAPTCHA image (3× size) is sent to the operator on Telegram; **reply to that photo** with the letters and the scraper types them and clicks Go. A wrong one sends the new image ("try 2 of 3"). Capitals and spaces in the reply don't matter.

| Environment variable | What |
|---|---|
| `CAPTCHA_MODE` | `browser` (default: a person at the Chrome window) or `telegram` |
| `TELEGRAM_BOT_TOKEN` | the bot's token from @BotFather. A secret: shell profile or server secrets, never the repo |
| `TELEGRAM_CHAT_ID` | where CAPTCHAs go: your private chat with the bot, or a group |
| `TELEGRAM_ALLOWED_USER_IDS` | who may answer, comma-separated Telegram user ids |

Only a reply to the photo just sent, from an allowed user, is typed in: an old reply, a plain message or someone else in a group is ignored. Missing settings fail before the browser opens (exit 2). `lawyer-service` passes its environment to the scraper, so set these where the app runs.

### Evening refresh: `--skip-details`

```sh
../.venv/bin/python main.py ... --skip-details HRGRA00005482025,HRGRA10020042026
```

The search still lists every case (one CAPTCHA), but the detail pages of the CNRs given are not opened. Pass the cases you already have whose next hearing hasn't happened yet. They appear in the output with `"detailsFetched": false` and list data only; every other case, including any CNR you didn't know about, gets full details and `"detailsFetched": true`. A CNR you track that is missing from the output is no longer pending (disposed or transferred).

## Layout

| File | Job |
|---|---|
| `scrapper/config.py` | URL, timeouts, delays, CAPTCHA mode (headless in Telegram mode) |
| `scrapper/browser.py` | start/stop Chrome (`with open_browser() as driver:`) |
| `scrapper/search.py` | fill the Advocate → Bar Code form, CAPTCHA (browser or Telegram), Go |
| `scrapper/telegram.py` | send the CAPTCHA image to the operator, wait for their reply (standard library only) |
| `scrapper/parser.py` | results table → cases, detail page → detail fields |
| `scrapper/scraper.py` | the flow: search once, then open each case |
| `scrapper/normalizer.py` | pure clean-up functions (dates, names, court/judge, CNR) |
| `scrapper/errors.py` | failure types and their exit codes; classifies Selenium errors |
| `scrapper/main.py` | command-line entry point, prints JSON |

## Tests

```sh
cd scrapper
../.venv/bin/pytest
```

No browser or network needed: pages and Telegram are faked.

## Known limitations

- A person still reads every CAPTCHA (in the browser, or on Telegram); nothing is solved automatically.
- Only the first petitioner/respondent from the results list is captured.
- Disposed cases are reported with `caseStatus: "UNKNOWN"` (not seen yet).
