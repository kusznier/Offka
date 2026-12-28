# OFFKA

[Polski](README.md) · English

**OFFKA** is a Polish voice assistant for a phone and car without Google services. It works offline, in Polish only, with no network permission. The code is MIT licensed.

## Capabilities

- **Navigation and car:** "Prowadź do domu" route in Vela, voice button and AARE car screen.
- **Music:** play on request, pause, next track, "what is playing?" and volume.
- **Calls:** call contacts with Polish inflection and call back missed calls.
- **Messages:** SMS with full read-back and "tak", WhatsApp drafts, notification replies, and notifications read aloud from chosen apps.
- **Everyday:** timers and alarms, calendar, reminders, plan of the day.
- **Quick and hands-free:** time, date, battery, calculations and units, flashlight, Do Not Disturb.
- **Apps:** open by voice, your own names for apps and contacts.
- **Privacy:** no cloud or network, local log without content, personal command locks and chosen notification apps.

## Table of contents

- **Basics:** [Project status](#project-status), [Language and what it needs](#language-and-what-it-needs), [Polish speech offline](#polish-speech-offline), [How it works](#how-it-works)
- **Phone:** [The look](#the-look), [Options](#options), [Is everything ready](#is-everything-ready) ([The log](#the-log)), [Start with the assistant gesture](#start-with-the-assistant-gesture), [Start from a headset](#start-from-a-headset)
- **Car:** [In the car](#in-the-car)
- **Features:** [Navigation](#navigation), [Playback](#playback), [Requested music](#requested-music), [Quick answers and phone controls](#quick-answers-and-phone-controls), [Calls](#calls), [Messages](#messages), [Apps](#apps), [Timers and alarms](#timers-and-alarms), [Calendar](#calendar)
- **Speech:** [Speech](#speech)
- **For developers:** [Code](#code), [Build](#build), [Release key](#release-key), [Signed release](#signed-release), [Automatic builds and releases](#automatic-builds-and-releases), [License](#license)

## How it works

Opening OFFKA by its icon starts nothing, and music goes on. Its button "Mów" pauses music, opens the microphone, plays [two short rising notes](#the-start-sound) and listens. So does the [assistant gesture](#start-with-the-assistant-gesture), without opening OFFKA first. If the microphone is not allowed, Android asks for it at the button, or at the gesture on an unlocked phone, and not when OFFKA is opened. After the answer OFFKA listens, unless you left it meanwhile. As long as Android can still ask, "Mów" stays beside the button to the settings. If it does not understand, it asks aloud to repeat once, then says so and ends. If the phrase mentions music, it may first ask whether to [play it](#music-without-a-clear-command), and listens once more if you do not. The screen shows the words it recognized. The button "Przerwij", the assistant gesture, leaving the app, or a call stops it at once, and music resumes, unless it was [paused by command](#playback) or [other music was asked for](#requested-music). The exception: once Vela or [another app](#apps) has been opened, leaving OFFKA lets the answer finish. Coming back to OFFKA on the phone ends it, and starts nothing. A Session of the car is different: it goes on when OFFKA is opened on the phone, which then shows it.

## Project status

OFFKA is an experimental alpha developed and tested mainly on a Pixel 9 with GrapheneOS and in a car with AARE. Polish only, offline, with no network permission. The code is MIT licensed, see [License](#license). Repository: [github.com/kusznier/Offka](https://github.com/kusznier/Offka).

## Language and what it needs

OFFKA is made for Polish only, on purpose. General assistants handle Polish less reliably than English: Siri in particular often misunderstands Polish commands and names, and Google Assistant does not fit a degoogled phone. OFFKA puts Polish first: inflection, Polish letters, number words, dates, prices and units, with everything decided on the phone.

There is no language switch. Every command, answer and screen text is Polish, even if the phone is set to another language, and no other language is planned. Adding one would need a separate set of command rules, answers, number and date forms and tests, not a translation.

What it depends on:

- **Speech recognition:** Marmalade STT (`app.marmalade.stt`) with an engine that supports Polish. OFFKA asks for `pl-PL`; "Gotowość" checks for a Polish engine and, because Marmalade does not tell which engine is chosen, adds advice on the best ones. Without Marmalade or a Polish engine, OFFKA cannot hear commands. No other recognizer and no cloud service is used.
- **Speech:** the phone's default text-to-speech engine with a Polish voice (for example SherpaTTS with one installed). Without a Polish voice, answers appear only on the screen. Foreign titles and names are read by Polish rules, so their pronunciation may be imperfect. OFFKA uses a fixed, case-sensitive pronunciation dictionary for app names. Unknown names and names with different capitalization are read as written. A separate rule for WhatsApp ignores capitalization: “Łatsap”, “do Łatsapa”, “na Łatsapie” and “w Łatsapie”. The screen keeps the original spelling.
- **Network:** none. OFFKA has no network permission and no cloud fallback. That is why offline recognition and synthesis on the phone are required, not optional.

## Polish speech offline

Try “SMS do Karo”, “napisz mi wiadomość do Karo” or “połącz mnie z Kasią”. The command rules also accept specific recognition errors such as “wyśli wiadomość”, “przypomni mi”, “ustaw minut nik” and “nawigój do”. These variants apply only to command words. A guessed call needs a matching contact and confirmation.

Learned names and matching Polish forms come first. For example, “Karo” matches a word in “Karo Best Friend” ahead of “Karol”. With no match, spelling and sound can suggest “Karo” for “Krao” or “Caro”. The ranking compares letters, prefixes and sounds; it gives no probability. Very short words need an exact or inflected match. A suggestion requires confirmation or a choice. For SMS, listen to the complete message and say “tak” separately to send it.

Only the spoken version expands “GPS”, “Wi-Fi”, “5 min”, “21°C”, “12,50 zł”, “50 km/h” and “15%”. The display and outgoing message keep their original notation. Quantities support unsigned integers through 999 and optionally two decimal places after a comma for złoty.

To extend [the anonymized corpus](core/src/test/resources/polish-voice.tsv), append a tab-separated line: kind, synthetic utterance, expected result. Use `speak` for spoken text, `same` for an equivalent exact command, `sms` for an unsplit address, `call` for preposition and name, or `reject` / `whatsapp` with `-` in the last column. Run `./gradlew :core:test`. Use invented examples only.

## The look

OFFKA takes its colors from the phone: from the wallpaper or from what you chose in Android, light or dark. The car's screen is drawn by AARE and looks as before.

One large shape in the middle of the main screen, and smaller in the panel, shows what OFFKA is doing. The text under it always says the same.

| OFFKA | The shape |
|---|---|
| waits or gets ready | small and still |
| listens | grows and shrinks with the loudness of your voice |
| waits for your answer to a question | the same in a second color |
| recognizes or acts | turns from one shape into the next |
| speaks | pulses evenly |
| has ended | comes to rest, in the color for errors if something did not work or could not be said |

The loudness for the shape is a number that exists only while OFFKA listens. It is not kept and not logged. Independent of it, [the log](#the-log) still holds three values for the loudness of a whole recording.

The round button in the lower right corner opens the menu: "Dom", "Nazwy kontaktów i aplikacji", "Kalendarz", "Gotowość" and "Opcje". Back, the cross or a touch beside the menu closes it. A dot on the button and on "Gotowość" means that something [does not work](#is-everything-ready). What you turned off, what could not be checked, and a function that lacks its permission give no dot. The exception is the microphone: without its permission OFFKA hears nothing, so that is a problem. The main screen checks this when it is shown and after each Session, not during one.

With animations turned off in Android nothing moves, and the shape does not follow the voice.

## Options

The screen "Opcje", opened from the [menu](#the-look), decides what OFFKA does on the locked phone, which functions work, and whether the panel closes after a short answer. A change takes effect at once and stays after a restart. If saving it fails, the switch goes back and the screen says "Nie udało się zapisać."

Under "Funkcje", [“Dźwięk startowy po odpowiedzi”](#the-start-sound) is on by default. Turn it off to reply as soon as OFFKA finishes speaking on the phone.

"Muzyka i odtwarzanie" also covers the music volume, such as "ciszej". The volume of OFFKA's own voice can still be changed.

"Na zablokowanym telefonie" offers three choices:

- "Wszystko działa" is the first and keeps the earlier behavior. On the phone, navigation and opening apps still wait for unlocking, while playback, quick answers and phone controls, calls, calling back, [messages](#messages), the calendar and reminders work.
- "Bez danych osobistych" refuses calls, calling back, messages, the calendar and reminders while locked. Nothing personal is read before the refusal: "Telefon jest zablokowany. Odblokuj go i powtórz polecenie." Other functions follow their switches.
- "Nic nie działa" stops OFFKA from listening while locked. It shows and says the same refusal, records nothing, and the phone panel stays until closed.

A phone whose lock screen is up counts as locked, also without a PIN. OFFKA checks the lock when a Session starts and again when it carries out a Command or an answer to a question. If the phone is locked in the meantime, an answer that would call, send an SMS or change the calendar is refused instead.

The switch "W samochodzie działa mimo blokady" is on by default. It lets only the Voice Button on the car's screen work as on an unlocked phone. Opening OFFKA from AARE's list of apps, headsets and everything else still follow the chosen lock level. Turned off, the car's Voice Button follows it too.

"Funkcje" has a switch for "Dzwonienie", "Oddzwanianie", "Kalendarz i przypomnienia", "Muzyka i odtwarzanie", "Otwieranie aplikacji" and "Wiadomości". All are on except "Oddzwanianie" and "Wiadomości", which are off until turned on here. Calling back also needs "Dzwonienie". A phrase for a function that is off is still understood, and OFFKA says for example "Muzyka i odtwarzanie są wyłączone w opcjach OFFKA." Its data is not read first. "Panel po krótkiej odpowiedzi" is on by default: in the assistant panel, an answer that is only shown, such as "Pauza." or "Gram.", closes the panel after about 2 seconds. Turned off, the panel stays until closed. Spoken answers still close it once spoken.

All choices are kept in the one settings file on the phone, outside backups. If that file or their saved values are damaged, their first values apply. On a locked phone, personal commands are refused with "Nie udało się odczytać opcji. Odblokuj telefon i sprawdź ekran Opcje." The "Opcje" screen says "Zapisane opcje zostały utracone. Zmień dowolną opcję, aby zapisać je ponownie." until one is saved.

## Is everything ready

The "Gotowość" screen, opened from the [menu](#the-look), lists what OFFKA needs: the default assistant role, the microphone permission, headsets, Marmalade STT with a Polish engine, a Polish voice, access to notifications, the saved home, the permissions for contacts and calls, calling back with the permission for the phone's log of calls, messages with the permission for SMS, optional WhatsApp with contacts access, the permission for the calendar, a clock app and the permission for timers and alarms, Vela, ArchiveTune and AARE. For each problem it says what does not work and how to fix it, and opens the right screen where there is one. It checks everything again each time it is shown, without a sound and without using the microphone. "Nie udało się sprawdzić" means that an app gave no usable answer, so the item may be fine.

An item for a function turned off in "Opcje" is not a problem and stands after real problems and before what is ready: "Wyłączone w opcjach.", with the button "Otwórz Opcje". An item whose Android permission is missing says "Wyłączone." with the missing permission, for example "Brakuje uprawnienia do kontaktów.", and opens the right settings. This covers "Słuchawki", "Kontakty i telefon", "Dostęp do powiadomień", "Kalendarz", "Oddzwanianie", "Wiadomości" and "WhatsApp", and "ArchiveTune" when music is turned off. "Otwieranie aplikacji" needs no permission and shows only whether its switch is on. "Dostęp do powiadomień" still names missing access with music turned off, because Do Not Disturb, [reading notifications aloud](#reading-notifications-aloud) and [replies](#replies) need it too. A function whose permission is missing counts as turned off everywhere: calling names contacts or the phone, as in "Dzwonienie jest wyłączone, bo OFFKA nie ma uprawnienia do kontaktów." or "…do telefonu."

It asks AARE itself whether OFFKA is its assistant, which works without a car. What it cannot check:

- which navigation app AARE will use. AARE tells nobody, so the screen always reminds you to open Vela once from AARE's list of apps;
- whether the microphone is turned off for all apps by Android's own switch. The item for the microphone then still says "Gotowe";
- which engine Marmalade STT uses. Marmalade does not tell, so its item gives advice on the engine whenever Marmalade is installed;
- whether Vela, ArchiveTune, AARE and the speech engine then do what OFFKA asks of them.

OFFKA cannot read which engine Marmalade STT uses, so whenever Marmalade is installed its item adds advice, also when it says "Gotowe" or "Nie udało się sprawdzić". The advice is not a problem and adds no dot. In Marmalade's Polish benchmark, Cohere Transcribe 2 Nano and Canary 1B v2 did best with Polish set as their language. The advice says to choose one of them on Marmalade's Silniki tab, downloading it first if needed, and to turn on "Keep the engine loaded after use" in its Advanced section, so that listening starts sooner. The button "Otwórz Marmalade STT" is shown only when Marmalade has a screen to open, whatever the item says; without it the advice says where to look.

If "Słuchawki" says that another app is used although you have installed no other, look for a second copy of OFFKA: the debug and the release build count as two apps.

Not listed: the location permission. Only the "Dom" screen needs it, and asks for it itself.

### The log

The button "Dziennik" on the same screen opens OFFKA's own log, with the newest entry first. It helps to find out later why something went wrong, for example in the car. It holds times, kinds of events and results, durations, how loud a recording was, how much memory was free, the versions of OFFKA, Marmalade, AARE and Android, and why Android last ended OFFKA. It never holds words, names, titles, numbers or places, and no recording.

The log keeps today and the four days before, at most 1 MB, and is left out of backups. Older entries are deleted when OFFKA is next used. "Udostępnij" hands it to an app you choose, as a text file. OFFKA itself sends it nowhere. "Wyczyść" asks once and deletes it. If entries could not be written, a later line tells how many.

What to look for after a failed listening:

- `Session: Car microphone, try 2 of 3: unavailable, without sound, after 2010 ms`: which try, how it ended, and whether there was sound. The line of `CarMicrophone` before it tells whether the microphone was refused, silent or closed.
- `SpeechRecognition: Listening: …`: how long the first sound and Marmalade took, who ended the listening, and the loudness of the quietest, the middle and the loudest tenth of a second. These times count from the start of that listening: right after `Session: Focus …`, but with a headset after its start sound. `Session: Focus …` counts from the moment OFFKA was told of the press, or from the end of its question. What AARE and Android took before that is not measured.
- `Session: Phone microphone: …`, outside the car, times from when the microphone starts opening. For a prepared phone recording this is when OFFKA begins speaking:
  - `first sound after 80 ms`: the microphone delivers audio. A prepared microphone waits until OFFKA finishes speaking before playing the sound.
  - `start sound ended after 540 ms`: from then on you are heard.
  - `the first 470 ms left out`: how much audio was discarded from the start of recording, including OFFKA's answer during preparation and any start sound. It is written only once something comes after that.
  - `unavailable, without sound, after 2010 ms`: how the recording ended. `unavailable` means that it broke or that Android silenced it, and `no more wanted` that OFFKA or Marmalade ended it. `with only zeros` means that the microphone ran but gave complete silence, as when Android silences it. After 2 seconds of that OFFKA gives up.
- `Memory: …`: free memory at that time.
- `Offka: Last end: LOW_MEMORY at …`: why and when Android last ended OFFKA. Written each time OFFKA starts.

## Start with the assistant gesture

OFFKA can be the phone's default digital assistant. Choose it in Android's settings under Apps, Default apps, Digital assistant app. OFFKA cannot choose itself. Marmalade STT stays the phone's speech recognizer.

The gesture then opens a panel at the bottom of the screen, already listening. The app in use stays visible above it. The gesture is a swipe from a bottom corner, or holding the power button if Android's settings assign it to the assistant. During a Session, whichever screen started it, the gesture ends it.

The panel closes by itself once the answer has been spoken or the Session was cancelled. It stays if the answer could not be spoken. With "Panel po krótkiej odpowiedzi" on, after a [playback](#playback) command or [requested music](#requested-music) that worked, whose answer is only shown, it closes after 2 seconds. Turned off, that panel stays until closed. Back or a tap outside closes it and stops OFFKA.

The gesture also works on the lock screen (on the Pixel 9 with GrapheneOS, the swipe from a corner). The panel shows over the lock screen, and nothing else of OFFKA does. What works there depends on "Na zablokowanym telefonie" in [Options](#options); with the first choice, "Wszystko działa", it keeps the earlier behavior. OFFKA never unlocks the phone, so while it is locked:

- navigation does not start and no app opens. OFFKA asks to unlock the phone and repeat the command, which it does not remember. This also applies to a lock screen without a PIN;
- [playback](#playback) works, including asking what is playing, and so do [quick answers and phone controls](#quick-answers-and-phone-controls): time, date, battery, calculations, units, volume, flashlight and Do Not Disturb;
- Android cannot ask for the microphone. Allow it once while the phone is unlocked: open OFFKA and press "Mów".

With "Bez danych osobistych", calls, calling back, messages, the calendar and reminders are refused while locked, and nothing personal is read. With "Nic nie działa", the gesture only shows and says the refusal, records nothing, and closes when dismissed. Unlocking the phone lets all three levels work as usual.

Anyone holding the locked phone can still speak to OFFKA under "Wszystko działa", and the panel shows the recognized words. They can then ask what is playing and hear the title and artist, including an audiobook chapter and author, [call your contacts](#calls) and hear their names, [send them an SMS](#messages) if you turned messages on, and hear and add [events and reminders in your calendar](#calendar). By answering its questions they can also teach OFFKA whom a name means, which changes whom it later calls or sends an SMS to for you. To stop that without changing permissions, choose "Bez danych osobistych" or "Nic nie działa" in [Options](#options). Choosing another assistant, or turning off its gestures in Android's settings, prevents only the start by the gesture.

The [signals of headsets](#start-from-a-headset) do not depend on the chosen assistant. A stranger can plug in a wired headset, or use yours, and start OFFKA on the locked phone with its button. What stops that:

- Choose "Nic nie działa" in [Options](#options) to stop the start on the locked phone, or "Bez danych osobistych" to keep personal data from whoever starts it. Headsets follow the same lock choice; the car's bypass covers only its Voice Button.
- Take the permission for the microphone away from OFFKA. It then listens to nobody, whatever starts it, and only shows why. You cannot use it either.
- Choose another app for these signals, if one offers itself. If Android does not ask, clear the defaults of OFFKA first, as described [below](#start-from-a-headset). OFFKA then no longer starts from your headset.
- Take away the permissions for contacts and the phone. OFFKA still starts, but calls nobody and reads no names. The permission for the calendar can be taken away the same way.

GrapheneOS by default blocks new USB connections while the phone is locked, which should also keep out a USB-C headset that is plugged in then. This has not been tried.

## Start from a headset

OFFKA also answers the other signals with which Android starts an assistant. Each opens the same panel, already listening, also with the phone locked and its display off, unless the chosen lock level refuses it. The display then turns on, because Android gives the microphone only to a visible app. None of this has been tried on the phone or with a headset yet.

| Signal | Sent by Android for |
|---|---|
| `VOICE_COMMAND` | The button of a Bluetooth headset or of a car's hands-free |
| `VOICE_SEARCH_HANDS_FREE` | A long press on a wired headset, or a voice key, with the phone locked or its display off |
| `WEB_SEARCH` (of speech) | The same, with the phone unlocked |
| `VOICE_ASSIST` | A long press on power or back, on phones set up that way |

Being the default assistant does not count here: any app can offer itself for these signals. If there are several, Android asks once which to use. Choose OFFKA and "Zawsze" ("Always").

The item "Słuchawki" on the "Gotowość" screen says whether another app is used. It covers the first three signals, those of Bluetooth and wired headsets, and not the long press on power or back. So it can stay after the button of a Bluetooth headset already starts OFFKA, because another app is used for a wired one. Then press the button of a wired headset, with the phone locked and unlocked, and choose OFFKA there too.

If Android does not ask because another app was already chosen with "Zawsze", its choice has to be cleared first: in Android's settings open Apps, that other app, "Open by default", and "Clear default preferences". The next signal then asks again. The names may differ between versions of Android.

A press during a Session ends it. A touch outside the panel does not close it after these signals, so that a pocket cannot end the Session. Back and the button in the panel do.

### The headset's microphone

After the button of a Bluetooth headset OFFKA listens through that headset. Android lets it do so only with the permission for nearby devices, which OFFKA never asks for. Allow it in the app's settings, which the item "Słuchawki" opens. After any other start the phone's microphone is used. With a wired headset plugged in, Android itself takes the headset's.

The microphone needs the headset's connection for calls. Android 17 opens it only once something is recorded from the headset, so OFFKA starts recording at once and waits up to 5 seconds until the connection is open and the microphone really gives sound. Only then comes the start sound in the headset. Speak after it. What was recorded until it has ended is thrown away. OFFKA closes the connection before each answer and at the end of the Session. While it is open, music cannot play. After a question OFFKA opens it again in the same way.

If there is no sound in time, OFFKA says "Mikrofon słuchawek nie działa. Spróbuj jeszcze raz." and ends the Session. It never listens through the phone instead. You hear that 5 to 7 seconds after the press: closing an earlier connection and this one can add up to 1 second each. The log says after what time the connection was open and the first sound came, and what ended the waiting.

Without the permission OFFKA listens through the phone at once and says so with the next answer, in each Session.

Known limits:

- Tried on a Pixel 9 with Android 17 and one headset: OFFKA's recording opened the connection after about 0.3 seconds, and the first sound came after 0.6 to 0.8 seconds. Not tried: older Android, a headset without a working microphone, and a second press during the wait.
- A headset that sends no sound at all, not even noise, while you are quiet looks as if its microphone did not run, and then OFFKA gives up. The log then says "without any sound". "silenced by Android" means that Android did not let OFFKA record.
- A second press ends the waiting. Before the connection is open, OFFKA learns of it only if Android tells: with another signal, or since Android 16 QPR2 (API 36.1) with the message that the voice command is to stop. Otherwise the 5 seconds run out. A connection that Android itself gives up looks like such a press, so "Przerwano." can also mean that.
- A press that ends a Session is not answered either. For about 5 seconds after it the next press may do nothing.
- Without the permission nothing answers the button. For about 5 seconds, until the headset gives up, another press may do nothing.
- Only headsets using the Bluetooth hands-free profile can be listened through, not those connected only by LE Audio.
- The sound has the quality of a phone call, so recognition may be worse than through the phone.

## In the car

OFFKA has a car app for AARE (`net.prototux.aare`, written against version 1.6.0), an open-source replacement for Android Auto. It does not work with Google's Android Auto. It has been tried with AARE's desktop head unit, not in a car yet.

In AARE's voice assistant settings choose OFFKA. "Same as the phone" also works if OFFKA is the phone's default assistant. Allow the microphone once on the phone first, by opening OFFKA there and pressing "Mów": the car cannot ask for it.

- The Voice Button opens AARE's bar over the current screen. Speak after the start sound, when the bar shows "Słucham". During a Session, whichever screen started it, the button or the bar's stop control ends it.
- After the answer the bar stays until AARE closes it, about 9 seconds. By AARE's default, a press in that time only closes the bar. After a spoken answer that a route is being opened, OFFKA closes the bar at once, because it covers the button to tap.
- Opening OFFKA from AARE's list of apps also starts listening. Leaving its screen ends the Session, unless AARE has already been asked for a route or an app: the answer is then finished.
- The phone can stay locked with its display off, and the Voice Button works as on an unlocked phone while "W samochodzie działa mimo blokady" is on. Nothing opens on it. Other lock choices and the switch are described under [Options](#options).

OFFKA listens through the car's microphone. If that cannot be opened or gives no sound for 2 seconds, OFFKA tries it again, three times in all. Only then the phone's takes over, which can take about 8 seconds. After that the car's gets one try each time, until it works again or the car connects anew. Meanwhile the screen shows "Przygotowuję słuchanie…". If the phone's gives no sound either, as with the phone locked, OFFKA says "Mikrofon samochodu nie odpowiada. Naciśnij przycisk jeszcze raz."

If the sound breaks off while you speak, OFFKA carries out what it heard until then. If there was less than half a second, it tries again and plays the start sound once more. In the car it listens for 12 seconds at most, because in the noise Marmalade may not notice that you have finished.

In both cases the end of what you said may be missing. Before a new event OFFKA then asks, for example "Dodać: Dentysta, piątek 8 stycznia, od 10:00 do 11:00?", and waits for "tak". Everything else is carried out at once.

AARE may also send the phone's sound by itself, when the car has no microphone or refuses it. Either way OFFKA says so together with the next answer, once per connection to AARE. Closing the bar after a route ends the connection, so the next Session says it again.

### The start sound in the car

In the car the sound means "speak now". It comes when the microphone gives sound and Marmalade is ready, and again each time OFFKA listens after a question or a request to repeat. Speak when the sound has ended: that is the cue. What you say before, during it, or in the quarter of a second after it is not used. If you do not hear the sound, wait for "Słucham" on the car's screen, count to one, and speak. If OFFKA cannot listen, it says why instead.

The car's speakers may need a moment to switch over from the music. OFFKA therefore first plays something too quiet to hear, for at least half a second, and stops it after the start sound. Known limit: the car may silence the voice while its microphone is open, and then the sound is not heard. This is new and has not been tried with AARE's desktop head unit or in a car yet.

### Navigation in the car

The phrases are the same as [on the phone](#navigation). AARE (`car_navigate`) opens the route in the car's navigation app, also while the phone is locked when the lock options allow it. OFFKA never starts the guidance:

- "Prowadź do domu" shows the route to the home saved in OFFKA. Tap "Jedź" on the car's screen.
- "Nawiguj do Krakowa" shows a list of places. Choose one, then tap "Jedź".

AARE uses the navigation app used last in the car, or the only one. To get Vela, open it once in the car from AARE's list of apps. "Jedź" is the name of Vela's button; another app may call it something else.

OFFKA must be the assistant chosen in AARE, because AARE takes commands from no other app. If AARE refuses or does not answer within 5 seconds, OFFKA says so and does not open the route on the phone instead. After "AARE nie odpowiada" the route can still open late. The Voice Button and the stop control silence OFFKA, but do not undo a route AARE was already asked for. This has been tried with AARE's desktop head unit, not in a car yet.

Known limits:

- If the car disconnects while the bar is open, AARE 1.6.0 opens OFFKA once more. OFFKA opens the microphone for about half a second, and the start sound may play. AARE also keeps that connection, so on the next drives OFFKA does not repeat that it uses the phone's microphone.
- Any app on the phone that requests AARE's permission for showing car apps can open OFFKA as AARE does, start listening and read the recognized words. A phrase spoken then can also change the route on the car's screen. Android grants that permission without asking.

### Without a car

AARE's desktop head unit turns a computer into the car. Connect the phone with USB debugging, turn on "Head unit server" in AARE's settings, and run `./headunit.sh` in a copy of [AARE's repository](https://github.com/prototux/AARE). See [its instructions](https://github.com/prototux/AARE/wiki/Developers). Trust the new head unit when AARE asks. In its window V is the Voice Button and Esc is back, and the computer's microphone is the car's.

If nothing is heard, look for `AudioHardening` in the output of `adb shell dumpsys audio`: recent Android versions can refuse sound to apps that are not on the screen.

## Navigation

- "Prowadź do domu" opens the route to the saved home.
- "Nawiguj do Krakowa" opens a route to the place Vela finds for the words as spoken.

Similar verbs, polite words and missing diacritics work too. On the phone, routes open only in Vela (`app.vela`, written against version 0.5.3874), and OFFKA says what it is opening while Vela appears. It cannot check what Vela does next.

Vela does not let other apps on the phone use its own saved home, so OFFKA keeps a copy of the coordinates. Set it on the "Dom" screen, opened from the [menu](#the-look), in one of three ways:

- save the current location;
- paste coordinates, such as `50.0614, 19.9366`;
- in Vela, choose Share and "Map pin (geo:)" ("Pinezka mapy (geo:)"), pick OFFKA, and confirm. "Open in another maps app" does not list OFFKA.

Saving the current location is the only use of the location permission. It needs the precise location, asks for it on first use and works only while the screen is open. Home is stored only on the phone and is left out of backups.

## Playback

These control the music or audiobook on the phone, in any player that offers the command, on the phone and in the car, also while the phone is locked under "Wszystko działa" or "Bez danych osobistych":

- "Pauza", "zapauzuj", "wstrzymaj", "zatrzymaj" or "stop" pauses it. It stays paused when OFFKA ends.
- "Wznów", "graj dalej", "odtwarzaj dalej" or "odtwarzaj" alone goes on with the player used last. If that player is closed, OFFKA has Android start it.
- "Następny" and "poprzedni" skip, and the music goes on.

Polite words and one of "muzykę", "utwór", "piosenkę", "rozdział" or "odtwarzanie" can be added, as in "Następny rozdział, proszę". With any other word OFFKA does not understand. After a command that worked it stays silent and only shows it, so as not to talk over the music. It says aloud what did not work.

The commands act on the player that was playing when OFFKA began to listen. Only sound that plays on this phone counts: a player that controls another device, such as KDE Connect, is ignored. OFFKA cannot check whether a player obeyed, except after "Wznów", when it waits up to 5 seconds for a player to start.

### What is playing

These questions work on the phone, in the car, also while the phone is locked under "Wszystko działa" or "Bez danych osobistych", and from the [assistant panel](#start-with-the-assistant-gesture). They answer about the player that was playing when the Session began, in any app that gives its title and artist to Android, such as Spotify or Audiobookshelf:

- "Co gra?", "co teraz gra?", "co to za utwór", "co to za piosenka", "co to za muzyka", "jaki to utwór?" and "czego słucham?" say the title and the artist, as the player gives them, for example "Dziwny jest ten świat, Czesław Niemen." For an audiobook the title is what its player gives, often the chapter, and the artist is the author.
- "Kto to śpiewa?", "kto to gra?" and "kto to jest za wykonawca?" say only the artist, for example "Czesław Niemen."

Polite words can come anywhere, as in "Proszę, co gra?", and case and missing diacritics do not matter. When one of the title and the artist is missing, OFFKA says the other. If the artist is missing, it says "Wykonawcy nie znam." after the title, or alone for "Kto to śpiewa?". If a player gives neither a title nor an artist, "Co gra?" says "Odtwarzacz nie podaje tytułu." If nothing was playing when the Session began, including an already paused player, or if the noted player closed during the Session, OFFKA says only "Nic teraz nie gra." A player noted as playing when the Session began is still read while OFFKA holds it paused. OFFKA then speaks the answer, and the music goes on, as after any other answer.

The title and the artist are never logged, never saved on the phone, and never shown after the Session. During the Session OFFKA speaks them and shows them on the phone or car screen. Once it ends, the title and artist are dropped and only the generic answer remains, "Muzyka gra dalej." when a player was read. The log holds only kinds. The Polish voice reads foreign titles by Polish rules, so their pronunciation may be imperfect. OFFKA does not give album names, time left or what played before ("Co grało?" is not understood). It only reads what the player on the phone reports: it does not recognize music by sound or from another device, and needs no internet.

Not tried on the phone with every player yet. Still to check on a Pixel 9: "Co gra?" and "Kto to śpiewa?" with Spotify, ArchiveTune and Audiobookshelf, also while the phone is locked, with only a title, only an artist or no metadata, with a player already paused when the Session starts, with the player closed or changed during the Session, and without notification access. Also to check: how well a foreign title can be understood, the same in the car through AARE, and that "Dziennik" has no title, artist or player name.

### Access to notifications

Android lets an app control other players and read what they play only if it has access to notifications. The "Gotowość" screen opens the switch. Without access, [reading notifications aloud](#reading-notifications-aloud), [replies](#replies), playback commands, asking [what is playing](#what-is-playing), [requested music](#requested-music) and [Do Not Disturb](#do-not-disturb) stop working. Only reading and reply commands look at notifications, and only with "Wiadomości" enabled. Asking what is playing gets the answer from playback control: "OFFKA nie ma dostępu do powiadomień, a bez niego nie steruje odtwarzaniem. Sprawdź ekran Gotowość." The other [quick answers and phone controls](#quick-answers-and-phone-controls) still work.

For an app installed from a file Android may refuse the switch at first. Then open OFFKA's page in Android's settings under Apps, choose "Allow restricted settings" in the menu at the top, and try again.

## Requested music

OFFKA passes the name of an artist, title or album to ArchiveTune (`moe.rukamori.archivetune`, tried on the phone with 16.1.0), which searches for it and plays what it finds:

- "Zagraj", "graj", "puść", "puszczaj", "zapuść", "odtwórz", "odtwarzaj", "posłuchajmy", "posłucham", "posłuchałbym", "posłuchałabym", or "chcę", "chciałbym" or "chciałabym" with "posłuchać", and the name, as in "Zagraj Kuba Badach, Jazzy Christmas". "Muzykę", "utwór", "piosenkę", "album", "płytę" or "zespół" can come before the name and is not searched for.
- "Włącz", "włączaj", "uruchom" or "odpal" needs one of these words, as in "Uruchom muzykę: Robbie Williams", because otherwise an app may be meant.
- Without a name, as in "Zagraj muzykę", it does the same as "Wznów". "Zagraj następny utwór" skips.

It always plays in ArchiveTune, also while Spotify or another player is playing. What played before is stopped for good, also if nothing is found or ArchiveTune is missing. If ArchiveTune plays within 15 seconds, OFFKA stays silent and shows "Gram.". Otherwise it says that ArchiveTune did not start. No screen of ArchiveTune is opened, and it may be closed before.

Known limits:

- ArchiveTune answers with songs only, from its library and from YouTube. After an album is asked for, matching songs play, not the whole album in its order.
- OFFKA does not check whether the music matches, and cannot tell "nothing found" from "no internet".
- After a failure or a cancel ArchiveTune may still start late.

OFFKA itself has no network permission, but the name leaves the phone: ArchiveTune sends it to the internet to search for it. This needs [access to notifications](#access-to-notifications), because ArchiveTune takes commands only from apps that have it.

### Music without a clear command

If OFFKA does not understand the first phrase you say after starting it, and it is no [call written down wrongly](#calls), but it mentions music, such as "Album GTA 6", "Zespół Kult" or "Możesz puścić Kult", it asks, for example "Zagrać: GTA 6?", and plays nothing before you answer:

- "Tak", "jasne", "dobra", "zagraj", "puść to" or the name itself plays it.
- "Nie" makes OFFKA say "Powiedz jeszcze raz." and listen once more.
- A command, such as "Zagraj Niemena", "Pauza" or "Nie, zagraj Niemena", is carried out instead. An [almost right call](#calls), such as "Zadzwonię do Kasi" or "Nie, zadzwonię do Kasi", is asked about.
- "Anuluj" ends the Session.
- After any other answer, or silence, it says that it does not understand and ends.

A name alone, such as "Kuba Badach Jazzy Christmas", is not enough: say "Zagraj" before it. OFFKA asks to repeat it, as with anything else it does not understand. It also asks to repeat if the phrase has more than eight words, begins like one of its commands ("zadzwoń", "otwórz") or like a question ("co", "jaka", "o której"), holds only words such as "halo" or "dobra", or if ArchiveTune or the access to notifications is missing.

## Quick answers and phone controls

These answer from the phone alone and work without the internet, also while the phone is locked under "Wszystko działa" or "Bez danych osobistych", and from the [assistant panel](#start-with-the-assistant-gesture). Commands and results go to [the log](#the-log) only as kinds, never the numbers or words said.

### Quick answers

- **Time:** "Która godzina?", "Która jest godzina?", "Jaka godzina?", "Jaka jest godzina?", "Którą mamy godzinę?", "Który jest czas?" → "Jest 14:20."
- **Date:** "Jaki dziś dzień?", "Jaki dzisiaj dzień?", "Który dziś dzień?", "Jaka dziś data?", "Która data?" → "Niedziela, 27 grudnia 2026." The screen shows digits, but OFFKA says all its times and dates in words: "Jest czternasta dwadzieścia.", "Niedziela, dwudziesty siódmy grudnia dwa tysiące dwudziestego szóstego."
- **Weekday of a day:** "Jaki dzień tygodnia będzie 3 stycznia?", also with "wypada", "jest" or "to", and "jutro", "dziś" or "w piątek" → "Niedziela." A missing day ("Jaki dzień tygodnia będzie?") is not understood.
- **Battery:** "Ile mam baterii?", "Ile masz baterii?", "Jaki poziom baterii?", "Ile procent baterii?", "Jaki stan baterii?" → "78 procent.", and "78 procent. Ładuje się." while charging. If the phone does not report the level, OFFKA says "Nie udało się odczytać baterii."

Time is the phone's local time. OFFKA gives no time in other cities, no weather, and no time and date in one question.

### Calculations and units

- **Sums:** two numbers at a time, with "razy", "plus", "dodać", "minus", "odjąć", "podzielić przez" (or "podziel przez") and "procent z" (or "procent ze"). For example "Ile to 12 razy 7?" → "84.", "Ile to 15 procent z 80?" → "12." and "Ile to 10 podzielić przez 3?" → "Około 3,33." "Ile to" may be left out, and the sum may also start with "Ile wynosi" or "Ile jest".
- Numbers may be written with digits or in Polish words. Polish words cover whole numbers from zero to 999, while digits also go above that. Decimals and fractions work too: "2,5", "2.5", "dwa przecinek pięć", "dwa i pół", "pół", "ćwierć", "półtora" and genitive forms such as "osiemdziesięciu".
- Results have at most two decimal places, with a comma. A rounded result begins with "Około", and one that would be rounded to nothing is "Mniej niż 0,01." A number such as "1.500" is not understood, because it can also mean one and a half; "1500" and "1,5" are clear.
- Division by zero says "Nie da się dzielić przez zero." and gives no result.
- **Units:** length, mass, volume and temperature, only within one kind. Both orders work: "Ile to 5 mil w kilometrach?" → "Około 8,05." and "Ile kilogramów to 10 funtów?" → "Około 4,54." The prepositions are "w", "we" and "na".
- Length: mm, cm, m, km, cal (inch), stopa (foot), jard (yard), mila (mile). Mass: mg, g, dag, kg, tona, funt (pound), uncja (ounce). Volume: ml, cl, dl, l, galon, kwarta (quart), pinta (pint). Temperature: stopnie Celsjusza, Fahrenheita and kelwiny.
- A conversion between different kinds says "Nie da się tego przeliczyć."

There are no currencies and no sums with more than two numbers. Unclear sums and units are not understood, and a minus written before a number is not guessed as a positive one.

### Volume

- "Ciszej", "głośniej", "ścisz muzykę", "przycisz trochę muzykę, proszę", "Możesz ściszyć muzykę?", "Zmniejsz głośność", "Zwiększ głośność", "Podgłoś muzykę" and similar change the music by about 10 percent of its range, at least one level. "Dużo ciszej" or "dużo głośniej" changes it by about 30 percent.
- "Głośność na 50 procent", "Głośność 50 procent", "Muzyka na 50 procent", "Dźwięk na 50%" set the music volume to that percentage. "Wycisz muzykę", "Wycisz" or "Wycisz dźwięk" sets it to nothing.
- "Mów ciszej", "mów głośniej", "Mów dużo ciszej" and the like change OFFKA's own voice in the same way, but never to nothing. Before Android 17 that is the music volume; since Android 17 it is the assistant's own stream.
- OFFKA confirms the level read back from the phone: "Muzyka na 40 procent.", "Mówię na 20 procent.", "Muzyka na 0 procent." When the music is already at the end of the range it says "Muzyka jest już najgłośniej." or "Muzyka jest już najciszej." For its own voice: "Mówię już najgłośniej." or "Mówię już najciszej."
- Android may let the phone reach a lower level than asked, for example with headphones. OFFKA then says the level that was really reached. A fixed output or another failure says "Nie udało się zmienić głośności."
- Ringing, alarms, calls and notifications keep their own volumes and are not changed: "Ścisz dzwonek" and "Głośniej alarm" are not understood.

In a car whose sound system has its own volume, "ciszej" may change only the phone's level, with nothing audible changing. The change is read back from the phone either way. Volume control by voice has not been tried on the phone or in a car yet.

### Flashlight

- "Włącz latarkę" turns the torch on and "Wyłącz latarkę" turns it off; polite forms such as "Czy możesz włączyć latarkę?" and "Zgaś latarkę" work too.
- OFFKA confirms the state read back from the phone: "Latarka włączona." or "Latarka wyłączona." If the torch is already on, it stays on and says so.
- When the camera is in use or the phone has no camera with a flash, nothing changes and OFFKA says "Nie udało się włączyć latarki." or "Nie udało się wyłączyć latarki."

The torch needs no new permission. Android can turn it off when the app that turned it on ends, which may happen some time after a Session. This has not been tried on the phone yet. "Włącz latarkę" never opens an app, and "Włącz Latarnik" still opens the app Latarnik.

### Do Not Disturb

- "Włącz nie przeszkadzać", also with "tryb" and "nieprzeszkadzać", turns Do Not Disturb on until it is turned off. Calls and alarms get through as your phone's Do Not Disturb settings allow.
- OFFKA uses Android's priority mode, never total silence. If Do Not Disturb is already on, the phone's mode is left as it is and OFFKA says "Nie przeszkadzać włączone."
- "Wyłącz nie przeszkadzać", also with "usuń", "skasuj", "odwołaj", "anuluj", "zdejmij" and their infinitives such as "usunąć", "skasować", "odwołać", "anulować", "zdjąć" or "zdejmować", ends only a mode that OFFKA itself turned on. It can do so also after a restart of OFFKA or of the phone. A mode turned on by the user stays on: "Ten tryb włączono na telefonie, więc nie mogę go wyłączyć." When it is already off: "Nie przeszkadzać jest wyłączone."
- Confirmation is read back from the phone: "Nie przeszkadzać włączone." or "Nie przeszkadzać wyłączone." A failure says "Nie udało się włączyć nie przeszkadzać." or "Nie udało się wyłączyć nie przeszkadzać."

It needs the same [access to notifications](#access-to-notifications) as playback, with no new permission. Without it nothing changes and OFFKA says "Nie przeszkadzać jest wyłączone w OFFKA, bo nie ma on dostępu do powiadomień." There is no timed Do Not Disturb ("na godzinę" is not understood), and OFFKA does not change Wi-Fi, Bluetooth or brightness. Do Not Disturb by voice has not been tried on the phone yet.

The manual checks still to do on a Pixel 9 are each control with the phone locked and unlocked, the flashlight ten minutes after a Session, and OFFKA's voice while Do Not Disturb is on. In the car: "ciszej" and "głośniej" with music playing.

## Calls

OFFKA calls people from the phone's contacts, on the phone and in the car. It works while the phone is locked under "Wszystko działa", or from the car's Voice Button with its bypass on. "Bez danych osobistych" and "Nic nie działa" refuse it unless the car bypass applies:

- "Zadzwoń do Karoli", also with "dzwoń do" or "zatelefonuj do", and "Połącz mnie z Karolą".

The name can be inflected, in any order and without diacritics. Before every call OFFKA asks "Zadzwonić do: Karola Nowak?" and calls only after "tak", also if only one contact fits. It then says "Dzwonię: Karola Nowak." and calls. End the Session while it speaks, and there is no call. If the name cannot be said aloud, for example without a Polish voice, there is no call either.

If it is not certain who or which number is meant, it asks that first:

- Two or three contacts or numbers fit: it names them. Answer with the name or a part of it, the kind of number such as "komórka", or "pierwszy", "drugi", "trzeci". The number marked as default in Contacts is used without asking which.
- More contacts fit, or none does: it asks for the first name and surname.
- Only a similar name exists: it asks whether you mean that contact, and waits for "tak" or "nie". A "tak" here is enough for the call.

"Nie", "żaden" and "anuluj" end the Session. Each question is repeated once after an unclear answer.

The recognizer sometimes writes the beginning down wrongly, as in "Zadzwonię do Kasi", "Zadzwonił do Kasi" or "Za dzwon do Kasi". If the name after "do" fits a contact, OFFKA asks "Zadzwonić do: Kasia Zielińska?" and calls only after "tak". If several contacts fit, it first asks which one. If none fits, only a similar one, or only one without a number, OFFKA treats the phrase like any other it does not understand. On a locked phone with "Wszystko działa", it does not ask "Zadzwonić do: …?" because that would name a contact, except in the car from the Voice Button with its bypass on. "Bez danych osobistych" and "Nic nie działa" refuse the call instead. It also treats the phrase as not understood without the [permissions for calls](#permissions-for-calls). "Połącz mnie z" has to be understood exactly.

### Names of contacts

When OFFKA had to ask whom you mean, it remembers the name you said first, once the call has been placed. After "Zadzwoń do Karo" it asks who that is, and from then on it only asks whether to call. A remembered name works only if it is all you said, also inflected. A later choice replaces an earlier one.

The screen "Nazwy kontaktów i aplikacji", opened from the [menu](#the-look), lists these names as they were said, such as "do Karoli". There you can remove them, or type a new one and choose its contact. Only the names and references to the contacts are stored, on the phone and outside backups. Renaming a contact does not break them. The same screen holds [names of apps](#names-of-apps).

### Permissions for calls

OFFKA needs access to contacts and to the phone. It never asks for them during a Session. The "Gotowość" screen opens the app's settings, where you allow both under permissions. It only reads the contacts and never changes them.

Known limits:

- Anyone holding the locked phone can start OFFKA, call your contacts and hear their names, unless you chose "Bez danych osobistych" or "Nic nie działa" or turned calling off in [Options](#options).
- It does not take dictated numbers, and Android does not let such apps call emergency numbers.
- Nicknames, companies and relations saved in Contacts are not searched. Unusual inflections may count only as similar.
- With two SIM cards and no default for calls, Android asks on the phone's screen.
- OFFKA hands the call over to Android and does not know whether it was connected.

### Calling back

- "Oddzwoń", "Kto dzwonił" and "Kto do mnie dzwonił", also with polite words. "Oddzwoń do Karoli" names the person, and "Oddzwoń do niego" means the last caller. The recognizer often writes "oddzwoń" as "odzwoń", "oddwoń" or "oddzwój", which means the same, as does "oddzwonię".
- It looks at missed and rejected calls from the last seven days. Blocked calls never count, and a call no longer counts once you have spoken with that number since, in either direction and for at least a second.
- The newest caller who can be called is told: "Nieodebrane od: Karola, dziś o 14:20. Oddzwonić?" or "Odrzucone od: …". Several missed or rejected calls from the same number, also written differently, are one: "Nieodebrane 3 razy, ostatnio dziś o 14:20, od: Karola." A number not in Contacts is said whole: "numer 600 100 200". A number shared by several contacts names all of them: "Mama lub Tata". Without access to contacts it says the number instead.
- A hidden number is passed over when another number can be called back. When only hidden numbers called, OFFKA says "Dzwonił ktoś z ukrytego numeru, dziś o 14:20. Nie da się oddzwonić." When there is nothing, "W ostatnim tygodniu nie ma nieodebranych połączeń."
- "Tak", "oddzwoń" or "zadzwoń" agrees, also with polite words. OFFKA says "Dzwonię: Karola." and calls the very number that called. "Nie", "żaden" or "anuluj" ends with "Nie dzwonię." One unclear answer is asked again; after another, or silence twice, nobody is called.
- With a name, the person is found as for "Zadzwoń do Karoli". If several fit, the only one who called is used. OFFKA asks the same question, for example "Nieodebrane od: Karola Nowak, dziś o 14:20. Oddzwonić?", and the number that called is called only after a yes. If that person did not call, it is an ordinary call, so if OFFKA has to ask whom you mean, your answer is remembered as usual.
- Calling back is off until you turn it on in [Options](#options), even if Android has given the permission by itself. It also needs "Dzwonienie" on. While it is off the log of calls is never read: "Oddzwoń" says "Oddzwanianie jest wyłączone w opcjach OFFKA.", and "Oddzwoń do Karoli" is an ordinary call. With "Dzwonienie" off, both say "Dzwonienie jest wyłączone w opcjach OFFKA."
- Turned on without the permission, "Oddzwoń" says "Oddzwanianie nie działa, bo OFFKA nie ma uprawnienia do rejestru połączeń." The item in "Gotowość" then says "Wyłączone. Brakuje uprawnienia do rejestru połączeń." and opens the app's settings; you can also turn calling back off in "Opcje" without granting it. A log that cannot be read, or takes over 5 seconds, gives "Nie udało się odczytać połączeń." A named request in either case is an ordinary call, unless the contacts take over 5 seconds too. If only the contacts are too slow, "Oddzwoń" says the number instead of the name. Without permission to call, OFFKA names who called and says "Nie mogę oddzwonić, bo OFFKA nie ma uprawnienia do telefonu." without asking.

The permission for the phone's log is `READ_CALL_LOG`. The default assistant role includes it, so Android may give it without asking once OFFKA declares it; the "Oddzwanianie" switch in "Opcje" still stays off until you turn it on. The permission is hard-restricted: the installer has to allow it. `adb install` does so by default; another way of installing may not, and then Android's settings offer no permission for it.

Calling back shows only the newest caller. It has no list of all missed calls, offers no next caller after "nie", marks nothing as seen, and sends no message or voicemail. It never changes, stores or copies the phone's log; OFFKA's own log holds only result kinds and counts. Anyone holding the locked phone can make OFFKA call back the newest caller after agreeing when the lock options allow it. Not tried on the phone yet, including whether Android gives the permission by itself and whether calling back works while locked.

## Messages

OFFKA sends a new SMS to one of your contacts, only after reading it back and hearing "tak":

- "Wyślij SMS do Karoli: będę za 5 minut", "Napisz SMS do Karoli: …", "Napisz wiadomość do Karoli: …", "Wyślij wiadomość do Karoli: …" or just "Napisz do Karoli: …". Also "SMS do Karoli", "Wiadomość do Karoli" and "Eska do Karoli" without a verb, and "Napisz mi SMS do Karoli". "Wyślij do Karoli" without "SMS" is not understood as a message.
- The name ends at a colon followed by a space or the end, if the recognizer wrote one; a colon inside the text, as in "17:30", stays in it. Otherwise the contacts decide: the most words after "do" that fit a contact are the name, and the rest is the text. "Napisz do Karoli Nowak będę później" sends "Będę później".
- Without a text OFFKA asks "Jaka treść?". While you dictate it, a pause of 1.2 seconds ends the text instead of the usual 0.5. In the car a text dictated after "Jaka treść?" may last up to 30 seconds; a text spoken in the Command itself is still limited to 12 seconds, as any Command.
- The recipient is found as for [calls](#calls), with [remembered names](#names-of-contacts) and the same questions. A name remembered after an SMS is stored as "do Karoli", the same as for calls, so a name learned for an SMS changes whom OFFKA calls, and the other way round. Of several numbers the only mobile one is used, otherwise the default one, otherwise OFFKA asks which.
- The text is sent as it was recognized, with a capital first letter and with Polish letters, even if that makes it several SMS parts. OFFKA never changes the words.

Before sending, OFFKA reads all of it back: "SMS do: Karola Nowak. Treść: Będę za 5 minut. Wysłać?" Only a clear "tak", or "tak, wyślij", after the end of that reading sends. "Wyślij" alone and "tak, ale nie teraz" are unclear: OFFKA reads it back once more, and after a second unclear answer sends nothing. Silence, a reading that was not heard in full, a second press, a stop, or the sound being taken by a call before "tak" was understood send nothing either. After "nie" OFFKA asks for the text once more and reads it back again; a second "nie" ends. "Anuluj" ends at once. Where OFFKA answers, it says "Nie wysyłam.", also when no text came after "Jaka treść?" was asked twice.

What was read back is what is sent: the recipient, the number and the text are not looked up again, even if the contact is renamed or its number changed meanwhile. The SMS is sent once and never repeated by itself. Then OFFKA says how it went:

- "Wysłane." once Android has reported every part as sent.
- "Nie udało się wysłać SMS-a, bo nie ma zasięgu.", as in plane mode, or "Nie udało się wysłać SMS-a." when the network refuses it.
- "Nie wiem, czy SMS wyszedł. Sprawdź w aplikacji wiadomości." when the network says nothing within 10 seconds. It may still have gone.
- "Wybierz w ustawieniach telefonu kartę SIM do SMS-ów." with two SIM cards and none chosen for SMS. Nothing is sent.

A stop after sending began does not undo the SMS: once "tak" was understood, the SMS goes even if you end the Session. Because OFFKA is not the phone's app for SMS, Android itself stores what was sent, and your messaging app shows it.

### A new WhatsApp message

Say “Napisz do Karoli na WhatsApp: będę za 5 minut”. If you give only the recipient, as in “Wyślij WhatsApp do Karoli”, OFFKA asks “Jaka treść?”. You can also say “na WhatsAppie” or “przez WhatsApp”. A colon separates the recipient from the text: “Napisz do Karoli: mam nowy numer na WhatsApp” is an SMS. Choosing a number and correcting the text once after “nie” work as for SMS.

After the full read-back ending in “Przygotować?”, say “tak”. OFFKA opens the chat with the text filled in. **Check the recipient and text, then tap Send yourself.** Only WhatsApp can tell you if the number is unregistered. OFFKA keeps no draft and never sends an SMS as a fallback.

Turn on “Wiadomości” and allow contacts access. The phone must be unlocked, even in the car. In the car the chat opens on the phone and OFFKA needs permission to display over other apps. Polish numbers can be written as `600100200`, `0600100200`, `48600100200`, `+48 600 100 200` or `0048 600 100 200`. Spaces (including non-breaking spaces), parentheses, dots and hyphens are ignored. Use “+” or “00” for foreign numbers. Only ordinary WhatsApp (`com.whatsapp`) is supported, for one person, without groups or attachments. When “Wiadomości” is on but WhatsApp is disabled or absent, “Gotowość” shows “Wyłączone. Brakuje aplikacji WhatsApp.” without an “Otwórz Opcje” button. This does not count as a problem. Opening the chat still needs testing on a phone.

### SMS permissions

Messages are off until you turn "Wiadomości" on in [Options](#options), even if Android has given the permission by itself. While off, nothing is read: "Wiadomości są wyłączone. Włącz je na ekranie Gotowość." Without the permission: "Wiadomości są wyłączone, bo OFFKA nie ma uprawnienia do SMS-ów.", and without access to contacts "…do kontaktów." The item "Wiadomości" in "Gotowość" shows either. An SMS is personal: "Bez danych osobistych" and "Nic nie działa" refuse it on the locked phone, unless the car's bypass applies. Under "Wszystko działa", anyone holding the locked phone can send an SMS to your contacts after the reading.

The permission is `SEND_SMS`. Like `READ_CALL_LOG` it belongs to the default assistant role and is hard-restricted, so the [same notes](#calling-back) about Android giving it by itself and about installing apply. OFFKA still has no network permission. Its own log holds only the kind of result, the number of parts and times, never the text, name or number.

Known limits: no dictated numbers, no several recipients, no sending later and no pictures. Not tried on the phone yet, including whether Android gives the permission by itself, long messages, plane mode, and whether normal pauses in dictation are kept together.

### Reading notifications aloud

In “Opcje”, enable “Wiadomości”, open “Powiadomienia czytane na głos” and search for the apps to include. None are selected initially. Reading requires [notification access](#access-to-notifications).

With “Wszystko działa”, anyone holding the locked phone can hear conversation names, senders and message content. “Bez danych osobistych” and “Nic nie działa” require unlocking first. The car Voice Button bypasses this restriction when “W samochodzie działa mimo blokady” is enabled.

After an unclear answer OFFKA asks once more. A second unclear answer ends the session without reading. Other responses:

- No apps selected: “Nie wybrano aplikacji do czytania powiadomień. Wybierz je w Opcjach.”
- Only other apps have messages: “Nie ma powiadomień z wybranych aplikacji.”
- No messaging notifications: “Nie ma powiadomień z wiadomościami.”
- Access unavailable: “Nie mogę odczytać powiadomień, bo OFFKA nie ma dostępu do powiadomień.”
- Notification gone: “Tej wiadomości nie ma już w powiadomieniach.”

Ask “Co mam w powiadomieniach?”, “Jakie mam powiadomienia?”, “Co przyszło?” or “Sprawdź powiadomienia” for a conversation count and names with apps, newest first. Answer “Przeczytać pierwszą?” with “tak”, “pierwszą” or “przeczytaj”. “Nie”, “anuluj” and silence decline. If the first notification disappears, OFFKA stops.

“Przeczytaj wiadomość”, “Przeczytaj powiadomienie” or “Przeczytaj ostatnią wiadomość” reads the latest message immediately, e.g. “Rodzina, Signal: Karola: Już jadę.” Missing text gives “Treść jest ukryta.” Start a separate session to reply with “Odpisz”.

OFFKA checks active MessagingStyle notifications on demand, skips group summaries and never marks messages read. Only selected package names are saved locally. Logs omit names, apps and text.

### Replies

If OFFKA asks "Czy chodzi o …?", say "tak" to choose that conversation or "nie" to stop. For "WhatsApp czy SMS?", say the app name. If it lists different people, say the full name. Choosing a conversation still leaves the separate confirmation before sending.

- No access: "Odpisywanie jest wyłączone, bo OFFKA nie ma dostępu do powiadomień."
- No eligible notification: "Nie ma wiadomości, na którą mogę odpisać." No match for a person: "Nie ma wiadomości od tej osoby, na którą mogę odpisać."
- Groups only: "Czekają tylko wiadomości z grup. Podaj nazwę grupy." If you omit the group name after "w grupie", you hear "Podaj nazwę grupy." An unknown group gives "Nie ma takiej grupy, na którą mogę odpisać." Repeat the command with the group name.
- If the conversation disappears: "Tej wiadomości już nie ma w powiadomieniach, więc nie mogę odpisać." If the app refuses: "Nie udało się odpisać."
- If you stop during handoff or it takes longer than 10 seconds: "Nie wiem, czy odpowiedź została przekazana. Sprawdź w aplikacji wiadomości." Check before trying again. OFFKA never retries automatically.

Say "Odpisz: już jadę" to answer the newest individual conversation, or "Odpowiedz Karoli: już jadę". Say "Odpisz Karoli na WhatsApp" to choose an app. Without text you hear "Karola, WhatsApp. Jaka treść?" Name a group explicitly: "Odpisz w grupie Rodzina". OFFKA identifies it as a group and asks when several conversations match.

Replies need "Wiadomości" and [notification access](#access-to-notifications). The same personal command lock and car options as for SMS apply. Anyone who can use personal commands can hear the name and app and reply. “Odpisz” uses metadata and reply buttons of active MessagingStyle notifications. The app selection for reading does not restrict replies.

Listen for "Odpowiedź do: Karola, WhatsApp. Treść: Już jadę. Wysłać?" The same confirmation, correction and cancellation rules as for SMS apply. After "tak", OFFKA checks the same notification and name again and uses its current reply button once. If it disappeared, there is no fallback. "Przekazane do WhatsApp." means the app took the reply; delivery is unknown. This works with any app offering a compatible notification, including SMS, Signal and Telegram. Device testing is pending.

## Apps

- "Otwórz Audiobookshelf", also with "uruchom", "włącz", "włączaj" or "odpal", and with "aplikację" or "apkę" before the name.

OFFKA looks among the apps in the phone's list of apps, by the names shown there. The name can be inflected, said in part, or be written together or apart, as in "Archive Tune". It says "Otwieram: Audiobookshelf." while the app appears.

If it is not certain, it asks, as for [calls](#calls):

- An app whose whole name was said opens at once: "Otwórz Mapy" opens "Mapy", also if there is "Mapy offline".
- Two or three apps fit: it names them. Answer with the name or a part of it, or "pierwsza", "druga", "trzecia".
- More apps fit: it says how many, and asks for the full name.
- Only a similar name exists: it asks whether you mean that app, and waits for "tak", its name or "nie". A name written down as it sounds in Polish counts as similar too: "odiobuk szelf" is Audiobookshelf, and "jutub" is YouTube. If the sound fits better than the letters, that app is asked about.
- Several apps have the same name: it asks "Są 2 aplikacje Zegar. Pierwsza czy druga?"

"Włącz", "włączaj", "uruchom" and "odpal" with a word such as "muzykę", "utwór" or "album" are about [music](#requested-music). Say "Otwórz Muzyka" or "Włącz aplikację Muzyka" for an app of such a name.

On the phone, apps open only while it is unlocked. While it is locked, OFFKA names no installed apps either. In the car the app opens on the car's screen through AARE (`car_open`), also while the phone is locked when the lock options allow it, and never on the phone instead. OFFKA must be the assistant chosen in AARE. Turning off "Otwieranie aplikacji" in [Options](#options) refuses it everywhere without reading the list of installed apps.

### Names of apps

You can give an app names of your own, for example "audiobooki" for Audiobookshelf. "Otwórz audiobooki" then opens it, on the phone and in the car. Type the name on the screen "Nazwy kontaktów i aplikacji", tap "Wybierz aplikację" and choose the app from the list, which you can filter by name. This works without access to contacts. An app can have several names, but a name has only one app: if another app has it, the screen says which one, and replaces it only after "Zmień". A contact can have the same name, because "zadzwoń do" never means an app.

OFFKA also remembers a name by itself. When it asked "Czy chodzi o aplikację Audiobookshelf?", you said "tak" and the app opened, it does not ask about that name again. If you confirmed a wrong app, remove the name on the screen. It learns nothing:

- when it asked you to choose. If "Otwórz Audiobookshelx" is as close to "Audiobookshelf" as to "Audiobookshelv", it asks "Którą aplikację: Audiobookshelf czy Audiobookshelv?" each time;
- when the end of the command may be missing, or when AARE opened another app or none. If AARE does not say which app it opened, your "tak" counts;
- when the name is already one of yours. Only you replace those, on the screen.

What to know about these names:

- Your own name goes before the names of installed apps. It works only if it is all you said, also inflected, and written together or apart.
- If its app is not installed, OFFKA says that there is no such app and opens no other, not even an installed app that is really called so. Remove the name on the screen to open that one. The screen marks such names, and they work again once the app is installed.
- If what you said fits two of your names and the app of one is not installed, OFFKA asks before it opens the other.
- If your names cannot be read, OFFKA asks "Czy chodzi o aplikację …?" before it opens any app. If it finds none, it says that it could not open the app.
- After "włącz", "uruchom" and "odpal", words about [music](#requested-music) still come first. For such a name say "otwórz".
- Only the name and a reference to the app are stored, on the phone and outside backups.
- Names of apps have not been tried on a phone yet.

### Limits of opening apps

- In the car only apps that AARE offers there open. AARE may take another app with a similar name. OFFKA then says which one was opened, or that it does not know.
- AARE opens screens of its own for "Home", "Dashboard", "Map", "Apps", "App list" and "Launcher". OFFKA does not ask it for apps of these names, and says that they do not open in the car.
- AARE's bar can cover a part of the opened app until AARE closes it, about 9 seconds after the answer.
- Nothing but the position tells apps of one name apart, and OFFKA cannot say which is which. Of more than three only the first three can be chosen. In the car AARE chooses among them.
- Android can block the opening of an app without telling OFFKA, which then still says "Otwieram". This was seen on the phone with a test app that had no window on the screen. OFFKA has one when it opens an app.
- After "AARE nie odpowiada" the app can still open late.
- Apps of a work profile or of another user of the phone are not found.
- OFFKA closes no apps, opens no place inside an app and does not remember which of several apps you chose, unless their name was only similar and all of them have the same one.
- Opening apps has not been tried on the phone, with AARE's desktop head unit or in a car yet.

## Timers and alarms

The phone's own clock app sets them, without opening a screen. They work the same on the phone and in the car, also while the phone is locked under "Wszystko działa" or "Bez danych osobistych". OFFKA itself has not been tried with the clock on the phone yet, only a small test app.

- **Timer:** "Ustaw minutnik na dziesięć minut", also with "włącz" or "nastaw", "minutnik dziesięć minut", "odlicz pół godziny". From one second to 24 hours, in words or digits: "godzinę i 15 minut", "półtorej godziny", "kwadrans", "90 sekund".
- **Alarm:** "Obudź mnie o szóstej trzydzieści", "ustaw budzik na siódmą", also with "nastaw", "budzik na siedemnastą", with the hours of [the calendar](#adding-an-event), and "obudź mnie za osiem godzin" with every length a timer can have. It rings the next time this hour comes. What it is for can be said in one word after "do" or "na", as in "do pracy" or "na pociąg", and is left out.
- **Repeated alarm:** "codziennie", "w dni robocze", "od poniedziałku do piątku", "w weekendy", "w soboty", "w poniedziałki i środy", "w każdą niedzielę".

"Możesz ustawić minutnik na 10 minut", "możesz mnie obudzić o siódmej rano" and "proszę ustawić budzik na siódmą" work too.

OFFKA repeats what it sets: "Ustawiam minutnik na 10 minut.", "Ustawiam budzik na jutro, 6:30.", "Ustawiam budzik w dni robocze, 6:30." The clock tells nobody whether it did so, which is why OFFKA does not say "ustawione".

An hour from one to eleven without "rano", "po południu", "wieczorem" or "w nocy" is asked about: "Rano czy po południu?" It is not if the day leaves only one half: "dziś o siódmej" said at noon is 19:00, and "jutro o siódmej" is 7:00, because 19:00 tomorrow is more than a day away. In the calendar the likely one is taken instead, but an alarm at the wrong half of the day is worse. "Wieczorem", "w nocy" or an hour such as "siedemnasta" is an answer too. "Dziś o pierwszej w nocy" said from 16:00 on is the coming night. Midnight belongs to the end of the day that was said, so "w soboty o północy" is "w nocy z soboty na niedzielę". OFFKA also asks for a missing or unclear length, hour or day, and whether it understood a phrase whose end it may have missed. "Nie", "żaden" and "anuluj" end the Session.

### The permission for timers and alarms

OFFKA needs the permission "Wyświetlanie nad innymi aplikacjami". Without it Android silently keeps the clock from starting while nothing of OFFKA is on the screen, as in the car, and OFFKA could not notice. It draws nothing over other apps. Without the permission nothing is sent to the clock, on the phone either, and OFFKA says so. The item "Minutniki i budziki" of the "Gotowość" screen opens Android's screen for it. It is never asked for during a Session.

Known limits:

- Nothing is cancelled, changed or listed by voice. To "wyłącz budzik" and the like OFFKA says that it does not do that. It cannot tell how much of a timer is left. Use the clock app.
- An alarm for another day than the one on which its hour comes next is refused. "Jutro o północy" is too.
- "W niedziele" sounds like "w niedzielę", so alone it is one Sunday. Say "w każdą niedzielę".
- Timers and alarms get no names. With any other word than one after "do" or "na", as in "na poranny trening", "na weekend" or "codziennie oprócz niedzieli", the alarm is not understood. For a timer OFFKA then asks how long.
- On the night the clocks go back an hour comes twice, and the clock takes the later one. If "za dwie godziny" is the earlier one, OFFKA asks for an hour.
- "Za 10 sekund" is no time for an alarm, because the clock knows only minutes.
- "Włącz budzik" does not turn on an alarm that you have made.
- All of them have the label "OFFKA" in the clock. Without it the clock would turn on an alarm of your own for the same hour instead of adding one.
- Of several clock apps OFFKA uses the one chosen in Android, or else the phone's own.
- Anyone holding the locked phone can set timers and alarms when "Wszystko działa" or "Bez danych osobistych" is chosen.

## Calendar

These work the same on the phone and in the car, also while the phone is locked under "Wszystko działa" or from the car's Voice Button with its bypass on. "Bez danych osobistych" and "Nic nie działa" refuse them. They have not been tried on the phone yet.

### Adding an event

- "Dodaj spotkanie jutro o dziesiątej z Karolą", also with "zapisz", "wpisz" or "wstaw". It counts as this command if a day, an hour, "do kalendarza", "w kalendarzu" or "wydarzenie" is said.

The name is what is left, not inflected: "Dodaj dentystę jutro" gives "Dentystę". Android has to confirm the event first. Then OFFKA repeats all of it: "Dodane: Spotkanie z Karolą, piątek 8 stycznia, od 10:00 do 11:00."

- **Day:** "dziś", "jutro", "pojutrze", "w piątek" (the next one after today), "w przyszły piątek" (that of the next week), "za trzy dni", "za tydzień", "za dwa tygodnie w piątek" (the Friday of that week), "3 stycznia", "trzeciego stycznia 2028".
- **Hour:** "o dziesiątej", "na dwunastą", "o 10:30", "wpół do ósmej", "za piętnaście ósma", "w południe", "od dziesiątej do dwunastej", "za dwie godziny", also with "rano", "po południu", "wieczorem" or "w nocy". Without such a word, one to six is in the afternoon and seven to eleven in the morning. If that has passed today, it is the other half of the day: "dziś o dziesiątej" said at 20:00 is 22:00. An end is the next time its hour comes after the start: "od piątej do siódmej" is 17:00 to 19:00, and "od dwudziestej drugiej do szóstej" ends the next morning.
- Without an end the event lasts one hour, and without an hour all day. "Urodziny", "imieniny" and "rocznica" without an hour repeat every year.
- **Alert:** one hour before, and for whole days the day before at 9:00. Or say "przypomnij pół godziny wcześniej", "przypomnij dzień wcześniej" or "bez przypomnienia". If it is too late for the alert, OFFKA says so. The notification comes from the phone's calendar app, not from OFFKA.

OFFKA asks for a missing name or day, and for a day or hour that is unclear, such as "od piątku do niedzieli", "około dziesiątej" or "przed ósmą". The answer about the name can hold the day and the hour too. "Nie", "żaden" and "anuluj" end the Session.

### Reminders

- "Przypomnij mi o siedemnastej, żeby kupić mleko", "przypomnij mi jutro o ósmej o lekach", "przypomnij mi za pół godziny o praniu", also with "przypominaj", "ustaw przypomnienie" or "dodaj przypomnienie".
- "Przypominaj mi codziennie o ósmej o lekach", also "co tydzień", "w każdy poniedziałek", "w niedziele", "co miesiąc dziesiątego", "co roku 3 stycznia".

A reminder is an event of 15 minutes in the [same calendar](#which-calendar), with an alert at its start. It does not mark you as busy. The notification comes from the phone's calendar app: OFFKA shows none, says nothing when the time comes and keeps no list. Once Android has confirmed the event with its alert, OFFKA repeats all of it: "Przypomnę jutro, 28 grudnia, o 17:00: Kupić mleko."

What to remind of is kept as spoken, without "żeby", "aby", "by" or "że", but with "o": "O lekach". Another command in it, as in "żeby zadzwonić do mamy", is not carried out. Days and hours are those of [events](#adding-an-event). An hour without a day is the next time it comes. "Za pół godziny" is rounded up to the next full minute. A time less than 10 seconds away counts as passed, because Android might get the event too late for its alert. Without an hour OFFKA always asks "O której?", and a "wieczorem" said before counts for the answer. It also asks what to remind of, when, on which day of the month or the year, and about anything unclear. "Nie", "żaden" and "anuluj" end the Session.

- Once an hour is said, another time after "żeby" or "że" belongs to what to remind of: "jutro o ósmej, żeby zadzwonić o dziesiątej". A repetition or a "jutro" at the very end still counts for the reminder. After "codziennie", a weekday there stays in what to remind of. For another day there, as in "o ósmej, żeby pójść do dentysty w piątek", OFFKA asks which day is meant.
- A repeated reminder has no end. Remove it in the calendar app. Other repetitions, such as "co drugi dzień", "w poniedziałki i środy", "co wieczór", "co kwartał" or "codziennie od jutra", are refused. So are exceptions and ends, wherever they are said: "oprócz niedzieli", "przez tydzień", "do piątku". With "co miesiąc" a day such as "do dziesiątego", and with "co roku" any date, is a deadline and stays in what to remind of.
- "W niedziele" is every Sunday and "w niedzielę" is one. They sound alike, so it depends on which of them is recognized. The answer tells which it is.
- "Co miesiąc" on the 31st leaves out the shorter months, and "co roku" on 29 lutego all but the leap years. If the clocks skip the hour of a repeated reminder on its first day, OFFKA begins with the next day that has it. What the calendar does when they skip it later has not been tried.
- Nothing is snoozed, changed or removed by voice, and nothing depends on a place or a person.
- The calendar app decides about the sound, and Do Not Disturb can silence it. If the calendar is synchronized, other devices may remind you too.

### Hearing the plan of a day

- "Co mam dziś w kalendarzu?", "Co mam jutro?", "Jaki mam plan na piątek?"

It names up to three events of the calendars that the phone's calendar app shows, and how many more there are. Of today it leaves out what has ended. Declined events are left out too. Reminders are named like any other event.

### Which calendar

The screen "Kalendarz", opened from the [menu](#the-look), lists the calendars that accept events. Choose one there. Without a choice OFFKA uses the only shown one, or of several the one that Android marks as main. It uses a hidden one only if you choose it. OFFKA stores the ID of the chosen calendar and a hash of its account and name. After you rename it, choose it again.

OFFKA never asks for the permission during a Session. The "Gotowość" screen opens the app's settings, where you allow the calendar.

Known limits:

- OFFKA changes and deletes no events, invites nobody, and searches for nothing ("Kiedy mam dentystę?"). A length ("na dwie godziny") that you say stays in the name and has no other effect.
- Repeated events such as "co piątek" are refused, except birthdays and the like every year. A [reminder](#reminders) can repeat. "Prezent na urodziny" is no birthday.
- After "o", "na" and similar words an ordinal is mostly an hour. OFFKA knows common exceptions such as "o pierwszej pomocy" or "na drugą dawkę", but another name of this kind can be taken for an hour, which you hear when it is repeated. The other way round, "o drugiej grupy" or the like can lose its hour.
- Of the alert only how long before can be said. With anything else about it, such as "przypomnij o dziewiątej", the whole command is not understood.
- With "do listy", "do notatek", "do playlisty" and the like it is no event, unless "do kalendarza" is said too.
- A yearly event on 29 lutego appears only in leap years, although OFFKA says "co roku".
- "Rano" or "wieczorem" without an hour stays in the name, and the event lasts all day. Midnight as a start is asked about, because it could be of either day.
- An event already handed to Android stays when you end the Session. If Android has not answered by then, or within 5 seconds, OFFKA does not know whether it was added, and says so.
- Anyone holding the locked phone can hear and add events, and set reminders under "Wszystko działa". Choose "Bez danych osobistych" or "Nic nie działa" in [Options](#options) to refuse them.

## Speech

Speech is recognized on the phone by Marmalade STT (`app.marmalade.stt`, written against version 1.3.1). Install it and add an engine that supports Polish. OFFKA records the audio itself, keeps it in memory only and has no network permission.

Answers are spoken by the phone's default text-to-speech engine, which needs a Polish voice (for example SherpaTTS with one installed). Choose the engine in the system settings. Without a Polish voice the answers appear only on the screen.

### The start sound

Two short rising notes mean "speak now". They are the same on the phone, in a headset and in the car. OFFKA computes them itself, from the notes of `1-dwa-w-gore` in [`make_sounds.py`](experiments/sounds/make_sounds.py). They come only once the microphone gives sound. If it does not, there are none, and OFFKA says what is wrong.

On the phone, including with a wired headset, OFFKA opens the microphone while asking a question or prompting you to repeat or say a command again. It discards audio recorded until it finishes speaking. By default the notes follow immediately. To answer without waiting for the notes, turn off **Opcje → Funkcje → Dźwięk startowy po odpowiedzi**. The first listening in every Session always has the sound. In the car and in Sessions started with a Bluetooth headset button, both the sound and microphone timing stay the same.

Speak when they have ended. What was recorded until then is thrown away, so that the notes do not get into the text. That includes a short silence after them, in which they travel through the speaker and back into the microphone: 150 ms on the phone, and 250 ms in the car, in a headset, and when anything else connected by Bluetooth plays the phone's sound. These lengths are estimates and have not been tried with the new sound yet. If the notes get into the text, the silence is too short. If the first word is cut off, it is too long.

From the end of the sound the screen shows "Słucham" on the phone. Marmalade may still be getting ready then, for up to 15 seconds after the microphone began to give sound. What you say meanwhile is kept for it. If it is not ready by then, OFFKA says that recognition failed. If the microphone itself pauses while the sound plays, or Android drops a part of the recording, as much is missing from the beginning of what you say.

If the phone's microphone gives only silence without any noise for 2 seconds, OFFKA takes it for one that does not work.

In a Bluetooth headset the sound can be played as sound of a call, which has a volume of its own.

While the main screen or the panel is open, the volume buttons are directed to the volume of OFFKA's voice and start sound (not tried on the phone yet). Since Android 17 this volume is separate from that of music. Before, it is the same, so music changes with it. On OFFKA's other screens the buttons do what they do elsewhere in Android.

OFFKA does not notice that its voice is turned down to nothing. A contact is then called although the name was only shown.

## Code

- `core/`: pure Kotlin, no Android. Decisions and all spoken and displayed Polish text.
- `app/`: the Android app.
- `experiments/`: measurement scripts and start-sound candidates; not part of the app.

## Build

You need a JDK (24 is tested) and an Android SDK with `platforms;android-37.1` and `build-tools;37.0.0`. Point `ANDROID_HOME` at the SDK, or put `sdk.dir=/path/to/sdk` in `local.properties`.

```sh
git clone https://github.com/kusznier/Offka.git
cd Offka
./gradlew build                 # everything, with tests and lint
./gradlew :app:installDebug     # install the debug build on a connected phone
```

The debug build is `app.kusz.offka.debug`. It installs next to the release build, `app.kusz.offka`.

## Release key

Android accepts an update only if it is signed with the same key as the installed app. Create the key once, keep it outside this repository and back it up together with its password. If it is lost, the app has to be uninstalled before a new version can be installed.

```sh
mkdir -p ~/.offka
keytool -genkeypair -keystore ~/.offka/release.p12 -storetype PKCS12 \
  -alias offka -keyalg RSA -keysize 4096 -validity 10000
```

`keytool` asks for the password. In a PKCS12 file the key and the keystore share it.

## Signed release

Put these in `~/.gradle/gradle.properties`, which is outside the repository, or set environment variables with the same names:

```properties
OFFKA_KEYSTORE_FILE=/Users/you/.offka/release.p12
OFFKA_KEYSTORE_PASSWORD=...
OFFKA_KEY_ALIAS=offka
OFFKA_KEY_PASSWORD=...
```

```sh
./gradlew :app:assembleRelease
"$ANDROID_HOME/build-tools/37.0.0/apksigner" verify --print-certs app/build/outputs/apk/release/app-release.apk
```

The `apksigner` command needs `ANDROID_HOME` to be set, even if `local.properties` names the SDK for Gradle.

Without these values the build still succeeds and produces `app-release-unsigned.apk`, which cannot be installed. With only some of them the build stops and names the missing ones.

Raise `versionCode` in `app/build.gradle.kts` for each release you install.

## Automatic builds and releases

The repository has two GitHub Actions workflows in `.github/workflows/`:

- **Build and test** (`android.yml`) — on every push to `main`, pull request and manual run: builds the project and runs tests and lint. It publishes no debug build.
- **Release signed APK** (`release.yml`) — on a `v*` tag or manual run: builds the signed APK, verifies its signature and, for tags, creates a GitHub Release with `app-release.apk` (the APK artifact is also available in Actions).

To publish a version:

1. Raise `versionCode` (and `versionName`) in `app/build.gradle.kts`.
2. In GitHub → Settings → Secrets and variables → Actions add secrets:
   - `OFFKA_KEYSTORE_BASE64` — the `.p12` keystore encoded in Base64: `base64 < ~/.offka/release.p12 | tr -d '\n' | pbcopy`,
   - `OFFKA_KEYSTORE_PASSWORD`, `OFFKA_KEY_ALIAS`, `OFFKA_KEY_PASSWORD`.
3. Create and push a tag: `git tag v0.2.0 && git push origin v0.2.0`.

Without signing secrets the release workflow stops with a clear error; ordinary builds and tests work without them.

## License

MIT, see [LICENSE](LICENSE). Copyright (c) 2026 kusz.
