# OFFKA — programowanie

[Skrót](../README.md) · [English](development-en.md) · [Użytkowanie](usage.md)

## Operit (tylko debug)

Zainstaluj Operit z obsługą `EXTERNAL_CHAT`, skonfiguruj model i sprawdź go w aplikacji.
W OFFKA → Opcje włącz „Zapytaj czata” (domyślnie wyłączone). Wybierz 20, 40 (domyślnie)
lub 80 słów. Po ponownym uruchomieniu sprawdź ustawienia. Release nie zawiera adaptera ani ustawień.

Po zwykłej aktywacji powiedz „Zapytaj czata, co jest stolicą Kambodży?”. Po odpowiedzi
powtórz „Zapytaj czata”, poczekaj na pytanie OFFKA i dodaj „Ilu ma mieszkańców?”.
Sprawdź w historii wspólny wątek, a po ciszy i kolejnej aktywacji — nowy wątek.
Bez identyfikatora odpowiedzi kolejne pytanie rozpoczyna nowy wątek.
Sprawdź „Przerwij” podczas oczekiwania i czytania, brak Operit oraz brak odpowiedzi przez 20 s.

OFFKA przekazuje tekst pytania, instrukcje formatu i dane routingu, bez audio i kontaktów.
Operit może zapisać historię i wysłać treść do chmury. Przerwanie działa lokalnie i nie
wycofuje wysłanego pytania. Losowy identyfikator łączy odpowiedź z pytaniem, lecz nie
uwierzytelnia nadawcy. OFFKA tylko wyświetla i czyta tekst, ograniczając jego długość lokalnie.

## Kod

- `core/`: czysty Kotlin, bez Androida. Decyzje oraz cały wypowiadany i wyświetlany polski tekst.
- `app/`: aplikacja na Androida.
- `experiments/`: skrypty pomiarowe i kandydaci dźwięków startowych; nie są częścią aplikacji.

## Budowanie

Potrzebujesz JDK (sprawdzono 24) i Android SDK z `platforms;android-37.1` oraz `build-tools;37.0.0`. Wskaż `ANDROID_HOME` na SDK albo wpisz `sdk.dir=/path/to/sdk` w `local.properties`.

```sh
git clone https://github.com/kusznier/Offka.git
cd Offka
./gradlew build                 # wszystko, z testami i lintem
./gradlew :app:installDebug     # instalacja buildu debug na podłączonym telefonie
```

Wersja debug to `app.kusz.offka.debug`. Instaluje się obok wersji wydania, `app.kusz.offka`.

## Klucz wydania

Android przyjmuje aktualizację tylko wtedy, gdy jest podpisana tym samym kluczem co zainstalowana aplikacja. Utwórz klucz raz, trzymaj go poza tym repozytorium i zrób jego kopię zapasową razem z hasłem. Jeśli zostanie zgubiony, aplikację trzeba odinstalować, zanim będzie można zainstalować nową wersję.

```sh
mkdir -p ~/.offka
keytool -genkeypair -keystore ~/.offka/release.p12 -storetype PKCS12 \
  -alias offka -keyalg RSA -keysize 4096 -validity 10000
```

`keytool` pyta o hasło. W pliku PKCS12 klucz i magazyn kluczy mają to samo hasło.

## Podpisane wydanie

Wpisz te w `~/.gradle/gradle.properties`, który jest poza repozytorium, lub ustaw zmienne środowiskowe o tych samych nazwach:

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

Polecenie `apksigner` wymaga ustawionej zmiennej `ANDROID_HOME`, nawet jeśli `local.properties` wskazuje SDK dla Gradle'a.

Bez tych wartości budowanie nadal się udaje i tworzy `app-release-unsigned.apk`, którego nie można zainstalować. Przy tylko niektórych z nich budowanie się zatrzymuje i wymienia brakujące.

Podnoś `versionCode` w `app/build.gradle.kts` przy każdym wydaniu, które instalujesz.

## Automatyczne budowanie i wydania

W repozytorium są dwa workflow GitHub Actions w `.github/workflows/`:

- **Build and test** (`android.yml`) — przy każdym pushu na `main`, pull requeście i uruchomieniu ręcznym buduje projekt oraz wykonuje testy i lint. Nie publikuje żadnej wersji debug.
- **Release signed APK** (`release.yml`) — przy tagu `v*` lub uruchomieniu ręcznym buduje podpisany APK, sprawdza podpis i przy tagu tworzy GitHub Release z plikiem `app-release.apk` (artefakt APK jest też dostępny w Actions).

Aby wydać wersję:

1. Podnieś `versionCode` (i `versionName`) w `app/build.gradle.kts`.
2. W GitHub → Settings → Secrets and variables → Actions dodaj sekrety:
   - `OFFKA_KEYSTORE_BASE64` — keystore `.p12` zakodowany w Base64: `base64 < ~/.offka/release.p12 | tr -d '\n' | pbcopy`,
   - `OFFKA_KEYSTORE_PASSWORD`, `OFFKA_KEY_ALIAS`, `OFFKA_KEY_PASSWORD`.
3. Utwórz i wypchnij tag: `git tag v0.2.0 && git push origin v0.2.0`.

Bez sekretów podpisu workflow wydania zakończy się czytelnym błędem; zwykłe budowanie i testy działają bez nich.

## Licencja

MIT, zobacz [LICENSE](LICENSE). Copyright (c) 2026 kusz.
