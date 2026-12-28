# Measuring a language model for off-ass (Story 4.3)

Not a part of the app or its build. Needs Python 3 and `adb`, nothing else.

1. In OlliteRT on the phone load a model, set "Listen on" to "This device only (loopback)", and start the server.
2. Connect the phone by USB and run `adb forward tcp:8000 tcp:8000`.
3. `python3 measure.py commands questions` prints every phrase, the shares of right answers and the times. `commands` ends with "A PASSED" or "A FAILED" by the criteria of the Story.
4. `python3 measure.py speech --recordings <folder>` compares recordings with what was said. The folder, kept outside this project, holds WAV files (16 kHz, mono) and `texts.tsv` with three columns: file, what was said, what Marmalade understood ("-" if not tried). Only counts are printed.

The first answer after loading is slower. Ask once before measuring, and measure the cold start apart.

`phrases.tsv` and `questions.tsv` are the lists. The user looks at them before the measurement. `python3 test_measure.py` checks the tool against a stand-in server.

Still open: comparing with off-ass's rules, once Stories 2.5 to 3.3 are built, and getting Marmalade's texts for the recordings.
