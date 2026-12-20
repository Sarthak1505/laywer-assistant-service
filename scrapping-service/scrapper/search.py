"""Drives the eCourts Case Status page: open it once, then search one court complex after
another in the same session, the way a person checks several courts in one visit."""
import sys

from selenium.common.exceptions import TimeoutException
from selenium.webdriver.common.by import By
from selenium.webdriver.support import expected_conditions as EC
from selenium.webdriver.support.select import Select
from selenium.webdriver.support.wait import WebDriverWait

import config
from errors import CaptchaNotSolvedError, InvalidInputError

RESULTS_BOX_ID = "res_adv_name"
CAPTCHA_INPUT_ID = "adv_captcha_code"

# What a search can end in, read from the page after Go (see search_outcome)
ANSWERED = "answered"            # the results box was filled: a table, or "Record not found"
WRONG_CAPTCHA = "wrong captcha"  # eCourts' pop-up said "Invalid Captcha..."

# eCourts shows validation errors in a pop-up (#validateError), not in the results box.
# Its text stays in the page after it's closed, so only a VISIBLE pop-up counts.
ERROR_POPUP_TEXT_JS = """
const popup = document.getElementById('validateError');
if (!popup || !(popup.classList.contains('show') || getComputedStyle(popup).display !== 'none')) return '';
const message = popup.querySelector('.alert-danger-cust');
return message ? message.textContent : '';
"""
CLOSE_ERROR_POPUP_JS = """
if (typeof closeModel === 'function') { closeModel({modal_id: 'validateError'}); }
else { const close = document.querySelector('#validateError .btn-close'); if (close) close.click(); }
"""


def _wait_for_options(wait, select_id):
    # Wait until the dropdown has more than the "Select..." placeholder option
    wait.until(lambda d: len(Select(d.find_element(By.ID, select_id)).options) > 1)


def _choose(driver, select_id, visible_text):
    Select(driver.find_element(By.ID, select_id)).select_by_visible_text(visible_text)


def complex_code_of(option_value):
    """'1140025@6,7@N' -> '1140025'. A court complex option's value starts with its code,
    followed by the establishment codes inside it (6 and 7 for Sohna)."""
    return option_value.split("@", 1)[0].strip()


def find_complex_option(options, wanted):
    """options: [(value, visible_text), ...] from the dropdown. wanted: a complex code
    ('1140025') or its visible name ('Judicial Complex, Sohna').
    Returns the matching option's value, or None."""
    wanted = wanted.strip()
    for value, text in options:
        if value and (complex_code_of(value) == wanted or text.strip() == wanted):
            return value
    return None


def resolve_complexes(options, wanted_list):
    """Maps every requested complex (code or name) to its dropdown option value, in order.
    Raises InvalidInputError naming ALL unknown ones, so a typo fails before any CAPTCHA."""
    resolved, missing = [], []
    for wanted in wanted_list:
        value = find_complex_option(options, wanted)
        if value:
            resolved.append(value)
        else:
            missing.append(wanted)
    if missing:
        available = ", ".join(f"{complex_code_of(v)} = {t.strip()}" for v, t in options if v)
        raise InvalidInputError(f"No court complex {', '.join(repr(m) for m in missing)} in this district. "
                                f"Available: {available}")
    return resolved


def _complex_options(driver):
    select = Select(driver.find_element(By.ID, "court_complex_code"))
    return [(o.get_attribute("value") or "", o.get_attribute("textContent") or "") for o in select.options]


def open_search_page(driver, state, district, court_complexes):
    """Loads the page ONCE, selects state and district, and checks the requested complexes.
    Returns their dropdown option values (e.g. '1140025@6,7@N'), in the order given."""
    wait = WebDriverWait(driver, config.WAIT_TIMEOUT_SEC)
    driver.get(config.CASE_STATUS_URL)

    # State -> District (each one loads the next dropdown)
    _wait_for_options(wait, "sess_state_code")
    _choose(driver, "sess_state_code", state)
    _wait_for_options(wait, "sess_dist_code")
    _choose(driver, "sess_dist_code", district)
    _wait_for_options(wait, "court_complex_code")

    return resolve_complexes(_complex_options(driver), court_complexes)


