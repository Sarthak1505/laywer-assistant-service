"""The whole flow for one lawyer: search once (1 CAPTCHA), then open every
case's details in the same session (no extra CAPTCHA)."""
import random
import sys
import time

from selenium.webdriver.common.by import By
from selenium.webdriver.support import expected_conditions as EC
from selenium.webdriver.support.wait import WebDriverWait

import config
from normalizer import is_valid_cnr
from parser import parse_case_detail, parse_results
from search import search_by_bar_code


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


def scrape_by_bar_code(driver, state, district, court_complex, bar_state, bar_code, bar_year):
    """Returns one dict per pending case: list data + detail data."""
    results_box = search_by_bar_code(driver, state, district, court_complex, bar_state, bar_code, bar_year)
    cases = parse_results(results_box)
    _log(f"Found {len(cases)} case(s)")

    wait = WebDriverWait(driver, config.WAIT_TIMEOUT_SEC)
    opened = 0
    for i, case in enumerate(cases):
        view_js = case.pop("viewJs")   # internal only, never part of the output
        if not is_valid_cnr(case["cnr"]) or not view_js:
            # Without a CNR we can't tell when its details have loaded; keep the list data only
            _log(f"Skipping details for row {i + 1}: no valid CNR in its View link")
            continue

        if opened > 0:
            time.sleep(random.uniform(*config.DETAIL_DELAY_SEC))   # be polite to eCourts
        _log(f"Opening {case['cnr']} ({i + 1}/{len(cases)})...")
        case.update(_open_case_detail(driver, wait, case["cnr"], view_js))
        opened += 1

    return cases
