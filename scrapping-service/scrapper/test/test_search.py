"""Tests for choosing the court complex (no browser): the option values and names
are copied from the real Gurugram dropdown."""
import pytest

from errors import InvalidInputError
from search import complex_code_of, find_complex_option, resolve_complexes

GURUGRAM_OPTIONS = [
    ("", "Select court complex"),
    ("1140024@1,2,3@N", "District Court, Gurugram"),
    ("1140025@6,7@N", "Judicial Complex, Sohna"),
    ("1140026@4,5@N", "Judicial Complex, Pataudi"),
]


@pytest.mark.parametrize("value, code", [
    ("1140025@6,7@N", "1140025"),
    ("1140024@1,2,3@N", "1140024"),
    ("1140025", "1140025"),       # no '@' at all
    ("", ""),                     # the "Select court complex" placeholder
])
def test_complex_code_of(value, code):
    assert complex_code_of(value) == code


def test_find_complex_option_by_code():
    assert find_complex_option(GURUGRAM_OPTIONS, "1140025") == "1140025@6,7@N"


def test_find_complex_option_by_name():
    assert find_complex_option(GURUGRAM_OPTIONS, "Judicial Complex, Sohna") == "1140025@6,7@N"


def test_find_complex_option_trims_spaces():
    assert find_complex_option(GURUGRAM_OPTIONS, " 1140026 ") == "1140026@4,5@N"


def test_find_complex_option_does_not_match_partial_code():
    # "114002" is a prefix of every code; it must not pick one of them
    assert find_complex_option(GURUGRAM_OPTIONS, "114002") is None


def test_find_complex_option_never_picks_the_placeholder():
    assert find_complex_option(GURUGRAM_OPTIONS, "") is None


def test_find_complex_option_unknown():
    assert find_complex_option(GURUGRAM_OPTIONS, "9999999") is None


# ---------- resolving several complexes up front ----------

def test_resolve_complexes_by_code_and_name_in_order():
    assert resolve_complexes(GURUGRAM_OPTIONS, ["1140026", "Judicial Complex, Sohna"]) == ["1140026@4,5@N", "1140025@6,7@N"]


def test_resolve_complexes_names_every_unknown_one():
    with pytest.raises(InvalidInputError) as error:
        resolve_complexes(GURUGRAM_OPTIONS, ["1140025", "9999999", "Old Court"])
    message = str(error.value)
    assert "'9999999'" in message and "'Old Court'" in message
    assert "1140024 = District Court, Gurugram" in message     # lists what is available
