"""Cleans up the inconsistent text ecourts.gov.in returns, so the rest of the
app gets one predictable format (HLD scraper principle P3: be adaptable).

Pure functions only: no Selenium, no network. That makes them fast and easy
to test against real strings copied from the site.
"""
import re
from datetime import datetime

# Real eCourts CNRs, e.g. HRGRA00004132026:
#   HR (state) + GR (district) + A0 (court code, can contain a letter)
#   + 000413 (serial) + 2026 (year)
CNR_PATTERN = re.compile(r"[A-Z]{4}[A-Z0-9]{2}\d{10}")

# "27th" -> "27", "08th" -> "08", "22nd" -> "22", "1st" -> "1"
_ORDINAL_SUFFIX = re.compile(r"(\d+)(st|nd|rd|th)\b", re.IGNORECASE)

_WHITESPACE = re.compile(r"\s+")

# Formats seen on eCourts pages, tried in order
_DATE_FORMATS = (
    "%d %B %Y",   # 27 November 2026  (Case Status table, after removing "th")
    "%d-%m-%Y",   # 17-07-2026        (Case Details table, history table)
    "%d/%m/%Y",   # 17/07/2026        (used by some other court portals)
)


def normalize_date(raw):
    """'27th November 2026' or '17-07-2026' -> '2026-11-27' / '2026-07-17'.

    Returns an ISO date string (what Java's LocalDate.parse expects), or None
    if the text isn't a date we recognise (e.g. '-' or '').
    """
    if raw is None:
        return None
    text = _ORDINAL_SUFFIX.sub(r"\1", raw.strip())
    text = _WHITESPACE.sub(" ", text)
    if not text:
        return None

    for fmt in _DATE_FORMATS:
        try:
            return datetime.strptime(text, fmt).date().isoformat()
        except ValueError:
            continue   # not this format, try the next one
    return None


def split_court_and_judge(raw):
    """'2-Civil Judge (Junior Division)' -> ('2', 'Civil Judge (Junior Division)').

    Splits on the FIRST '-' only, because judge titles can contain more
    hyphens: '1-Additional Civil Judge Senior Division- cum- SDJM Sohna'.
    Returns (None, judge) when there is no leading court number.
    """
    if raw is None or not raw.strip():
        return None, None
    text = raw.strip()

    number, sep, judge = text.partition("-")
    if sep and number.strip().isdigit():
        return number.strip(), judge.strip()
    return None, text


def normalize_name(raw):
    """'  kamal   sharma ' -> 'KAMAL SHARMA'.

    Collapses repeated spaces and upper-cases, so the same party always looks
    the same (eCourts mixes 'kamal sharma' and 'PRITAM YADAV'). Pretty display
    casing for WhatsApp messages is a separate concern, done later.
    """
    if raw is None:
        return None
    text = _WHITESPACE.sub(" ", raw).strip()
    return text.upper() or None


def is_valid_cnr(value):
    """True only for a complete 16-character CNR like 'HRGRA00004132026'."""
    return bool(value) and CNR_PATTERN.fullmatch(value) is not None
