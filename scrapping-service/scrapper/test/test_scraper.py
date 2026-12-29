"""Tests for scrape_by_bar_code's flow with the browser parts replaced by fakes: one page
load, several complexes in one session, which detail pages get opened, and how failures
are classified."""
import pytest
from selenium.common.exceptions import TimeoutException

import scraper
from errors import BlockedError, InvalidInputError, LayoutChangedError, SiteUnavailableError

CNR_1 = "HRGRA00004132026"
CNR_2 = "HRGRA00005482025"
CNR_3 = "HRGRA10015552025"
CNR_DISTRICT = "HRGR020025732025"

SOHNA = "1140025@6,7@N"
DISTRICT_COURT = "1140024@1,2,3@N"


class FakeDriver:
    page_source = "<html>normal page</html>"


class FakeResultsBox:
    def __init__(self, complex_value, text="  Record not found  "):
        self.complex_value = complex_value
        self.text = text

    def get_attribute(self, name):
        return self.text


def list_row(cnr):
    return {"cnr": cnr, "caseType": "CS", "viewJs": f"viewHistory(1,'{cnr}',6)"}


@pytest.fixture
def fake_site(monkeypatch):
    """Fakes the page, the per-complex search, list parsing and detail pages.
    Records what happened so tests can check the order of events."""
    events = []
    rows_by_complex = {
        SOHNA: [CNR_1, CNR_2, CNR_3],
        DISTRICT_COURT: [CNR_DISTRICT],
    }

    def open_page(driver, state, district, complexes):
        events.append(("open page", tuple(complexes)))
        lookup = {"1140025": SOHNA, "1140024": DISTRICT_COURT}
        return [lookup[c] for c in complexes]

    def search(driver, complex_value, bar_state, bar_code, bar_year, captcha=None):
        events.append(("search", complex_value) if captcha is None else ("search", complex_value, captcha))
        return FakeResultsBox(complex_value)

    def parse(box):
        return [list_row(cnr) for cnr in rows_by_complex[box.complex_value]]

    def open_detail(driver, wait, cnr, view_js):
        events.append(("detail", cnr))
        return {"nextHearingDate": "2026-12-04"}

    monkeypatch.setattr(scraper, "open_search_page", open_page)
    monkeypatch.setattr(scraper, "search_complex", search)
    monkeypatch.setattr(scraper, "parse_results", parse)
    monkeypatch.setattr(scraper, "_open_case_detail", open_detail)
    monkeypatch.setattr(scraper, "WebDriverWait", lambda driver, timeout: None)
    monkeypatch.setattr(scraper.time, "sleep", lambda seconds: events.append(("pause", seconds)))
    return events


def scrape(complexes=("1140025",), skip=frozenset()):
    return scraper.scrape_by_bar_code(FakeDriver(), "Haryana", "Gurugram", list(complexes), "PH", "2624", "2024",
                                      skip_details=skip)


def opened(events):
    return [e[1] for e in events if e[0] == "detail"]


def test_opens_every_case_by_default(fake_site):
    cases = scrape()
    assert opened(fake_site) == [CNR_1, CNR_2, CNR_3]
    assert all(c["detailsFetched"] for c in cases)
    assert all(c["courtComplexCode"] == "1140025" for c in cases)
    assert all("viewJs" not in c for c in cases)


def test_several_complexes_share_one_page_load(fake_site):
    cases = scrape(complexes=("1140024", "1140025"))

    kinds = [e[0] for e in fake_site]
    assert kinds.count("open page") == 1                     # the page is loaded once
    searches = [e[1] for e in fake_site if e[0] == "search"]
    assert searches == [DISTRICT_COURT, SOHNA]               # in the order given
    assert {c["cnr"]: c["courtComplexCode"] for c in cases} == {
        CNR_DISTRICT: "1140024", CNR_1: "1140025", CNR_2: "1140025", CNR_3: "1140025"}


