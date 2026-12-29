from contextlib import contextmanager

from selenium import webdriver
from selenium.webdriver.chrome.options import Options

import config


def _chrome_options():
    options = Options()
    if config.HEADLESS:
        options.add_argument("--headless=new")
        options.add_argument(f"--force-device-scale-factor={config.CAPTCHA_SCALE}")
    options.add_argument("--window-size=1280,900")
    return options


@contextmanager
def open_browser():
    driver = webdriver.Chrome(options=_chrome_options())
    try:
        yield driver
    finally:
        driver.quit()
