"""Tests for main.py's argument handling (no browser is started)."""
import argparse

import pytest

from main import parse_args, parse_bar_number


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
