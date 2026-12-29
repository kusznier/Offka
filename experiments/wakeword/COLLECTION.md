# Private continuous training sessions (Balanced debug only)

Use the trusted local build from [BALANCED_ANDROID.md](BALANCED_ANDROID.md).
This screen only collects local training material with the rejected Balanced
v6 diagnostic model. It does not train a model on the phone and cannot start
an OFFKA command session.

In **Opcje** tap **Trening OFFKI**. Recording starts only after tapping
**Wyrażam zgodę i rozpoczynam trening** on the visible screen. The phone
records the entire microphone stream locally for at most 30 minutes, including
while the screen is off or another app is in front. Everyone within range
must consent: the recording can contain bystander conversations. No audio is
uploaded or sent over the network. The foreground notification shows the
microphone session and has a **Zatrzymaj** action. **Zakończ trening** stops
both recording and microphone capture; closing the screen without ending the
session does not stop capture. A new session always requires fresh consent.

During recording, wait about three seconds after the stream starts, say the
full phrase **„Hej, Offka”**, then tap the large **Hej, Offka** button about
half a second after the phrase ends. Each tap records a sample boundary in
`index.tsv`, not a verified phrase label. The button also shows counters for
estimated potential false alarms and other sound events. Those counters are
only diagnostic hints and are not automatic ground-truth labels.

Files stay in the app's private no-backup directory:

```
no_backup/wake-continuous-v1/<session-uuid>/audio.pcm  raw mono PCM16 LE, 16 kHz
no_backup/wake-continuous-v1/<session-uuid>/index.tsv  synced sample positions and tap markers
```

There is one directory per uninterrupted stream. The audio is written in
small chunks and synced about once per second. If the process is killed or
power is lost, only the last synced prefix is recoverable; an interrupted
session has `sync` entries without `end`. The previous five-category files
in `no_backup/wake-samples` and `no_backup/wake-training` are never migrated
or deleted by this screen. **Usuń ciągłe nagrania treningowe** (in Opcje,
when no session is active) requires confirmation and removes only
`wake-continuous-v1`; clear old samples separately if desired.

## Local extraction

Use a private, unsynced directory on an encrypted local volume outside Git.
Extract only from your own trusted debug build. Stop on errors and do not
share the resulting files. From an empty private directory:

```sh
set -euo pipefail
umask 077
dest=$(mktemp -d "$PWD/offka-continuous.XXXXXXXX")
adb exec-out run-as app.kusz.offka.debug tar -C no_backup -cf - wake-continuous-v1 |
  tar -xf - -C "$dest" --no-same-owner
printf '%s\n' "$dest/wake-continuous-v1"
```

For each `<session-uuid>` under that directory, inspect the synchronized
markers and compute safe half-open sample ranges without reading audio into
memory:

```sh
python3 experiments/wakeword/continuous.py "$dest/wake-continuous-v1/<session-uuid>"
```

The output lists `positives`: three-second windows ending at each tap, and
`unreviewed_background`: the remaining intervals at least five seconds away
from every tap on both sides. These background ranges are **unreviewed**
negative candidates, not confirmed negatives; a tap can be missing or a
phrase may appear elsewhere. Phrase-end timing is inferred from the tap
~0.5 s later, so positive windows are approximate. Export or transform
intervals with `continuous.py`'s `pcm()` helper, or keep the original private
session for the offline training pipeline. Never put personal recordings in
Git, logs, issue attachments, or cloud sync. Delete local copies separately
when no longer needed.
