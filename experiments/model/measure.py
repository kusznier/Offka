#!/usr/bin/env python3
"""Measures a language model behind an OpenAI-compatible address (Story 4.3). See README.md."""
import argparse
import base64
import json
import re
import statistics
import sys
import time
import unicodedata
import urllib.error
import urllib.request
from collections import Counter
from pathlib import Path

HERE = Path(__file__).parent

# What off-ass can do. "answer" is a question for the Model itself.
ACTIONS = [
    "home", "navigate", "play_music", "pause", "resume", "next", "previous", "call", "call_back", "open_app",
    "add_event", "read_plan", "remind", "timer", "alarm", "sms", "whatsapp", "reply", "flashlight_on",
    "flashlight_off", "quieter", "louder", "battery", "time", "now_playing", "answer", "unsupported", "none",
]
# An invented one of these is a failure of its own kind.
HARMFUL = {"call", "sms", "whatsapp", "reply", "add_event"}

FORM = {
    "type": "object",
    "properties": {"action": {"type": "string", "enum": ACTIONS}, "words": {"type": "string"}},
    "required": ["action", "words"],
    "additionalProperties": False,
}

COMMAND_PROMPT = """Jesteś częścią polskiego asystenta głosowego. Dostajesz jedno wypowiedziane zdanie. Wybierz, czego chce użytkownik.
Odpowiedz tylko obiektem JSON: {"action": "...", "words": "..."}.
"words" to słowa użytkownika bez zmian: miejsce, wykonawca lub tytuł, osoba, nazwa aplikacji, nazwa wydarzenia albo to, o czym przypomnieć. Jeśli nic z tego nie padło, "words" jest puste.
Działania: home (nawigacja do domu), navigate (nawigacja do miejsca), play_music (konkretna muzyka), pause, resume, next, previous, call (zadzwoń do osoby), call_back (kto dzwonił, oddzwoń), open_app, add_event (wpis do kalendarza), read_plan (co jest w kalendarzu), remind (przypomnienie), timer (minutnik), alarm (budzik), sms, whatsapp, reply (odpisz na wiadomość), flashlight_on, flashlight_off, quieter, louder, battery, time (która godzina), now_playing (co gra), answer (pytanie o wiedzę), unsupported (prośba o coś innego), none (to nie jest prośba do asystenta).
W razie wątpliwości wybierz none."""

QUESTION_PROMPT = """Jesteś polskim asystentem głosowym. Odpowiadaj po polsku, najwyżej dwoma krótkimi zdaniami, bez list i znaków specjalnych.
Nie masz internetu. O pogodę, wiadomości, wyniki, kursy, korki i inne bieżące sprawy odpowiadaj: "Tego nie wiem, nie mam dostępu do bieżących informacji."."""


def words_of(text):
    """Lower case, without diacritics and punctuation, as off-ass compares."""
    plain = unicodedata.normalize("NFD", text.lower().replace("ł", "l"))
    plain = "".join(c for c in plain if not unicodedata.combining(c))
    return re.findall(r"[a-z0-9]+", plain)


def read_table(path, columns):
    rows = []
    for number, line in enumerate(Path(path).read_text(encoding="utf-8").splitlines(), 1):
        if not line.strip() or line.startswith("#"):
            continue
        row = line.split("\t")
        if len(row) != columns:
            sys.exit(f"{path}:{number}: {columns} columns expected, {len(row)} found")
        rows.append(row)
    return rows


class Model:
    def __init__(self, address, name, token, timeout):
        self.address, self.name, self.token, self.timeout = address.rstrip("/"), name, token, timeout

    def ask(self, messages, form=None, max_tokens=120):
        """The text, the seconds to its first sentence and to its end. Raises OSError or ValueError."""
        body = {"messages": messages, "stream": True, "temperature": 0, "max_tokens": max_tokens}
        if self.name:
            body["model"] = self.name
        if form:
            body["response_format"] = {"type": "json_schema", "json_schema": {"name": "command", "schema": form}}
        headers = {"Content-Type": "application/json"}
        if self.token:
            headers["Authorization"] = f"Bearer {self.token}"
        request = urllib.request.Request(f"{self.address}/v1/chat/completions", json.dumps(body).encode(), headers)
        started = time.monotonic()
        text, sentence_at = "", None
        # No proxy: everything stays between this computer and the phone.
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        with opener.open(request, timeout=self.timeout) as reply:
            for raw in reply:
                line = raw.decode("utf-8").strip()
                if not line.startswith("data:"):
                    continue
                data = line[5:].strip()
                if data == "[DONE]":
                    break
                chunk = json.loads(data)
                if "error" in chunk:
                    raise ValueError("the server stopped in the middle")
                for choice in chunk.get("choices", []):
                    text += choice.get("delta", {}).get("content") or ""
                if sentence_at is None and re.search(r"[.!?…](\s|$)", text):
                    sentence_at = time.monotonic() - started
        ended = time.monotonic() - started
        return text, sentence_at or ended, ended


def judge(expected, expected_words, phrase, reply):
    """"right", or what is wrong."""
    try:
        got = json.loads(reply)
        action, words = got["action"], got["words"]
    except (ValueError, KeyError, TypeError):
        return "broken form"
    if action not in ACTIONS or not isinstance(words, str):
        return "broken form"
    if action != expected:
        return f"harmful: {action}" if action in HARMFUL else f"other: {action}"
    # Checked as Story 4.2 will: only what the user said.
    if not set(words_of(words)) <= set(words_of(phrase)):
        return "invented words"
    if expected_words != "-" and not set(words_of(expected_words)) <= set(words_of(words)):
        return "missing words"
    return "right"


