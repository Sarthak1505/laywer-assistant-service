"""Tests for scrape_by_bar_code's flow with the browser parts replaced by fakes:
which detail pages get opened, and how failures are classified."""
import pytest
from selenium.common.exceptions import TimeoutException

import scraper
from errors import BlockedError, SiteUnavailableError

CNR_1 = "HRGRA00004132026"
CNR_2 = "HRGRA00005482025"
CNR_3 = "HRGRA10015552025"


class FakeDriver:
    page_source = "<html>normal page</html>"


class FakeResultsBox:
    def get_attribute(self, name):
        return "  No records found  "


def list_row(cnr):
    return {"cnr": cnr, "caseType": "CS", "viewJs": f"viewHistory(1,'{cnr}',6)"}


@pytest.fixture
def opened(monkeypatch):
    """Fakes search, list parsing and detail pages; records which CNRs were opened."""
    opened_cnrs = []
    monkeypatch.setattr(scraper, "search_by_bar_code", lambda *args: FakeResultsBox())
    monkeypatch.setattr(scraper, "parse_results", lambda box: [list_row(CNR_1), list_row(CNR_2), list_row(CNR_3)])
    monkeypatch.setattr(scraper, "WebDriverWait", lambda driver, timeout: None)
    monkeypatch.setattr(scraper.time, "sleep", lambda seconds: None)   # don't really wait 3-6 s

    def fake_open(driver, wait, cnr, view_js):
        opened_cnrs.append(cnr)
        return {"nextHearingDate": "2026-12-04"}

    monkeypatch.setattr(scraper, "_open_case_detail", fake_open)
    return opened_cnrs


def scrape(skip=frozenset()):
    return scraper.scrape_by_bar_code(FakeDriver(), "Haryana", "Gurugram", "1140025", "PH", "2624", "2024",
                                      skip_details=skip)


def test_opens_every_case_by_default(opened):
    cases = scrape()
    assert opened == [CNR_1, CNR_2, CNR_3]
    assert all(c["detailsFetched"] for c in cases)
    assert all("viewJs" not in c for c in cases)


def test_skipped_cases_are_listed_but_not_opened(opened):
    cases = scrape(skip=frozenset({CNR_2}))
    assert opened == [CNR_1, CNR_3]
    by_cnr = {c["cnr"]: c for c in cases}
    assert set(by_cnr) == {CNR_1, CNR_2, CNR_3}           # the caller still sees every CNR
    assert by_cnr[CNR_2]["detailsFetched"] is False
    assert "nextHearingDate" not in by_cnr[CNR_2]
    assert by_cnr[CNR_1]["detailsFetched"] is True


def test_skipping_everything_opens_nothing(opened):
    cases = scrape(skip=frozenset({CNR_1, CNR_2, CNR_3}))
    assert opened == []
    assert len(cases) == 3


def test_no_results_returns_empty_list(monkeypatch, opened):
    monkeypatch.setattr(scraper, "parse_results", lambda box: [])
    assert scrape() == []


def test_timeout_is_classified_as_site_unavailable(monkeypatch):
    def slow_search(*args):
        raise TimeoutException("waiting for sess_state_code")
    monkeypatch.setattr(scraper, "search_by_bar_code", slow_search)
    with pytest.raises(SiteUnavailableError):
        scrape()


def test_block_page_is_classified_as_blocked(monkeypatch):
    def blocked_search(*args):
        raise TimeoutException("waiting for sess_state_code")
    monkeypatch.setattr(scraper, "search_by_bar_code", blocked_search)
    driver = FakeDriver()
    driver.page_source = "Welcome User Search Page not Found here"
    with pytest.raises(BlockedError):
        scraper.scrape_by_bar_code(driver, "Haryana", "Gurugram", "1140025", "PH", "2624", "2024")
