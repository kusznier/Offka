# <img src="docs/icon.png" alt="Ikona OFFKA" width="64" height="64" align="middle"> OFFKA

Polski · [English](README-en.md)

**OFFKA** to polski asystent głosowy do telefonu i samochodu bez usług Google. Działa offline, wyłącznie po polsku, i nie ma uprawnienia do sieci. Kod jest na licencji MIT.

## Możliwości

- **Nawigacja i samochód:** „Prowadź do domu”, trasa w Veli, obsługa przyciskiem głosowym i ekranem AARE.
- **Muzyka:** granie na życzenie, pauza, następny utwór, „co gra?” i głośność.
- **Połączenia:** dzwonienie do kontaktów z polską odmianą nazw i oddzwanianie na nieodebrane połączenia.
- **Wiadomości:** SMS-y z pełnym odczytem i „tak”, szkice WhatsApp, odpowiedzi na powiadomienia i czytanie powiadomień na głos z wyborem aplikacji.
- **Codzienne:** minutniki i budziki, kalendarz, przypomnienia, plan dnia.
- **Szybko i bez patrzenia:** godzina, data, bateria, obliczenia i jednostki, latarka, Nie przeszkadzać.
- **Aplikacje:** otwieranie głosem, własne nazwy aplikacji i kontaktów.
- **Prywatność:** brak chmury i sieci, lokalny dziennik bez treści, blokady osobistych poleceń i wybór czytanych aplikacji.

## Spis treści

