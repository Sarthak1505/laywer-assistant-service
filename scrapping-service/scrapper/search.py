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

    # 4. Empty the results box and the old CAPTCHA. Otherwise the wait below would see the
    #    PREVIOUS complex's results straight away and read them as this complex's.
    driver.execute_script(
        "for (const id of arguments) { const e = document.getElementById(id);"
        " if (e) { if ('value' in e) e.value = ''; else e.innerHTML = ''; } }",
        RESULTS_BOX_ID, CAPTCHA_INPUT_ID)

    # 5. The human types the CAPTCHA and clicks Go. The prompt goes to stderr: stdout is JSON only.
    print(f"[{code}] Type the CAPTCHA in the browser and click Go "
          f"(waiting up to {config.CAPTCHA_WAIT_SEC // 60} min)...", file=sys.stderr, flush=True)
    try:
        WebDriverWait(driver, config.CAPTCHA_WAIT_SEC).until(
            lambda d: d.find_element(By.ID, RESULTS_BOX_ID).get_attribute("textContent").strip() != ""
        )
    except TimeoutException as e:
        # The page is fine; a human just didn't finish in time (not "eCourts unavailable")
        raise CaptchaNotSolvedError(f"no CAPTCHA was entered for complex {code} "
                                    f"within {config.CAPTCHA_WAIT_SEC // 60} minutes") from e
    return driver.find_element(By.ID, RESULTS_BOX_ID)
