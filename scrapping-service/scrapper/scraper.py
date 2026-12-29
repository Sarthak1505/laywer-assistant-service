"""The whole flow for one lawyer: load the page once, then search each court complex in the
same browser session (one CAPTCHA per search), opening case details as needed."""
import random
import sys
import time

from selenium.webdriver.common.by import By
from selenium.webdriver.support import expected_conditions as EC
from selenium.webdriver.support.wait import WebDriverWait

import config
from errors import LayoutChangedError, classify_failure
from normalizer import is_valid_cnr
from parser import parse_case_detail, parse_results, says_no_records
from search import complex_code_of, open_search_page, search_complex


def _log(message):
    # stderr, not stdout: stdout will carry only the JSON result (main.py)
    print(message, file=sys.stderr)


def _open_case_detail(driver, wait, cnr, view_js):
    # Run the same JavaScript the View link runs (no clicking, so nothing can cover it)
    driver.execute_script(view_js)

    # Wait until the details box shows THIS case, not the previous one
    wait.until(lambda d: cnr in d.find_element(By.ID, "CSAdvName").get_attribute("textContent"))
    detail = parse_case_detail(driver.find_element(By.ID, "CSAdvName"))

    # Back to the list (the Back button's own onclick) and wait until it's visible again
    driver.execute_script("main_back('CSAdvName')")
    wait.until(EC.visibility_of_element_located((By.ID, "dispTable")))
    return detail


def _page_source(driver):
    try:
        return driver.page_source
    except Exception:
        return ""   # the browser itself may be gone; classify without the page


def scrape_by_bar_code(driver, state, district, court_complexes, bar_state, bar_code, bar_year,
                       skip_details=frozenset(), captcha=None):
    """Returns one dict per pending case found, across all the given court complexes.

    court_complexes: list of complex codes or names, searched in order in ONE browser session.
    Every case carries "courtComplexCode" (where it was found) and "detailsFetched".
    skip_details: CNRs whose detail page should NOT be opened (known cases whose hearing hasn't
    happened yet); they still appear in the output with their list data.
    captcha: a TelegramCaptcha in Telegram mode (LA-13); None = a person types it in the browser.

    All or nothing: any failure is raised as an errors.ScrapeError subclass with its own exit code.
    """
    try:
        return _scrape(driver, state, district, court_complexes, bar_state, bar_code, bar_year, skip_details, captcha)
    except Exception as error:
        # Classify NOW, while the browser still shows the page that failed
        raise classify_failure(error, _page_source(driver)) from error


def _scrape(driver, state, district, court_complexes, bar_state, bar_code, bar_year, skip_details, captcha):
    # Validates every complex up front: an unknown one fails before any CAPTCHA is spent
    complex_values = open_search_page(driver, state, district, court_complexes)

    all_cases = []
    for index, complex_value in enumerate(complex_values):
        if index > 0:
            # A person reads one court's list before checking the next; also kinder to eCourts
            pause = random.uniform(*config.COMPLEX_DELAY_SEC)
            _log(f"Pausing {pause:.0f} s before the next court complex...")
            time.sleep(pause)
        all_cases.extend(_scrape_complex(driver, complex_value, bar_state, bar_code, bar_year, skip_details, captcha))
    return all_cases


def _scrape_complex(driver, complex_value, bar_state, bar_code, bar_year, skip_details, captcha):
    code = complex_code_of(complex_value)
    results_box = search_complex(driver, complex_value, bar_state, bar_code, bar_year, captcha)
    cases = parse_results(results_box)
    if not cases:
        # A wrong CAPTCHA never gets here (search_complex reports it). Only eCourts' own
        # "Record not found" means no cases; anything else is unknown and fails loudly,
        # so the caller never mistakes it for "every case disappeared".
        site_says = " ".join(results_box.get_attribute("textContent").split())[:300]
        if not says_no_records(site_says):
            raise LayoutChangedError(f"complex {code}: no results table and no 'Record not found'; "
                                     f"site says: {site_says!r}")
        _log(f"[{code}] Found 0 cases (eCourts: Record not found)")
        return cases

    to_open = [c for c in cases if c["cnr"] not in skip_details]
    _log(f"[{code}] Found {len(cases)} case(s); opening details for {len(to_open)}, "
         f"skipping {len(cases) - len(to_open)} the caller asked to skip")

    wait = WebDriverWait(driver, config.WAIT_TIMEOUT_SEC)
    opened = 0
    for case in cases:
        view_js = case.pop("viewJs")   # internal only, never part of the output
        case["courtComplexCode"] = code
        case["detailsFetched"] = False

        if case["cnr"] in skip_details:
            continue
        if not is_valid_cnr(case["cnr"]) or not view_js:
            # Without a CNR we can't tell when its details have loaded; keep the list data only
            _log(f"[{code}] Skipping details for a row with no valid CNR in its View link")
            continue

        if opened > 0:
            time.sleep(random.uniform(*config.DETAIL_DELAY_SEC))   # be polite to eCourts
        opened += 1
        _log(f"[{code}] Opening {case['cnr']} ({opened}/{len(to_open)})...")
        case.update(_open_case_detail(driver, wait, case["cnr"], view_js))
        case["detailsFetched"] = True

    return cases
