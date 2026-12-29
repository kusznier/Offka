# <img src="docs/icon.png" alt="Ikona OFFKA" width="64" height="64" align="middle"> OFFKA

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

- **Basics:** [Project status](docs/usage-en.md#project-status), [What you need](#what-you-need), [Epic status](#epic-status), [Language and what it needs](docs/usage-en.md#language-and-what-it-needs), [Polish speech offline](docs/usage-en.md#polish-speech-offline), [How it works](docs/usage-en.md#how-it-works)
- **Phone:** [The look](docs/usage-en.md#the-look), [Options](docs/usage-en.md#options), [Is everything ready](docs/usage-en.md#is-everything-ready) ([The log](docs/usage-en.md#the-log)), [Start with the assistant gesture](docs/usage-en.md#start-with-the-assistant-gesture), [Start from a headset](docs/usage-en.md#start-from-a-headset)
- **Car:** [In the car](docs/usage-en.md#in-the-car)
- **Features:** [Navigation](docs/usage-en.md#navigation), [Playback](docs/usage-en.md#playback), [Requested music](docs/usage-en.md#requested-music), [Quick answers and phone controls](docs/usage-en.md#quick-answers-and-phone-controls), [Calls](docs/usage-en.md#calls), [Messages](docs/usage-en.md#messages), [Apps](docs/usage-en.md#apps), [Timers and alarms](docs/usage-en.md#timers-and-alarms), [Calendar](docs/usage-en.md#calendar)
- **Speech:** [Speech](docs/usage-en.md#speech)
- **For developers:** [Code](docs/development-en.md#code), [Build](docs/development-en.md#build), [Release key](docs/development-en.md#release-key), [Signed release](docs/development-en.md#signed-release), [Automatic builds and releases](docs/development-en.md#automatic-builds-and-releases), [License](docs/development-en.md#license)

## What you need

| Item / app | For what | Required | Notes |
|---|---|---|---|
| Android 13+ phone | The whole app | Yes | `minSdk 33`; tested on a Pixel 9 with GrapheneOS, target Android 17 |
| **Marmalade STT** (`app.marmalade.stt`) | Polish speech recognition | Yes | An engine with Polish; "Gotowość" recommends the best (Cohere Transcribe 2 Nano or Canary 1B v2) |
| Speech engine with a Polish voice (e.g. SherpaTTS) | Spoken answers | Yes | Without a Polish voice answers are shown only |
| **AARE** (`net.prototux.aare`, 1.6.0+) | Car: screen, voice button, assistant | In the car only | Choose OFFKA as AARE's assistant; **Android Auto is not supported** |
| **Vela** (`app.vela`, 0.5.3874) | Navigation on the phone and in the car via AARE | For navigation | **Google Maps is not supported** |
| **ArchiveTune** (`moe.rukamori.archivetune`, 16.1.0) | Music on request | For requested music | Other players can be controlled through notifications |
| **WhatsApp** (`com.whatsapp`) | Message drafts and replies | Optional | Ordinary WhatsApp only, not Business |
| SMS app, contacts, phone | SMS, calls, calling back | Depending on features | Need SMS, contacts, phone and call-log permissions |
| Notification access | Playback control, "what is playing", Do Not Disturb, replies and reading notifications | For those features | One Android permission |
| Calendar and clock app | Events, reminders, plan of the day, timers, alarms | Depending on features | The clock needs "Display over other apps" permission |
| Google Maps | Navigation | **Not supported** | OFFKA opens routes in Vela |
| Android Auto | Car | **Not supported** | AARE is used instead |
| Google account / cloud | — | No | OFFKA has no network permission and uses no cloud |

## Epic status

As of 29 December 2026. `In review` means built, automatically reviewed and waiting for phone checks or confirmation; `Ready for development` means the spec is ready but code is not written yet.

| Epic | Status | Done | In review / to try | Backlog |
|---|---|---|---|---|
| **Epic 1: "Prowadź do domu"** | In progress | 1.1–1.7: hearing and seeing words, short conversation, navigation on the phone and in the car, starting as the assistant, "Gotowość" screen | 1.10–1.16: headset and its microphone, car sound, log, own start sound, Marmalade engine advice, faster listening after an answer; [1.17–1.19: “Hej, Offka” diagnostics without command activation](docs/wake-word.md) | 1.8: trial in the car |
| **Epic 2: Music, calls and everyday commands** | In progress | 2.1–2.2: playback control and music on request | 2.3–2.5, 2.8–2.11, 2.15–2.18: calls, answer volume, opening apps, timers and alarms, calendar, reminders, look, misrecognized commands, custom app names. Waiting for user checks: 2.7, 2.12–2.14 (options, calling back, quick answers, "what is playing") | 2.6: trial of everyday commands; 2.19–2.23: running timer, asking for missing parts, screen-only answers and start sound, "what can you do", words while speaking |
| **Epic 3: Messages** | In progress | 3.2: replying to notifications | 3.1: SMS; 3.3: WhatsApp drafts; 3.5: reading notifications aloud | 3.4: test tap-free WhatsApp sending (spec ready, not implemented) |
| **Epic 4: Free conversation** | Backlog | — | — | 4.1–4.8: language model, general questions, free commands, chat, history, choosing a model, model STT, two-week trial (specs ready for development) |
| **Epic 5: Lists** | Backlog | — | — | 5.1: shopping and to-do list by voice (no spec yet) |

Full documentation: [usage](docs/usage-en.md) and [development](docs/development-en.md).
