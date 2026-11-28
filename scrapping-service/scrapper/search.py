import sys

from selenium.webdriver.common.by import By
from selenium.webdriver.support import expected_conditions as EC
from selenium.webdriver.support.select import Select
from selenium.webdriver.support.wait import WebDriverWait

import config


def _wait_for_options(wait, select_id):
    # Wait until the dropdown has more than the "Select..." placeholder option
    wait.until(lambda d: len(Select(d.find_element(By.ID, select_id)).options) > 1)


def _choose(driver, select_id, visible_text):
    Select(driver.find_element(By.ID, select_id)).select_by_visible_text(visible_text)


def search_by_bar_code(driver, state, district, court_complex, bar_state, bar_code, bar_year):
    """Fills the Advocate > Bar Code search and returns the results box element."""
    wait = WebDriverWait(driver, config.WAIT_TIMEOUT_SEC)
    driver.get(config.CASE_STATUS_URL)

    # 1. State -> District -> Court complex (each one loads the next)
    _wait_for_options(wait, "sess_state_code")
    _choose(driver, "sess_state_code", state)

    _wait_for_options(wait, "sess_dist_code")
    _choose(driver, "sess_dist_code", district)

    _wait_for_options(wait, "court_complex_code")
    _choose(driver, "court_complex_code", court_complex)

    # 2. Open the Advocate tab and pick "Bar Code"
    wait.until(EC.element_to_be_clickable((By.ID, "advname-tabMenu"))).click()
    wait.until(EC.element_to_be_clickable((By.ID, "radAdvtBarCode"))).click()

    # 3. Type the bar number
    driver.find_element(By.ID, "adv_bar_state").send_keys(bar_state)
    driver.find_element(By.ID, "adv_bar_code").send_keys(bar_code)
    driver.find_element(By.ID, "adv_bar_year").send_keys(bar_year)

    # 4. CAPTCHA: typed by a human for now.
    # The prompt goes to stderr: input("...") would print it to stdout and break the JSON output.
    print("Type the CAPTCHA in the browser, then press Enter here...", file=sys.stderr, flush=True)
    input()

    # 5. Click Go and wait until the results box has something in it
    driver.find_element(By.CSS_SELECTOR, "button[onclick='submit_adv_name()']").click()
    wait.until(lambda d: d.find_element(By.ID, "res_adv_name").text.strip() != "")
    return driver.find_element(By.ID, "res_adv_name")
