"""Tests for main.py: argument handling and exit codes (no browser is started)."""
import argparse
from contextlib import nullcontext

import pytest

import main as main_module
from errors import BlockedError, InvalidInputError, LayoutChangedError, SiteUnavailableError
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
    assert args.court_complex == "Judicial Complex, Sohna"   # --court-complex -> court_complex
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
    (RuntimeError("bug"), 1),
])
def test_main_returns_the_failure_exit_code(monkeypatch, capsys, error, code):
    assert run_main_with_failure(monkeypatch, error) == code
    out, err = capsys.readouterr()
    assert out == ""                       # nothing on stdout: Java must not parse a half result
    assert f"exit {code}" in err


def test_main_prints_json_on_success(monkeypatch, capsys):
    monkeypatch.setattr(main_module, "open_browser", lambda: nullcontext("fake-driver"))
    monkeypatch.setattr(main_module, "scrape_by_bar_code",
                        lambda *args, **kwargs: [{"cnr": "HRGRA00004132026", "detailsFetched": True}])
    assert main(BASE_ARGS) == 0
    out, _ = capsys.readouterr()
    assert out.strip() == '[{"cnr": "HRGRA00004132026", "detailsFetched": true}]'
