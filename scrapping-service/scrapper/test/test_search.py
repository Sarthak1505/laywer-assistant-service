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


# ---------- what the page shows after Go (texts copied from eCourts, 20 Dec 2026) ----------

from errors import CaptchaNotSolvedError  # noqa: E402
import config  # noqa: E402
import search  # noqa: E402
from search import ANSWERED, WRONG_CAPTCHA, search_outcome  # noqa: E402


@pytest.mark.parametrize("results_text, popup_text, outcome", [
    ("", "", None),                                       # nothing yet: keep waiting
    ("  \n ", "", None),
    ("", "Invalid Captcha... ", WRONG_CAPTCHA),           # the pop-up, results box empty
    ("Record not found", "", ANSWERED),                   # a real empty result is still an answer
    ("Civil Court ... HRGRA00004132026 ...", "", ANSWERED),
    ("Record not found", "Invalid Captcha...", WRONG_CAPTCHA),   # a visible pop-up wins
])
def test_search_outcome(results_text, popup_text, outcome):
    assert search_outcome(results_text, popup_text) == outcome


def test_a_popup_about_something_else_is_bad_input():
    with pytest.raises(InvalidInputError, match="Enter Bar Code"):
        search_outcome("", "Enter Bar Code")


class FakePage:
    """The results box and error pop-up after each click on Go. answers: one per attempt,
    "wrong" (pop-up) or "found" (results). A closed pop-up stays closed until the human clicks
    Go again (modelled as: the next time the results box is read)."""

    def __init__(self, *answers):
        self.answers = list(answers)
        self.attempt = 0
        self.closed = 0
        self.popup_open = True

    def _answer(self):
        return self.answers[self.attempt] if self.attempt < len(self.answers) else None

    def find_element(self, by, element_id):
        page = self
        self.popup_open = True   # the human clicked Go for this attempt

        class Box:
            def get_attribute(self, name):
                return "Civil Court ... HRGRA00004132026" if page._answer() == "found" else ""
        return Box()

    def execute_script(self, js, *args):
        if js == search.ERROR_POPUP_TEXT_JS:
            return "Invalid Captcha... " if self.popup_open and self._answer() == "wrong" else ""
        if js == search.CLOSE_ERROR_POPUP_JS:
            self.closed += 1
            self.attempt += 1
            self.popup_open = False
        return None


def test_a_wrong_captcha_can_be_retyped(capsys):
    page = FakePage("wrong", "found")
    search._wait_for_answer(page, "1140025")
    assert page.closed == 1
    assert "CAPTCHA was wrong (1 of 3)" in capsys.readouterr().err


def test_three_wrong_captchas_fail_with_exit_6():
    page = FakePage("wrong", "wrong", "wrong", "found")
    with pytest.raises(CaptchaNotSolvedError, match="wrong CAPTCHA 3 times") as failure:
        search._wait_for_answer(page, "1140025")
    assert failure.value.exit_code == 6
    assert page.closed == 3   # the last pop-up is closed too, nothing left over


def test_no_captcha_typed_in_time_fails_with_exit_6(monkeypatch):
    monkeypatch.setattr(config, "CAPTCHA_WAIT_SEC", 0)
    with pytest.raises(CaptchaNotSolvedError, match="no CAPTCHA was entered"):
        search._wait_for_answer(FakePage(), "1140025")
