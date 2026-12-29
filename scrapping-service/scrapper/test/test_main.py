"""Tests for main.py: argument handling and exit codes (no browser is started)."""
import argparse
from contextlib import nullcontext

import pytest

import main as main_module
from errors import (BlockedError, CaptchaNotSolvedError, InvalidInputError, LayoutChangedError,
                    SiteUnavailableError)
from main import main, parse_args, parse_bar_number, parse_cnr_list


def test_parse_bar_number_splits_into_three_boxes():
    assert parse_bar_number("PH/2624/2024") == ("PH", "2624", "2024")


def test_parse_bar_number_trims_spaces():
    assert parse_bar_number(" PH / 2624 / 2024 ") == ("PH", "2624", "2024")


@pytest.mark.parametrize("value", ["PH2624/2024", "PH/2624", "PH//2024", "PH/2624/2024/1", ""])
def test_parse_bar_number_rejects_bad_formats(value):
    with pytest.raises(argparse.ArgumentTypeError):
        parse_bar_number(value)


def test_parse_args_reads_all_options():
    args = parse_args([
        "--state", "Haryana",
        "--district", "Gurugram",
        "--court-complex", "Judicial Complex, Sohna",
        "--bar", "PH/2624/2024",
    ])
    assert args.state == "Haryana"
    assert args.court_complexes == ["Judicial Complex, Sohna"]   # one item: the comma is part of the name
    assert args.bar == ("PH", "2624", "2024")
    assert args.pretty is False


def test_parse_args_exits_with_code_2_on_bad_bar_number():
    with pytest.raises(SystemExit) as exit_info:
        parse_args(["--state", "Haryana", "--district", "Gurugram",
                    "--court-complex", "Judicial Complex, Sohna", "--bar", "PH-2624-2024"])
    assert exit_info.value.code == 2


# ---------- --skip-details ----------

BASE_ARGS = ["--state", "Haryana", "--district", "Gurugram", "--court-complex", "1140025", "--bar", "PH/2624/2024"]


def test_parse_cnr_list_trims_and_uppercases():
    assert parse_cnr_list(" HRGRA00004132026 , hrgra00005482025,") == {"HRGRA00004132026", "HRGRA00005482025"}


def test_parse_cnr_list_rejects_invalid_cnrs():
    with pytest.raises(argparse.ArgumentTypeError, match="HRGRA123"):
        parse_cnr_list("HRGRA00004132026,HRGRA123")


def test_skip_details_defaults_to_empty():
    assert parse_args(BASE_ARGS).skip_details == frozenset()


def test_skip_details_is_parsed():
    args = parse_args(BASE_ARGS + ["--skip-details", "HRGRA00004132026"])
    assert args.skip_details == {"HRGRA00004132026"}


# ---------- exit codes (browser and scrape replaced by fakes) ----------

def run_main_with_failure(monkeypatch, error):
    def failing_scrape(*args, **kwargs):
        raise error
    monkeypatch.setattr(main_module, "open_browser", lambda: nullcontext("fake-driver"))
    monkeypatch.setattr(main_module, "scrape_by_bar_code", failing_scrape)
    return main(BASE_ARGS)


@pytest.mark.parametrize("error, code", [
    (InvalidInputError("No court complex"), 2),
    (SiteUnavailableError("timeout"), 3),
    (BlockedError("block page"), 4),
    (LayoutChangedError("missing #advname-tabMenu"), 5),
    (CaptchaNotSolvedError("no CAPTCHA was entered"), 6),
    (RuntimeError("bug"), 1),
])
def test_main_returns_the_failure_exit_code(monkeypatch, capsys, error, code):
    assert run_main_with_failure(monkeypatch, error) == code
    out, err = capsys.readouterr()
    assert out == ""                       # nothing on stdout: Java must not parse a half result
    assert f"exit {code}" in err


def test_an_unexpected_error_prints_where_it_happened(monkeypatch, capsys):
    assert run_main_with_failure(monkeypatch, AttributeError("'NoneType' object has no attribute 'tag_name'")) == 1
    out, err = capsys.readouterr()
    assert out == ""
    assert "Traceback" in err and "failing_scrape" in err   # the line that failed, for a bug report


def test_main_prints_json_on_success(monkeypatch, capsys):
    monkeypatch.setattr(main_module, "open_browser", lambda: nullcontext("fake-driver"))
    monkeypatch.setattr(main_module, "scrape_by_bar_code",
                        lambda *args, **kwargs: [{"cnr": "HRGRA00004132026", "detailsFetched": True}])
    assert main(BASE_ARGS) == 0
    out, _ = capsys.readouterr()
    assert out.strip() == '[{"cnr": "HRGRA00004132026", "detailsFetched": true}]'


# ---------- several court complexes ----------

def test_court_complex_can_be_repeated_and_keeps_names_with_commas():
    args = parse_args(["--state", "Haryana", "--district", "Gurugram", "--bar", "PH/2624/2024",
                       "--court-complex", "1140024", "--court-complex", "Judicial Complex, Sohna"])
    assert args.court_complexes == ["1140024", "Judicial Complex, Sohna"]


def test_main_passes_every_complex_once_in_order(monkeypatch, capsys):
    seen = {}

    def fake_scrape(driver, state, district, complexes, *args, **kwargs):
        seen["complexes"] = complexes
        return []
    monkeypatch.setattr(main_module, "open_browser", lambda: nullcontext("fake-driver"))
    monkeypatch.setattr(main_module, "scrape_by_bar_code", fake_scrape)

    assert main(["--state", "Haryana", "--district", "Gurugram", "--bar", "PH/2624/2024",
                 "--court-complex", "1140024", "--court-complex", "1140025", "--court-complex", "1140024"]) == 0
    assert seen["complexes"] == ["1140024", "1140025"]     # duplicate dropped, order kept


# ---------- CAPTCHA by Telegram (LA-13) ----------

def test_telegram_mode_without_settings_fails_before_the_browser_opens(monkeypatch, capsys):
    import config
    monkeypatch.setattr(config, "CAPTCHA_MODE", "telegram")
    for name in ("TELEGRAM_BOT_TOKEN", "TELEGRAM_CHAT_ID", "TELEGRAM_ALLOWED_USER_IDS"):
        monkeypatch.delenv(name, raising=False)
    opened = []
    monkeypatch.setattr(main_module, "open_browser", lambda: opened.append(1) or nullcontext("fake-driver"))

    assert main(BASE_ARGS) == 2
    assert opened == []   # no eCourts visit, no CAPTCHA wasted
    out, err = capsys.readouterr()
    assert out == "" and "TELEGRAM_BOT_TOKEN" in err
