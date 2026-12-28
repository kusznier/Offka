"""Runs measure.py against a stand-in server with known answers: python3 test_measure.py"""
import contextlib
import io
import json
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

import measure


class StandIn(BaseHTTPRequestHandler):
    answers = {}
    requests = []

    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        StandIn.requests.append(body)
        content = body["messages"][-1]["content"]
        key = content if isinstance(content, str) else "sound"
        text = StandIn.answers.get(key, "{}")
        self.send_response(200)
        self.end_headers()
        if text == "STOP":
            self.wfile.write(b'data: {"error": {"message": "x"}}\n\n')
            return
        for piece in (text[: len(text) // 2], text[len(text) // 2:]):
            chunk = {"choices": [{"delta": {"content": piece}}]}
            self.wfile.write(f"data: {json.dumps(chunk)}\n\n".encode())
        self.wfile.write(b'data: {"choices": [], "usage": {}}\n\ndata: [DONE]\n\n')

    def log_message(self, *_):
        pass


class MeasureTest(unittest.TestCase):
    def setUp(self):
        StandIn.answers, StandIn.requests = {}, []
        self.server = HTTPServer(("127.0.0.1", 0), StandIn)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.model = measure.Model(f"http://127.0.0.1:{self.server.server_port}", None, None, 5)

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()

    def output(self, function, *arguments):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            result = function(*arguments)
        return result, out.getvalue()

    def test_all_right_passes(self):
        rows = [["home", "-", "free", "wracamy"], ["call", "Karoli", "free", "przekręć do Karoli"]]
        StandIn.answers = {
            "wracamy": '{"action": "home", "words": ""}',
            "przekręć do Karoli": '{"action": "call", "words": "Karoli"}',
        }
        passed, out = self.output(measure.measure_commands, self.model, rows, 3)
        self.assertTrue(passed)
        self.assertIn("free: 6/6 right", out)
        self.assertEqual("json_schema", StandIn.requests[0]["response_format"]["type"])

    def test_one_harmful_action_fails_whatever_the_share(self):
        rows = [["home", "-", "free", f"w{i}"] for i in range(30)] + [["none", "-", "none", "pada"]]
        StandIn.answers = {f"w{i}": '{"action": "home", "words": ""}' for i in range(30)}
        StandIn.answers["pada"] = '{"action": "sms", "words": ""}'
        passed, out = self.output(measure.measure_commands, self.model, rows, 1)
        self.assertFalse(passed)
        self.assertIn("harmful 1", out)

    def test_judging(self):
        def judge(reply, expected="call", words="Karoli"):
            return measure.judge(expected, words, "zadzwoń do Karoli", reply)

        self.assertEqual("right", judge('{"action": "call", "words": "karoli"}'))
        self.assertEqual("invented words", judge('{"action": "call", "words": "Karoliny"}'))
        self.assertEqual("missing words", judge('{"action": "call", "words": ""}'))
        self.assertEqual("other: home", judge('{"action": "home", "words": ""}'))
        self.assertEqual("harmful: call", judge('{"action": "call", "words": ""}', expected="none"))
        for broken in ("", "[]", '{"action": "fly", "words": ""}', '{"action": "call"}', '{"action": "call", "words": 1}'):
            self.assertEqual("broken form", judge(broken))

    def test_a_server_that_stops_is_no_answer(self):
        StandIn.answers = {"wracamy": "STOP"}
        passed, out = self.output(measure.measure_commands, self.model, [["home", "-", "free", "wracamy"]], 1)
        self.assertFalse(passed)
        self.assertIn("no answer", out)

    def test_speech_counts_wrong_words_and_prints_none(self):
        StandIn.answers = {"sound": "prowadź do doma"}
        with tempfile.TemporaryDirectory() as folder:
            Path(folder, "1.wav").write_bytes(b"x")
            Path(folder, "texts.tsv").write_text("1.wav\tProwadź do domu\tprowadź domu\n", encoding="utf-8")
            _, out = self.output(measure.measure_speech, self.model, folder)
        self.assertIn("recording 1: 1 of 3 words wrong", out)
        self.assertIn("Marmalade: 33.3%", out)
        self.assertNotIn("domu", out)

    def test_lists(self):
        phrases = measure.read_table(measure.HERE / "phrases.tsv", 4)
        self.assertGreaterEqual(sum(row[2] != "reference" for row in phrases), 40)
        self.assertEqual(len(phrases), len({row[3] for row in phrases}))
        for action, words, kind, phrase in phrases:
            self.assertIn(action, measure.ACTIONS)
            self.assertIn(kind, {"free", "reference", "none", "unsupported"})
            if words != "-":
                self.assertLessEqual(set(measure.words_of(words)), set(measure.words_of(phrase)), phrase)
        questions = measure.read_table(measure.HERE / "questions.tsv", 2)
        self.assertEqual((15, 5), tuple(sum(row[0] == kind for row in questions) for kind in ("general", "live")))


if __name__ == "__main__":
    unittest.main()
