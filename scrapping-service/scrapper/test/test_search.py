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


def test_ecourts_server_trouble_in_the_popup_is_site_unavailable():
    # Seen live 28 Dec 2026 right after a CAPTCHA was submitted: retry later, not "bad input"
    from errors import SiteUnavailableError
    with pytest.raises(SiteUnavailableError, match="Connection to server failed") as failure:
        search_outcome("", "Connection to server failed try after some time....")
    assert failure.value.exit_code == 3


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


# ---------- Telegram mode (LA-13) ----------

class FakeCaptchaPage:
    """eCourts' form after the operator's answer is typed and Go clicked. right: the CAPTCHA text
    for each image in turn; a new image (new src) appears after each wrong one, as on eCourts."""

    def __init__(self, *right):
        self.right = list(right)
        self.image = 0
        self.typed = None
        self.submitted = None     # what Go was clicked with
        self.popup_open = False
        self.closed = 0
        page = self

        class Image:
            screenshot_as_png = b"png"

            def get_attribute(self, name):
                return f"securimage_show.php?{page.image}"

        class Field:
            def clear(self):
                page.typed = ""

            def send_keys(self, text):
                page.typed += text

        class Go:
            def click(self):
                page.submitted = page.typed
                page.popup_open = page.typed != page.right[page.image]

        class Results:
            def get_attribute(self, name):
                return "" if page.submitted is None or page.popup_open else "Civil Court ... HRGRA00004132026"

        self.elements = {search.CAPTCHA_IMAGE_ID: Image(), search.CAPTCHA_INPUT_ID: Field(),
                         search.GO_BUTTON_XPATH: Go(), search.RESULTS_BOX_ID: Results()}

    def find_element(self, by, locator):
        return self.elements[locator]

    def execute_script(self, js, *args):
        if js == search.ERROR_POPUP_TEXT_JS:
            return "Invalid Captcha... " if self.popup_open else ""
        if js == search.CLOSE_ERROR_POPUP_JS:
            self.closed += 1
            self.popup_open = False
            self.image += 1           # eCourts shows a new CAPTCHA
            self.submitted = None
        return None


class FakeOperator:
    """Answers each CAPTCHA in turn (None = no reply); records the captions and notes."""

    def __init__(self, *answers):
        self.answers = list(answers)
        self.captions = []
        self.notes = []

    def ask(self, png, caption, wait_sec):
        self.captions.append(caption)
        return self.answers.pop(0)

    def tell(self, text):
        self.notes.append(text)


LABEL = "Judicial Complex, Sohna · PH/2624/2024"


def test_telegram_answer_is_typed_and_go_clicked():
    page, operator = FakeCaptchaPage("ls4uaz"), FakeOperator("ls4uaz")
    search._answer_by_telegram(page, "1140025", operator, LABEL)
    assert page.submitted == "ls4uaz"
    assert operator.captions == [f"{LABEL}\nReply to this photo with the CAPTCHA (5 min)"]


def test_telegram_wrong_answer_closes_the_popup_and_sends_the_new_image():
    page, operator = FakeCaptchaPage("ls4uaz", "crlwl2"), FakeOperator("is4uaz", "crlwl2")
    search._answer_by_telegram(page, "1140025", operator, LABEL)
    assert page.closed == 1 and page.submitted == "crlwl2"
    assert "(wrong, try 2 of 3)" in operator.captions[1]


def test_telegram_three_wrong_answers_fail_with_exit_6_and_tell_the_operator():
    page, operator = FakeCaptchaPage("a", "b", "c"), FakeOperator("x", "y", "z")
    with pytest.raises(CaptchaNotSolvedError, match="wrong CAPTCHA 3 times") as failure:
        search._answer_by_telegram(page, "1140025", operator, LABEL)
    assert failure.value.exit_code == 6
    assert page.closed == 3
    assert operator.notes == [f"{LABEL}: wrong CAPTCHA 3 times, giving up for now (retry later)"]


def test_telegram_no_reply_fails_with_exit_6_without_touching_the_form():
    page = FakeCaptchaPage("ls4uaz")
    with pytest.raises(CaptchaNotSolvedError, match="no reply on Telegram"):
        search._answer_by_telegram(page, "1140025", FakeOperator(None), LABEL)
    assert page.submitted is None


def test_the_popup_is_closed_with_its_own_button_first():
    # eCourts' closeModel() leaves the pop-up drawn in headless Chrome (probe, 28 Dec 2026)
    js = search.CLOSE_ERROR_POPUP_JS
    assert js.index(".btn-close") < js.index("closeModel(")


def test_captcha_mode(monkeypatch):
    monkeypatch.setattr(config, "CAPTCHA_MODE", "browser")
    assert search.telegram_captcha() is None
    monkeypatch.setattr(config, "CAPTCHA_MODE", "sms")
    with pytest.raises(InvalidInputError, match="browser or telegram"):
        search.telegram_captcha()