def test_pauses_between_complexes_but_not_before_the_first(fake_site):
    scrape(complexes=("1140024", "1140025"))
    kinds = [e[0] for e in fake_site]
    first_search = kinds.index("search")
    second_search = len(kinds) - 1 - kinds[::-1].index("search")
    assert "pause" not in kinds[:first_search]
    pauses_between = [e for e in fake_site[first_search:second_search] if e[0] == "pause"]
    complex_pauses = [p for p in pauses_between if p[1] >= 20]   # detail pauses are 3-6 s
    assert len(complex_pauses) == 1


def test_skipped_cases_are_listed_but_not_opened(fake_site):
    cases = scrape(skip=frozenset({CNR_2}))
    assert opened(fake_site) == [CNR_1, CNR_3]
    by_cnr = {c["cnr"]: c for c in cases}
    assert set(by_cnr) == {CNR_1, CNR_2, CNR_3}           # the caller still sees every CNR
    assert by_cnr[CNR_2]["detailsFetched"] is False
    assert "nextHearingDate" not in by_cnr[CNR_2]
    assert by_cnr[CNR_1]["detailsFetched"] is True


def test_skipping_everything_opens_nothing(fake_site):
    cases = scrape(skip=frozenset({CNR_1, CNR_2, CNR_3}))
    assert opened(fake_site) == []
    assert len(cases) == 3


def test_record_not_found_returns_empty_list(monkeypatch, fake_site):
    monkeypatch.setattr(scraper, "parse_results", lambda box: [])
    assert scrape() == []


def test_unknown_text_without_a_table_fails_instead_of_returning_no_cases(monkeypatch, fake_site):
    # Never "0 cases" unless eCourts said so: the caller would think every case disappeared
    monkeypatch.setattr(scraper, "search_complex", lambda driver, value, *args: FakeResultsBox(value, "Something went wrong"))
    monkeypatch.setattr(scraper, "parse_results", lambda box: [])
    with pytest.raises(LayoutChangedError, match="Something went wrong"):
        scrape()


def test_unknown_complex_fails_before_any_search(monkeypatch, fake_site):
    def open_page(driver, state, district, complexes):
        raise InvalidInputError("No court complex '9999999' in this district")
    monkeypatch.setattr(scraper, "open_search_page", open_page)

    with pytest.raises(InvalidInputError):
        scrape(complexes=("1140025", "9999999"))
    assert not [e for e in fake_site if e[0] == "search"]   # no CAPTCHA spent


def test_timeout_is_classified_as_site_unavailable(monkeypatch, fake_site):
    def slow_search(*args):
        raise TimeoutException("waiting for advname-tabMenu")
    monkeypatch.setattr(scraper, "search_complex", slow_search)
    with pytest.raises(SiteUnavailableError):
        scrape()


def test_block_page_on_the_second_complex_is_classified_as_blocked(monkeypatch, fake_site):
    driver = FakeDriver()
    calls = []

    def search(driver_, complex_value, *args):
        calls.append(complex_value)
        if len(calls) == 2:
            driver.page_source = "Welcome User Search Page not Found here"
            raise TimeoutException("waiting for advname-tabMenu")
        return FakeResultsBox(complex_value)
    monkeypatch.setattr(scraper, "search_complex", search)

    with pytest.raises(BlockedError):
        scraper.scrape_by_bar_code(driver, "Haryana", "Gurugram", ["1140024", "1140025"], "PH", "2624", "2024")


def test_the_telegram_helper_reaches_every_search(fake_site):
    scraper.scrape_by_bar_code(FakeDriver(), "Haryana", "Gurugram", ["1140024", "1140025"], "PH", "2624", "2024",
                               captcha="telegram")
    assert [e for e in fake_site if e[0] == "search"] == [("search", DISTRICT_COURT, "telegram"),
                                                          ("search", SOHNA, "telegram")]
