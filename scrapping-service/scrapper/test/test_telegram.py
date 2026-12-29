"""Tests for asking the operator on Telegram (LA-13), with a fake Telegram: no network."""
import urllib.error

import pytest

import telegram
from errors import CaptchaNotSolvedError, InvalidInputError
from telegram import TelegramCaptcha, answer_from, normalize_answer, parse_user_ids

OPERATOR = 1009986216
STRANGER = 555
PHOTO_ID = 8


def reply(update_id, text, to=PHOTO_ID, sender=OPERATOR):
    message = {"message_id": 100 + update_id, "from": {"id": sender}, "text": text}
    if to is not None:
        message["reply_to_message"] = {"message_id": to}
    return {"update_id": update_id, "message": message}


# ---------- which message counts as the answer ----------

def test_a_reply_to_the_photo_from_the_operator_is_the_answer():
    assert answer_from(reply(1, "ls4uaz"), PHOTO_ID, {OPERATOR}) == "ls4uaz"


@pytest.mark.parametrize("update", [
    reply(1, "ls4uaz", to=None),               # a plain message, not a reply
    reply(1, "ls4uaz", to=7),                  # a reply to an older photo
    reply(1, "ls4uaz", sender=STRANGER),       # someone else in the group
    reply(1, "   "),                           # empty
    {"update_id": 1, "edited_message": {}},    # not a new message at all
])
def test_anything_else_is_ignored(update):
    assert answer_from(update, PHOTO_ID, {OPERATOR}) is None


@pytest.mark.parametrize("text, answer", [
    ("ls4uaz", "ls4uaz"),
    ("Ls4uaz", "ls4uaz"),        # the phone capitalised the first letter
    (" ls4 uaz \n", "ls4uaz"),   # stray spaces
    ("", None),
    (None, None),                # a sticker or photo has no text
])
def test_normalize_answer(text, answer):
    assert normalize_answer(text) == answer


def test_parse_user_ids():
    assert parse_user_ids("1009986216, 6007246503,") == {1009986216, 6007246503}
    assert parse_user_ids("") == set()
    with pytest.raises(InvalidInputError, match="comma-separated numbers"):
        parse_user_ids("me")


# ---------- settings ----------

def test_missing_settings_are_bad_input_naming_each_one(monkeypatch):
    monkeypatch.setenv("TELEGRAM_BOT_TOKEN", "123:abc")
    monkeypatch.delenv("TELEGRAM_CHAT_ID", raising=False)
    monkeypatch.setenv("TELEGRAM_ALLOWED_USER_IDS", "")
    with pytest.raises(InvalidInputError, match="TELEGRAM_CHAT_ID, TELEGRAM_ALLOWED_USER_IDS") as failure:
        TelegramCaptcha.from_env()
    assert failure.value.exit_code == 2


def test_settings_from_the_environment(monkeypatch):
    monkeypatch.setenv("TELEGRAM_BOT_TOKEN", "123:abc")
    monkeypatch.setenv("TELEGRAM_CHAT_ID", "1009986216")
    monkeypatch.setenv("TELEGRAM_ALLOWED_USER_IDS", "1009986216")
    client = TelegramCaptcha.from_env()
    assert (client.chat_id, client.allowed_user_ids) == ("1009986216", {OPERATOR})


# ---------- the round trip ----------

class FakeTelegram:
    """waiting: updates already there before the photo is sent. polls: what each later getUpdates
    returns (then nothing). Records every call."""

    def __init__(self, waiting=(), polls=()):
        self.waiting = list(waiting)
        self.polls = [list(p) for p in polls]
        self.calls = []

    def __call__(self, method, fields, files):
        self.calls.append((method, dict(fields), files))
        if method == "sendPhoto":
            return {"message_id": PHOTO_ID}
        if method == "sendMessage":
            return {"message_id": 99}
        if fields.get("timeout") == 0 and "offset" not in fields:
            return self.waiting
        return self.polls.pop(0) if self.polls else []


def client(fake):
    return TelegramCaptcha("123:abc", "1009986216", {OPERATOR}, post=fake)


def test_sends_the_image_and_returns_the_reply_to_it():
    fake = FakeTelegram(polls=[[reply(11, "hi", to=None), reply(12, "x", sender=STRANGER)], [reply(13, " Ls4uaz ")]])
    assert client(fake).ask(b"png", "Judicial Complex, Sohna · PH/2624/2024", 60) == "ls4uaz"

    photo = next(c for c in fake.calls if c[0] == "sendPhoto")
    assert photo[1] == {"chat_id": "1009986216", "caption": "Judicial Complex, Sohna · PH/2624/2024"}
    assert photo[2] == {"photo": ("captcha.png", b"png")}


def test_replies_waiting_from_before_are_skipped():
    fake = FakeTelegram(waiting=[reply(5, "old answer")], polls=[[reply(6, "new1")]])
    assert client(fake).ask(b"png", "caption", 60) == "new1"
    first_poll = next(c for c in fake.calls if c[0] == "getUpdates" and "offset" in c[1])
    assert first_poll[1]["offset"] == 6   # starts after everything that was already waiting


def test_each_poll_confirms_the_updates_already_read():
    fake = FakeTelegram(polls=[[reply(11, "hi", to=None)], [reply(12, "abc12")]])
    client(fake).ask(b"png", "caption", 60)
    offsets = [c[1]["offset"] for c in fake.calls if c[0] == "getUpdates" and "offset" in c[1]]
    assert offsets == [0, 12]


def test_no_reply_in_time_is_none(monkeypatch):
    clock = iter([0, 0, 31, 61, 100])
    monkeypatch.setattr(telegram.time, "monotonic", lambda: next(clock))
    assert client(FakeTelegram()).ask(b"png", "caption", 60) is None


def test_a_telegram_outage_is_captcha_not_solved_and_never_shows_the_token():
    def down(method, fields, files):
        raise urllib.error.URLError("Telegram getUpdates answered HTTP 502")
    with pytest.raises(CaptchaNotSolvedError, match="couldn't ask the operator") as failure:
        client(down).ask(b"png", "caption", 60)
    assert failure.value.exit_code == 6
    assert "123:abc" not in str(failure.value)


def test_tell_never_fails_the_scrape():
    def down(method, fields, files):
        raise urllib.error.URLError("down")
    client(down).tell("wrong 3 times")   # no exception
