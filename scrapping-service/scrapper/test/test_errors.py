"""Tests for classify_failure: which exit code each kind of failure gets (no browser)."""
from selenium.common.exceptions import NoSuchElementException, TimeoutException, WebDriverException

from errors import (BlockedError, InvalidInputError, LayoutChangedError, ScrapeError,
                    SiteUnavailableError, classify_failure)

BLOCK_PAGE = "<html><body>Welcome User Search Page not Found here _event_transid=123</body></html>"
NORMAL_PAGE = "<html><body><select id='sess_state_code'></select></body></html>"


def test_block_page_wins_over_everything():
    # When blocked, elements are "missing" and waits "time out", but the cause is the block
    for error in (TimeoutException("t"), NoSuchElementException("n"), RuntimeError("x")):
        result = classify_failure(error, BLOCK_PAGE)
        assert isinstance(result, BlockedError)
        assert result.exit_code == 4


def test_missing_element_means_layout_changed():
    result = classify_failure(NoSuchElementException("no such element: #advname-tabMenu"), NORMAL_PAGE)
    assert isinstance(result, LayoutChangedError)
    assert result.exit_code == 5
    assert "advname-tabMenu" in str(result)


def test_timeout_means_site_unavailable():
    result = classify_failure(TimeoutException(), NORMAL_PAGE)
    assert isinstance(result, SiteUnavailableError)
    assert result.exit_code == 3


def test_network_error_means_site_unavailable():
    error = WebDriverException("unknown error: net::ERR_CONNECTION_TIMED_OUT\n  (Session info: chrome=158)")
    result = classify_failure(error, "")
    assert isinstance(result, SiteUnavailableError)
    assert "ERR_CONNECTION_TIMED_OUT" in str(result)
    assert "Session info" not in str(result)   # only the first, useful line is kept


def test_other_webdriver_error_is_unexpected():
    result = classify_failure(WebDriverException("chrome not reachable"), NORMAL_PAGE)
    assert type(result) is ScrapeError
    assert result.exit_code == 1


def test_bug_is_unexpected():
    result = classify_failure(KeyError("cnr"), NORMAL_PAGE)
    assert type(result) is ScrapeError
    assert "KeyError" in str(result)


def test_already_classified_error_is_kept():
    original = InvalidInputError("No court complex '9999999'")
    assert classify_failure(original, BLOCK_PAGE) is original   # even on a block page
    assert original.exit_code == 2


def test_unreadable_page_source():
    assert isinstance(classify_failure(TimeoutException(), None), SiteUnavailableError)


def test_captcha_not_solved_keeps_its_exit_code():
    from errors import CaptchaNotSolvedError
    original = CaptchaNotSolvedError("no CAPTCHA was entered within 5 minutes")
    assert classify_failure(original, NORMAL_PAGE) is original
    assert original.exit_code == 6
