"""Entry point: scrape one advocate's pending cases from eCourts and print them as JSON.

Usage:
    python main.py --state Haryana --district Gurugram --court-complex 1140025 --bar PH/2624/2024
    python main.py ... --court-complex 1140024 --court-complex 1140025   (several courts, one browser session)
    python main.py ... --skip-details HRGRA00005482025,HRGRA10020042026   (evening refresh)

stdout    : ONLY the JSON list of cases (so the Java service can parse it)
stderr    : progress messages, the CAPTCHA prompt, and errors

CAPTCHA_MODE=telegram (LA-13): headless; each CAPTCHA goes to the operator on Telegram and their
reply is typed in (needs TELEGRAM_BOT_TOKEN, TELEGRAM_CHAT_ID, TELEGRAM_ALLOWED_USER_IDS).
exit code : 0 ok | 1 unexpected error | 2 bad input | 3 eCourts unavailable |
            4 blocked by eCourts | 5 page layout changed | 6 CAPTCHA not solved   (details in errors.py)
"""
import argparse
import json
import sys
import traceback

from browser import open_browser
from errors import ScrapeError
from normalizer import is_valid_cnr
from scraper import scrape_by_bar_code
from search import telegram_captcha


def parse_bar_number(value):
    """'PH/2624/2024' -> ('PH', '2624', '2024'), the three boxes on the eCourts form."""
    parts = [part.strip() for part in value.split("/")]
    if len(parts) != 3 or not all(parts):
        raise argparse.ArgumentTypeError(f"expected STATE/CODE/YEAR like PH/2624/2024, got {value!r}")
    return tuple(parts)


def parse_cnr_list(value):
    """'HRGRA00005482025, HRGRA10020042026' -> frozenset of CNRs. Every item must be a valid CNR."""
    cnrs = [item.strip().upper() for item in value.split(",") if item.strip()]
    invalid = [cnr for cnr in cnrs if not is_valid_cnr(cnr)]
    if invalid:
        raise argparse.ArgumentTypeError(f"not valid CNRs: {', '.join(invalid)}")
    return frozenset(cnrs)


def parse_complex(value):
    """One court complex: a code ('1140025') or a name ('Judicial Complex, Sohna').
    Not comma-separated on purpose: complex names themselves contain commas."""
    if not value.strip():
        raise argparse.ArgumentTypeError("court complex can't be empty")
    return value.strip()


def parse_args(argv=None):
    arg_parser = argparse.ArgumentParser(description="Scrape an advocate's pending cases from eCourts.")
    arg_parser.add_argument("--state", required=True, help='exactly as in the dropdown, e.g. "Haryana"')
    arg_parser.add_argument("--district", required=True, help='e.g. "Gurugram"')
    arg_parser.add_argument("--court-complex", required=True, type=parse_complex, action="append",
                            metavar="CODE_OR_NAME", dest="court_complexes",
                            help='complex code (e.g. 1140025) or name (e.g. "Judicial Complex, Sohna"); repeat the '
                                 'option for several complexes, searched in order in one browser session')
    arg_parser.add_argument("--bar", required=True, type=parse_bar_number,
                            help="bar registration number, e.g. PH/2624/2024")
    arg_parser.add_argument("--skip-details", type=parse_cnr_list, default=frozenset(), metavar="CNR,CNR,...",
                            help="don't open the detail page of these CNRs (known cases whose hearing "
                                 "hasn't happened yet); they are still listed with detailsFetched=false")
    arg_parser.add_argument("--pretty", action="store_true", help="indent the JSON (for reading it yourself)")
    return arg_parser.parse_args(argv)


def unique(items):
    """Order kept, duplicates removed: the same complex is never searched twice."""
    return list(dict.fromkeys(items))


def main(argv=None):
    args = parse_args(argv)
    bar_state, bar_code, bar_year = args.bar

    try:
        captcha = telegram_captcha()   # checked before the browser opens: missing settings are exit 2
        with open_browser() as driver:
            cases = scrape_by_bar_code(
                driver, args.state, args.district, unique(args.court_complexes), bar_state, bar_code, bar_year,
                skip_details=args.skip_details, captcha=captcha,
            )
    except ScrapeError as e:
        # Already classified (errors.py): the exit code tells the caller how to react
        print(f"Scrape failed ({e.kind}, exit {e.exit_code}): {e}", file=sys.stderr)
        if e.exit_code == 1:
            traceback.print_exception(e, file=sys.stderr)   # a bug: show where (stderr, never stdout)
        return e.exit_code
    except Exception as e:
        # Anything else is a bug in the scraper (e.g. the browser failed to start)
        print(f"Scrape failed (unexpected error, exit 1): {type(e).__name__}: {e}", file=sys.stderr)
        traceback.print_exception(e, file=sys.stderr)
        return 1

    print(json.dumps(cases, indent=2 if args.pretty else None, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
