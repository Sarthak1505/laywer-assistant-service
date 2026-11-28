"""Tests for normalizer.py, using real values scraped from eCourts
(Judicial Complex, Sohna) so they reflect what the site actually returns."""
import pytest

from normalizer import is_valid_cnr, normalize_date, normalize_name, split_court_and_judge


# ---------- normalize_date ----------

@pytest.mark.parametrize("raw, expected", [
    ("27th November 2026", "2026-11-27"),   # Case Status: Next Hearing Date
    ("08th January 2027", "2027-01-08"),    # ordinal with a leading zero
    ("04th December 2026", "2026-12-04"),
    ("22nd July 2025", "2025-07-22"),
    ("23rd December 2026", "2026-12-23"),
    ("21st August 2026", "2026-08-21"),
    ("17-07-2026", "2026-07-17"),           # Case Details: Filing Date
    ("  17-07-2026  ", "2026-07-17"),       # stray spaces / &nbsp; leftovers
    ("17/07/2026", "2026-07-17"),
])
def test_normalize_date_parses_real_formats(raw, expected):
    assert normalize_date(raw) == expected


@pytest.mark.parametrize("raw", [None, "", "   ", "-", "not a date", "31st February 2026"])
def test_normalize_date_returns_none_for_non_dates(raw):
    # '-' is real: the site shows it for an empty e-Filing Date
    assert normalize_date(raw) is None


# ---------- split_court_and_judge ----------

def test_split_court_and_judge_simple():
    assert split_court_and_judge("2-Civil Judge (Junior Division)") == ("2", "Civil Judge (Junior Division)")


def test_split_court_and_judge_keeps_hyphens_in_title():
    raw = "1-Additional Civil Judge Senior Division- cum- SDJM Sohna"
    assert split_court_and_judge(raw) == ("1", "Additional Civil Judge Senior Division- cum- SDJM Sohna")


def test_split_court_and_judge_handles_leading_space():
    assert split_court_and_judge(" 2-Civil Judge (Junior Division)") == ("2", "Civil Judge (Junior Division)")


def test_split_court_and_judge_without_number():
    assert split_court_and_judge("Civil Judge (Junior Division)") == (None, "Civil Judge (Junior Division)")


@pytest.mark.parametrize("raw", [None, "", "   "])
def test_split_court_and_judge_empty(raw):
    assert split_court_and_judge(raw) == (None, None)


# ---------- normalize_name ----------

def test_normalize_name_uppercases_and_collapses_spaces():
    assert normalize_name("  kamal   sharma ") == "KAMAL SHARMA"


def test_normalize_name_keeps_already_clean_names():
    assert normalize_name("M/S MM ENTERPRISES") == "M/S MM ENTERPRISES"


@pytest.mark.parametrize("raw", [None, "", "   "])
def test_normalize_name_empty(raw):
    assert normalize_name(raw) is None


# ---------- is_valid_cnr ----------

@pytest.mark.parametrize("cnr", ["HRGRA00004132026", "HRGRA10015552025"])
def test_is_valid_cnr_accepts_real_cnrs(cnr):
    assert is_valid_cnr(cnr)


@pytest.mark.parametrize("value", [
    None,
    "",
    "HRGRA0000413202",       # 15 chars, too short
    "HRGRA000041320261",     # 17 chars, too long
    "hrgra00004132026",      # lower case
    "HRGRA00004132026 (Note the CNR number for future reference)",  # raw text from the page
])
def test_is_valid_cnr_rejects_bad_values(value):
    assert not is_valid_cnr(value)