- **Podstawy:** [Stan projektu](docs/usage.md#stan-projektu), [Co potrzeba do działania](#co-potrzeba-do-działania), [Status epików](#status-epików), [Język i czego potrzebuje](docs/usage.md#język-i-czego-potrzebuje), [Polska mowa offline](docs/usage.md#polska-mowa-offline), [Jak to działa](docs/usage.md#jak-to-działa)
- **Telefon:** [Wygląd](docs/usage.md#wygląd), [Opcje](docs/usage.md#opcje), [Czy wszystko gotowe](docs/usage.md#czy-wszystko-gotowe) ([Dziennik](docs/usage.md#dziennik)), [Uruchamianie gestem asystenta](docs/usage.md#uruchamianie-gestem-asystenta), [Uruchamianie z zestawu słuchawkowego](docs/usage.md#uruchamianie-z-zestawu-słuchawkowego)
- **Samochód:** [W samochodzie](docs/usage.md#w-samochodzie)
- **Funkcje:** [Nawigacja](docs/usage.md#nawigacja), [Odtwarzanie](docs/usage.md#odtwarzanie), [Muzyka na życzenie](docs/usage.md#muzyka-na-życzenie), [Szybkie odpowiedzi i sterowanie telefonem](docs/usage.md#szybkie-odpowiedzi-i-sterowanie-telefonem), [Połączenia](docs/usage.md#połączenia), [Wiadomości](docs/usage.md#wiadomości), [Aplikacje](docs/usage.md#aplikacje), [Minutniki i budziki](docs/usage.md#minutniki-i-budziki), [Kalendarz](docs/usage.md#kalendarz)
- **Mowa:** [Mowa](docs/usage.md#mowa)
- **Dla programistów:** [Kod](docs/development.md#kod), [Budowanie](docs/development.md#budowanie), [Klucz wydania](docs/development.md#klucz-wydania), [Podpisane wydanie](docs/development.md#podpisane-wydanie), [Automatyczne budowanie i wydania](docs/development.md#automatyczne-budowanie-i-wydania), [Licencja](docs/development.md#licencja)

## Co potrzeba do działania

| Element / aplikacja | Do czego | Wymagane | Uwagi |
|---|---|---|---|
| Telefon z Androidem 13+ | Cała aplikacja | Tak | `minSdk 33`; testowane na Pixelu 9 z GrapheneOS, docelowo Android 17 |
| **Marmalade STT** (`app.marmalade.stt`) | Rozpoznawanie polskiej mowy | Tak | Silnik z językiem polskim; „Gotowość” doradza najlepsze (Cohere Transcribe 2 Nano lub Canary 1B v2) |
| Silnik mowy z polskim głosem (np. SherpaTTS) | Wypowiadanie odpowiedzi | Tak | Bez polskiego głosu odpowiedzi są tylko na ekranie |
| **AARE** (`net.prototux.aare`, 1.6.0+) | Samochód: ekran, przycisk głosowy, asystent | Tylko w samochodzie | Wybierz OFFKA jako asystenta AARE; **Android Auto nie jest obsługiwane** |
| **Vela** (`app.vela`, 0.5.3874) | Nawigacja z telefonu i w samochodzie przez AARE | Do nawigacji | **Google Maps nie jest obsługiwane** |
| **ArchiveTune** (`moe.rukamori.archivetune`, 16.1.0) | Muzyka na życzenie | Do muzyki na życzenie | Inne odtwarzacze mogą być sterowane przez powiadomienia |
| **WhatsApp** (`com.whatsapp`) | Szkice wiadomości i odpowiedzi | Opcjonalnie | Tylko zwykły WhatsApp, nie Business |
| Aplikacja SMS, kontakty, telefon | SMS-y, połączenia, oddzwanianie | Wg funkcji | Wymagają uprawnień do SMS-ów, kontaktów, telefonu i rejestru połączeń |
| Dostęp do powiadomień | Sterowanie muzyką, „co gra”, Nie przeszkadzać, odpowiedzi i czytanie powiadomień | Dla tych funkcji | Jedno uprawnienie Androida |
| Kalendarz i aplikacja zegara | Wydarzenia, przypomnienia, plan dnia, minutniki, budziki | Wg funkcji | Zegar wymaga zgody „Wyświetlanie nad innymi aplikacjami” |
| Google Maps | Nawigacja | **Nie jest obsługiwane** | OFFKA otwiera trasy w Veli |
| Android Auto | Samochód | **Nie jest obsługiwane** | Zamiast tego AARE |
| Konto Google / chmura | — | Nie | OFFKA nie ma uprawnienia do sieci i nie używa chmury |

## Status epików

Stan na 29 grudnia 2026. `W przeglądzie` oznacza: zbudowane, przejrzane automatycznie i czekające na próby na telefonie lub potwierdzenie; `Gotowe do wdrożenia` oznacza spec gotowy, kod jeszcze nie napisany.

| Epik | Status | Zrobione | W przeglądzie / do prób | Backlog |
|---|---|---|---|---|
| **Epik 1: Prowadź do domu** | W toku | 1.1–1.7: słuchanie i widzenie słów, krótka rozmowa, nawigacja z telefonu i w samochodzie, start jako asystent, ekran „Gotowość” | 1.10–1.16: słuchawki i mikrofon zestawu, dźwięk w samochodzie, dziennik, własny dźwięk startowy, porada o silniku Marmalade, szybsze słuchanie po odpowiedzi; [1.17–1.19: „Hej, Offka” — diagnostyka bez uruchamiania poleceń](docs/wake-word.md) | 1.8: próba w samochodzie |
| **Epik 2: Muzyka, połączenia i codzienne polecenia** | W toku | 2.1–2.2: sterowanie odtwarzaniem i muzyka na życzenie | 2.3–2.5, 2.8–2.11, 2.15–2.18: połączenia, głośność odpowiedzi, otwieranie aplikacji, minutniki i budziki, kalendarz, przypomnienia, wygląd, błędnie zapisane polecenia, własne nazwy aplikacji. Do prób użytkownika: 2.7, 2.12–2.14 (opcje, oddzwanianie, szybkie odpowiedzi, „co gra”) | 2.6: próba codziennych poleceń; 2.19–2.23: minutnik, dopytywanie o brakującą część, odpowiedzi tylko na ekranie i dźwięk startowy, „co potrafisz”, słowa w trakcie mówienia |
| **Epik 3: Wiadomości** | W toku | 3.2: odpowiadanie na powiadomienia | 3.1: SMS-y; 3.3: szkice WhatsApp; 3.5: czytanie powiadomień na głos | 3.4: test wysyłki WhatsApp bez dotknięcia (spec gotowy, nie wdrożony) |
| **Epik 4: Swobodna rozmowa** | Backlog | — | — | 4.1–4.8: model językowy, pytania ogólne, swobodne polecenia, rozmowa, historia, wybór modelu, STT przez model, dwutygodniowa próba (specy gotowe do wdrożenia) |
| **Epik 5: Listy** | Backlog | — | — | 5.1: lista zakupów i zadań głosem (brak specu) |

Pełna dokumentacja: [użytkowanie](docs/usage.md) i [programowanie](docs/development.md).
