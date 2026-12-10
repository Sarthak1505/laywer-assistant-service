"""Entry point: scrape one advocate's pending cases from eCourts and print them as JSON.

Usage:
    python main.py --state Haryana --district Gurugram \\
        --court-complex "Judicial Complex, Sohna" --bar PH/2624/2024

stdout    : ONLY the JSON list of cases (so the Java service can parse it)
stderr    : progress messages, the CAPTCHA prompt, and errors
exit code : 0 = success, 1 = scrape failed, 2 = bad arguments (set by argparse)
"""
import argparse
import json
import sys

from browser import open_browser
from scraper import scrape_by_bar_code


def parse_bar_number(value):
    """'PH/2624/2024' -> ('PH', '2624', '2024'), the three boxes on the eCourts form."""
    parts = [part.strip() for part in value.split("/")]
    if len(parts) != 3 or not all(parts):
        raise argparse.ArgumentTypeError(f"expected STATE/CODE/YEAR like PH/2624/2024, got {value!r}")
    return tuple(parts)


def parse_args(argv=None):
    arg_parser = argparse.ArgumentParser(description="Scrape an advocate's pending cases from eCourts.")
    arg_parser.add_argument("--state", required=True, help='exactly as in the dropdown, e.g. "Haryana"')
    arg_parser.add_argument("--district", required=True, help='e.g. "Gurugram"')
    arg_parser.add_argument("--court-complex", required=True,
                            help='complex code (e.g. 1140025, as stored for the lawyer) or name (e.g. "Judicial Complex, Sohna")')
    arg_parser.add_argument("--bar", required=True, type=parse_bar_number,
                            help="bar registration number, e.g. PH/2624/2024")
    arg_parser.add_argument("--pretty", action="store_true", help="indent the JSON (for reading it yourself)")
    return arg_parser.parse_args(argv)


def main(argv=None):
    args = parse_args(argv)
    bar_state, bar_code, bar_year = args.bar

    try:
        with open_browser() as driver:
            cases = scrape_by_bar_code(
                driver, args.state, args.district, args.court_complex, bar_state, bar_code, bar_year
            )
    except Exception as e:
        # Any failure (timeout, site change, block page...) -> message on stderr, exit code 1
        print(f"Scrape failed: {type(e).__name__}: {e}", file=sys.stderr)
        return 1

    print(json.dumps(cases, indent=2 if args.pretty else None, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