def search_outcome(results_text, popup_text):
    """What the page shows after Go: ANSWERED, WRONG_CAPTCHA, or None (nothing yet, keep waiting).

    results_text: the results box's text. popup_text: the VISIBLE error pop-up's text ("" if none).
    A pop-up about anything other than the CAPTCHA (e.g. a missing bar number) is our bad input.
    Pure function (no browser), tested in test/test_search.py.
    """
    popup = " ".join((popup_text or "").split())
    if popup:
        if "captcha" in popup.lower():
            return WRONG_CAPTCHA
        raise InvalidInputError(f"eCourts rejected the search: {popup}")
    if (results_text or "").strip():
        return ANSWERED
    return None


def _results_text(driver):
    return driver.find_element(By.ID, RESULTS_BOX_ID).get_attribute("textContent") or ""


def _popup_text(driver):
    return driver.execute_script(ERROR_POPUP_TEXT_JS) or ""


def _close_error_popup(driver):
    driver.execute_script(CLOSE_ERROR_POPUP_JS)
    # Wait until it's gone, or the next check would count the same wrong CAPTCHA twice
    WebDriverWait(driver, config.WAIT_TIMEOUT_SEC).until(lambda d: not _popup_text(d))


def _type_into(driver, element_id, text):
    field = driver.find_element(By.ID, element_id)
    field.clear()               # the form may still hold the previous complex's values
    field.send_keys(text)


def search_complex(driver, complex_value, bar_state, bar_code, bar_year):
    """Searches ONE complex on the already-open page and returns the results box element.

    complex_value: the dropdown option value from open_search_page ('1140025@6,7@N').
    The human types the CAPTCHA and clicks Go; nothing is read from the terminal.
    """
    wait = WebDriverWait(driver, config.WAIT_TIMEOUT_SEC)
    code = complex_code_of(complex_value)

    # 1. Pick the complex in the dropdown (no page reload)
    Select(driver.find_element(By.ID, "court_complex_code")).select_by_value(complex_value)

    # 2. Advocate tab -> Bar Code. Clicked every time: choosing a complex can reset the tabs.
    wait.until(EC.element_to_be_clickable((By.ID, "advname-tabMenu"))).click()
    wait.until(EC.element_to_be_clickable((By.ID, "radAdvtBarCode"))).click()

    # 3. The bar number (cleared first, so the previous search's text isn't appended to)
    _type_into(driver, "adv_bar_state", bar_state)
    _type_into(driver, "adv_bar_code", bar_code)
    _type_into(driver, "adv_bar_year", bar_year)

    # 4. Empty the results box and the old CAPTCHA, and close a leftover error pop-up. Otherwise
    #    the wait below would see the PREVIOUS complex's results straight away and read them as this complex's.
    driver.execute_script(
        "for (const id of arguments) { const e = document.getElementById(id);"
        " if (e) { if ('value' in e) e.value = ''; else e.innerHTML = ''; } }",
        RESULTS_BOX_ID, CAPTCHA_INPUT_ID)
    if _popup_text(driver):
        _close_error_popup(driver)

    # 5. The human types the CAPTCHA and clicks Go; a wrong one can be retyped (eCourts shows a new image)
    _wait_for_answer(driver, code)
    return driver.find_element(By.ID, RESULTS_BOX_ID)


def _wait_for_answer(driver, code):
    """Waits until eCourts answers the search. A wrong CAPTCHA is reported as such (never as
    "no cases") and the human may try again, up to config.CAPTCHA_ATTEMPTS times.
    Prompts go to stderr: stdout is JSON only."""
    minutes = config.CAPTCHA_WAIT_SEC // 60
    print(f"[{code}] Type the CAPTCHA in the browser and click Go (waiting up to {minutes} min)...",
          file=sys.stderr, flush=True)
    for attempt in range(1, config.CAPTCHA_ATTEMPTS + 1):
        try:
            outcome = WebDriverWait(driver, config.CAPTCHA_WAIT_SEC).until(
                lambda d: search_outcome(_results_text(d), _popup_text(d)))
        except TimeoutException as e:
            # The page is fine; a human just didn't finish in time (not "eCourts unavailable")
            raise CaptchaNotSolvedError(f"no CAPTCHA was entered for complex {code} within {minutes} minutes") from e
        if outcome == ANSWERED:
            return

        _close_error_popup(driver)
        if attempt == config.CAPTCHA_ATTEMPTS:
            raise CaptchaNotSolvedError(f"wrong CAPTCHA {attempt} times for complex {code}")
        print(f"[{code}] eCourts says the CAPTCHA was wrong ({attempt} of {config.CAPTCHA_ATTEMPTS}). "
              f"Type the new one and click Go...", file=sys.stderr, flush=True)
