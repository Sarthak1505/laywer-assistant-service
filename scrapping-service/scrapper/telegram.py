"""Asks the operator for a CAPTCHA on Telegram (LA-13): send the image, wait for a reply to it.

Settings come from the environment (never from the repo):
    TELEGRAM_BOT_TOKEN          the bot's token from @BotFather (a secret)
    TELEGRAM_CHAT_ID            where CAPTCHAs are sent: the operator's private chat, or a group
    TELEGRAM_ALLOWED_USER_IDS   who may answer, comma-separated user ids (from.id)

Only a REPLY to the photo we just sent, from an allowed user, counts as the answer. An old reply,
a plain message, or someone else in a group can never be typed into eCourts.
Standard library only (urllib): two HTTP calls don't need a dependency.
"""
import json
import os
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

from errors import CaptchaNotSolvedError, InvalidInputError

API_URL = "https://api.telegram.org/bot{token}/{method}"
POLL_SEC = 30   # long poll: Telegram holds getUpdates open until a message arrives or this passes


def answer_from(update, photo_message_id, allowed_user_ids):
    """The CAPTCHA answer in this update, or None if it isn't one we accept.
    Pure function (no network), tested in test/test_telegram.py."""
    message = update.get("message") or {}
    replied_to = (message.get("reply_to_message") or {}).get("message_id")
    sender = (message.get("from") or {}).get("id")
    if replied_to != photo_message_id or sender not in allowed_user_ids:
        return None
    return normalize_answer(message.get("text"))


def normalize_answer(text):
    """' Ls4 uaz ' -> 'ls4uaz'. eCourts CAPTCHAs are lowercase letters and digits; phones
    capitalise the first letter and sometimes add spaces. None for an empty reply (a sticker)."""
    answer = "".join((text or "").split()).lower()
    return answer or None


def parse_user_ids(value):
    """'1009986216, 6007246503' -> {1009986216, 6007246503}."""
    try:
        return {int(item) for item in (value or "").split(",") if item.strip()}
    except ValueError as e:
        raise InvalidInputError(f"TELEGRAM_ALLOWED_USER_IDS must be comma-separated numbers, got {value!r}") from e


class TelegramCaptcha:
    """post(method, fields, files) -> the API's "result". Injected so tests need no network."""

    def __init__(self, token, chat_id, allowed_user_ids, post=None):
        self.token = token
        self.chat_id = chat_id
        self.allowed_user_ids = allowed_user_ids
        self._post = post or self._http_post

    @classmethod
    def from_env(cls):
        token = os.environ.get("TELEGRAM_BOT_TOKEN", "").strip()
        chat_id = os.environ.get("TELEGRAM_CHAT_ID", "").strip()
        allowed = parse_user_ids(os.environ.get("TELEGRAM_ALLOWED_USER_IDS"))
        missing = [name for name, value in (("TELEGRAM_BOT_TOKEN", token), ("TELEGRAM_CHAT_ID", chat_id),
                                            ("TELEGRAM_ALLOWED_USER_IDS", allowed)) if not value]
        if missing:
            raise InvalidInputError(f"CAPTCHA_MODE=telegram needs {', '.join(missing)} in the environment")
        return cls(token, chat_id, allowed)

    def ask(self, png, caption, wait_sec):
        """Sends the CAPTCHA image and returns the operator's answer, or None if none came in
        wait_sec. A Telegram outage is CaptchaNotSolvedError (exit 6): the job retries later."""
        try:
            offset = self._skip_waiting_updates()
            photo_id = self._post("sendPhoto", {"chat_id": self.chat_id, "caption": caption},
                                  {"photo": ("captcha.png", png)})["message_id"]
            return self._wait_for_answer(photo_id, offset, wait_sec)
        except (urllib.error.URLError, TimeoutError, OSError, KeyError, ValueError) as e:
            raise CaptchaNotSolvedError(f"couldn't ask the operator on Telegram: {e}") from e

    def tell(self, text):
        """A short note to the operator (e.g. a wrong CAPTCHA). Never fails the scrape."""
        try:
            self._post("sendMessage", {"chat_id": self.chat_id, "text": text}, None)
        except Exception:
            pass

    def _skip_waiting_updates(self):
        """Everything already waiting is older than this CAPTCHA: start after it."""
        updates = self._post("getUpdates", {"timeout": 0}, None)
        return updates[-1]["update_id"] + 1 if updates else 0

    def _wait_for_answer(self, photo_id, offset, wait_sec):
        deadline = time.monotonic() + wait_sec
        while (remaining := deadline - time.monotonic()) > 0:
            poll = max(0, min(POLL_SEC, int(remaining)))
            for update in self._post("getUpdates", {"offset": offset, "timeout": poll}, None):
                offset = update["update_id"] + 1   # confirmed: Telegram won't send it again
                answer = answer_from(update, photo_id, self.allowed_user_ids)
                if answer:
                    return answer
        return None

    def _http_post(self, method, fields, files):
        url = API_URL.format(token=self.token, method=method)
        if files:
            body, content_type = _multipart(fields, files)
        else:
            body, content_type = urllib.parse.urlencode(fields).encode(), "application/x-www-form-urlencoded"
        request = urllib.request.Request(url, data=body, headers={"Content-Type": content_type})
        timeout = int(fields.get("timeout", 0)) + 15
        try:
            with urllib.request.urlopen(request, timeout=timeout) as response:
                reply = json.load(response)
        except urllib.error.HTTPError as e:
            # The URL holds the token: never put it in a message
            raise urllib.error.URLError(f"Telegram {method} answered HTTP {e.code}") from None
        if not reply.get("ok"):
            raise urllib.error.URLError(f"Telegram {method}: {reply.get('description')}")
        return reply["result"]


def _multipart(fields, files):
    """multipart/form-data for a file upload; urllib has no helper for it."""
    boundary = uuid.uuid4().hex
    parts = [f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n\r\n{value}\r\n'.encode()
             for name, value in fields.items()]
    for name, (filename, content) in files.items():
        parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"; filename="{filename}"\r\n'
                     f'Content-Type: image/png\r\n\r\n'.encode() + content + b"\r\n")
    parts.append(f"--{boundary}--\r\n".encode())
    return b"".join(parts), f"multipart/form-data; boundary={boundary}"