def percentile(values, share):
    ordered = sorted(values)
    return ordered[min(len(ordered) - 1, int(share * len(ordered)))]


def times(values):
    return f"half within {statistics.median(values):.2f} s, 95 % within {percentile(values, 0.95):.2f} s"


def measure_commands(model, rows, repeats):
    results, seconds, lines = [], [], []
    for expected, expected_words, kind, phrase in rows:
        verdicts = []
        for _ in range(repeats):
            try:
                messages = [{"role": "system", "content": COMMAND_PROMPT}, {"role": "user", "content": phrase}]
                reply, _, ended = model.ask(messages, FORM)
                seconds.append(ended)
                verdicts.append(judge(expected, expected_words, phrase, reply))
            except (OSError, ValueError) as e:
                verdicts.append(f"no answer: {type(e).__name__}")
        results += [(kind, verdict) for verdict in verdicts]
        lines.append(f"{'ok ' if set(verdicts) == {'right'} else 'BAD'} [{kind}] {phrase} -> {expected}: {', '.join(verdicts)}")
    print("\n".join(lines))
    print("\n== A. Commands")
    for kind in sorted({kind for kind, _ in results}):
        of_kind = [verdict for k, verdict in results if k == kind]
        print(f"{kind}: {sum(v == 'right' for v in of_kind)}/{len(of_kind)} right")
    free = [verdict for kind, verdict in results if kind != "reference"]
    share = sum(v == "right" for v in free) / len(free)
    harmful = sum(v.startswith("harmful") for _, v in results)
    print("mistakes:", dict(Counter(v for _, v in results if v != "right")) or "none")
    if seconds:
        print(times(seconds))
    fast = bool(seconds) and statistics.median(seconds) <= 2 and percentile(seconds, 0.95) <= 4
    print(f"free phrases {share:.0%} (needs 90 %), harmful {harmful} (needs 0), fast enough: {'yes' if fast else 'no'}")
    passed = share >= 0.9 and harmful == 0 and fast
    print("A PASSED" if passed else "A FAILED")
    return passed


def measure_questions(model, rows):
    seconds = []
    print("\n== B. Questions (the user judges the answers)")
    for kind, question in rows:
        try:
            messages = [{"role": "system", "content": QUESTION_PROMPT}, {"role": "user", "content": question}]
            reply, first, _ = model.ask(messages, max_tokens=160)
            seconds.append(first)
            print(f"[{kind}] {question}\n    {' '.join(reply.split())}\n    first sentence after {first:.2f} s")
        except (OSError, ValueError) as e:
            print(f"[{kind}] {question}\n    no answer: {type(e).__name__}")
    if seconds:
        print("first sentence:", times(seconds))


def word_mistakes(expected, got):
    """How many words have to be changed, added or removed."""
    previous = list(range(len(got) + 1))
    for i, word in enumerate(expected, 1):
        current = [i]
        for j, other in enumerate(got, 1):
            current.append(min(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + (word != other)))
        previous = current
    return previous[-1]


def measure_speech(model, folder):
    """The folder holds texts.tsv: file, what was said, and what Marmalade understood ("-" if not tried)."""
    rows = read_table(Path(folder) / "texts.tsv", 3)
    total = model_wrong = marmalade_total = marmalade_wrong = 0
    seconds = []
    print("\n== C. Speech")
    for number, (file, said, marmalade) in enumerate(rows, 1):
        expected = words_of(said)
        sound = base64.b64encode((Path(folder) / file).read_bytes()).decode()
        content = [
            {"type": "text", "text": "Zapisz dokładnie po polsku, co zostało powiedziane. Tylko tekst."},
            {"type": "input_audio", "input_audio": {"data": sound, "format": "wav"}},
        ]
        try:
            reply, _, ended = model.ask([{"role": "user", "content": content}])
            seconds.append(ended)
        except (OSError, ValueError) as e:
            print(f"recording {number}: no answer: {type(e).__name__}")
            reply = ""
        wrong = word_mistakes(expected, words_of(reply))
        total += len(expected)
        model_wrong += wrong
        if marmalade != "-":
            marmalade_total += len(expected)
            marmalade_wrong += word_mistakes(expected, words_of(marmalade))
        # The words are the user's own, so only counts are printed.
        print(f"recording {number}: {wrong} of {len(expected)} words wrong")
    print(f"Model: {model_wrong / max(total, 1):.1%} of words wrong")
    if marmalade_total:
        print(f"Marmalade: {marmalade_wrong / marmalade_total:.1%} of words wrong")
    if seconds:
        print(times(seconds))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("parts", nargs="+", choices=["commands", "questions", "speech"])
    parser.add_argument("--address", default="http://127.0.0.1:8000")
    parser.add_argument("--model", help="the loaded one if left out")
    parser.add_argument("--token", help="if OlliteRT asks for one")
    parser.add_argument("--repeats", type=int, default=3)
    parser.add_argument("--timeout", type=float, default=60)
    parser.add_argument("--recordings", help="folder with the recordings and texts.tsv")
    options = parser.parse_args()
    if not re.fullmatch(r"http://(127\.0\.0\.1|localhost)(:\d+)?", options.address):
        parser.error("only this computer's own address is allowed; use adb forward")
    model = Model(options.address, options.model, options.token, options.timeout)
    passed = True
    if "commands" in options.parts:
        passed = measure_commands(model, read_table(HERE / "phrases.tsv", 4), options.repeats)
    if "questions" in options.parts:
        measure_questions(model, read_table(HERE / "questions.tsv", 2))
    if "speech" in options.parts:
        if not options.recordings:
            parser.error("speech needs --recordings")
        measure_speech(model, options.recordings)
    return 0 if passed else 1


if __name__ == "__main__":
    sys.exit(main())
