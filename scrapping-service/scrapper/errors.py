"""Failure types the scraper reports, each with its own exit code, so the caller
(lawyer-service) can react differently: retry later, stop everything, or alert a developer.

    0  success                  (main.py)
    1  unexpected error (a bug) (ScrapeError)
    2  bad input                (argparse, InvalidInputError)
    3  eCourts down or too slow (SiteUnavailableError)  -> retry later with backoff
    4  our IP is blocked        (BlockedError)          -> pause ALL scraping for hours
    5  page layout changed      (LayoutChangedError)    -> don't retry; fix the scraper
    6  CAPTCHA not solved       (CaptchaNotSolvedError) -> nobody typed it in time, or it was wrong
                                                          config.CAPTCHA_ATTEMPTS times; ask the operator, retry
"""
from selenium.common.exceptions import NoSuchElementException, TimeoutException, WebDriverException

# Text of the firewall page eCourts serves (with HTTP 405) to a blocked IP
BLOCK_PAGE_MARKER = "Search Page not Found here"


class ScrapeError(Exception):
    exit_code = 1
    kind = "unexpected error"


class InvalidInputError(ScrapeError):
    exit_code = 2
    kind = "bad input"


class SiteUnavailableError(ScrapeError):
    exit_code = 3
    kind = "eCourts unavailable"


class BlockedError(ScrapeError):
    exit_code = 4
    kind = "blocked by eCourts"


class LayoutChangedError(ScrapeError):
    exit_code = 5
    kind = "page layout changed"


class CaptchaNotSolvedError(ScrapeError):
    exit_code = 6
    kind = "CAPTCHA not solved"


def classify_failure(error, page_source):
    """Turns a low-level Selenium error into one of the types above.

    page_source: the HTML of the page when it failed ("" if it couldn't be read).
    Pure function (no browser), so every rule is tested in test/test_errors.py.
    """
    if isinstance(error, ScrapeError):
        return error   # already classified where it happened

    # Checked first: when blocked, every element is "missing" and every wait "times out",
    # but the real cause is the block page.
    if BLOCK_PAGE_MARKER in (page_source or ""):
        return BlockedError("eCourts served its block page ('Search Page not Found here'); "
                            "pause scraping from this IP for a few hours")

    if isinstance(error, NoSuchElementException):
        return LayoutChangedError(f"an element the scraper relies on is missing: {_first_line(error)}")

    if isinstance(error, TimeoutException):
        return SiteUnavailableError(f"eCourts did not respond in time: {_first_line(error) or 'timeout'}")

    if isinstance(error, WebDriverException) and "net::ERR_" in str(error):
        return SiteUnavailableError(f"could not reach eCourts: {_first_line(error)}")

    return ScrapeError(f"{type(error).__name__}: {_first_line(error)}")


def _first_line(error):
    # Selenium messages end with a long driver stack trace; the first line is the useful part
    text = getattr(error, "msg", None) or str(error)
    return text.strip().splitlines()[0] if text.strip() else ""
