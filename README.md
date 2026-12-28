# OFFKA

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

- **Podstawy:** [Stan projektu](#stan-projektu), [Język i czego potrzebuje](#język-i-czego-potrzebuje), [Polska mowa offline](#polska-mowa-offline), [Jak to działa](#jak-to-działa)
- **Telefon:** [Wygląd](#wygląd), [Opcje](#opcje), [Czy wszystko gotowe](#czy-wszystko-gotowe) ([Dziennik](#dziennik)), [Uruchamianie gestem asystenta](#uruchamianie-gestem-asystenta), [Uruchamianie z zestawu słuchawkowego](#uruchamianie-z-zestawu-słuchawkowego)
- **Samochód:** [W samochodzie](#w-samochodzie)
- **Funkcje:** [Nawigacja](#nawigacja), [Odtwarzanie](#odtwarzanie), [Muzyka na życzenie](#muzyka-na-życzenie), [Szybkie odpowiedzi i sterowanie telefonem](#szybkie-odpowiedzi-i-sterowanie-telefonem), [Połączenia](#połączenia), [Wiadomości](#wiadomości), [Aplikacje](#aplikacje), [Minutniki i budziki](#minutniki-i-budziki), [Kalendarz](#kalendarz)
- **Mowa:** [Mowa](#mowa)
- **Dla programistów:** [Kod](#kod), [Budowanie](#budowanie), [Klucz wydania](#klucz-wydania), [Podpisane wydanie](#podpisane-wydanie), [Automatyczne budowanie i wydania](#automatyczne-budowanie-i-wydania), [Licencja](#licencja)

## Jak to działa

Otwarcie OFFKA przez jej ikonę niczego nie uruchamia, a muzyka gra dalej. Jej przycisk "Mów" wstrzymuje muzykę, otwiera mikrofon, odtwarza [dwa krótkie wznoszące się dźwięki](#dźwięk-startowy) i słucha. To samo robi [gest asystenta](#uruchamianie-gestem-asystenta), bez wcześniejszego otwierania OFFKA. Jeśli mikrofon nie jest dozwolony, Android pyta o niego przy przycisku albo przy geście na odblokowanym telefonie, a nie przy otwieraniu OFFKA. Po odpowiedzi OFFKA słucha, chyba że w międzyczasie ją opuścisz. Dopóki Android może jeszcze zapytać, "Mów" pozostaje obok przycisku do ustawień. Jeśli nie rozumie, prosi na głos o powtórzenie raz, potem to oznajmia i kończy. Jeśli fraza wspomina o muzyce, może najpierw zapytać, czy ją [odtworzyć](#muzyka-bez-wyraźnego-polecenia), i słucha jeszcze raz, jeśli nie. Ekran pokazuje rozpoznane słowa. Przycisk "Przerwij", gest asystenta, opuszczenie aplikacji lub połączenie przerywa to od razu, a muzyka wraca, chyba że została [wstrzymana poleceniem](#odtwarzanie) lub [poproszono o inną muzykę](#muzyka-na-życzenie). Wyjątek: gdy otwarto Velę lub [inną aplikację](#aplikacje), opuszczenie OFFKA pozwala dokończyć odpowiedź. Powrót do OFFKA na telefonie kończy ją i niczego nie uruchamia. Inna jest Sesja samochodowa: trwa dalej, gdy OFFKA zostanie otwarty na telefonie, który ją wtedy pokazuje.

## Stan projektu

OFFKA to eksperymentalna alfa rozwijana i sprawdzana głównie na Pixelu 9 z GrapheneOS oraz w samochodzie z AARE. Działa wyłącznie po polsku, offline i bez uprawnienia do sieci. Kod jest na licencji MIT, zobacz [Licencja](#licencja). Repozytorium: [github.com/kusznier/Offka](https://github.com/kusznier/Offka).

## Język i czego potrzebuje

OFFKA jest celowo stworzona wyłącznie dla języka polskiego. Ogólni asystenci radzą sobie z polskim mniej niezawodnie niż z angielskim: Siri szczególnie często źle rozumie polskie polecenia i nazwy, a Asystent Google nie pasuje do telefonu bez usług Google. OFFKA stawia polski na pierwszym miejscu: odmianę, polskie litery, słowne zapisy liczb, daty, ceny i jednostki, a wszystko jest rozstrzygane na telefonie.

Nie ma przełącznika języka. Każde polecenie, odpowiedź i tekst na ekranie są po polsku, nawet jeśli telefon jest ustawiony na inny język, i nie planuje się żadnego innego języka. Dodanie go wymagałoby osobnego zestawu reguł poleceń, odpowiedzi, form liczb i dat oraz testów, a nie tłumaczenia.

Od czego zależy:

- **Rozpoznawanie mowy:** Marmalade STT (`app.marmalade.stt`) z silnikiem obsługującym język polski. OFFKA prosi o `pl-PL`; "Gotowość" sprawdza polski silnik i, ponieważ Marmalade nie podaje, który silnik jest wybrany, dodaje wskazówkę o najlepszych. Bez Marmalade lub polskiego silnika OFFKA nie słyszy poleceń. Nie jest używany żaden inny moduł rozpoznawania mowy ani żadna usługa w chmurze.
- **Mowa:** domyślny silnik syntezy mowy telefonu z polskim głosem (na przykład SherpaTTS z zainstalowanym polskim głosem). Bez polskiego głosu odpowiedzi pojawiają się tylko na ekranie. Zagraniczne tytuły i nazwy są czytane według polskich zasad, więc ich wymowa może być niedoskonała. OFFKA korzysta ze stałego słownika wymowy nazw aplikacji. Wielkość liter musi się zgadzać. Nazwy spoza słownika lub zapisane inną wielkością liter są czytane tak, jak je zapisano. Osobna reguła dla WhatsApp rozpoznaje też inne wielkości liter: „Łatsap”, „do Łatsapa”, „na Łatsapie” i „w Łatsapie”. Na ekranie pozostaje oryginalna pisownia.
- **Sieć:** brak. OFFKA nie ma uprawnienia do sieci ani żadnego zapasowego połączenia z chmurą. Dlatego rozpoznawanie mowy i synteza offline na telefonie są wymagane, a nie opcjonalne.

## Polska mowa offline

Spróbuj “SMS do Karo”, “napisz mi wiadomość do Karo” lub “połącz mnie z Kasią”. Reguły poleceń akceptują też konkretne błędy rozpoznawania, takie jak “wyśli wiadomość”, “przypomni mi”, “ustaw minut nik” i “nawigój do”. Te warianty dotyczą tylko słów polecenia. Zgadywane połączenie wymaga pasującego kontaktu i potwierdzenia.

Nauczone nazwy i pasujące polskie formy mają pierwszeństwo. Na przykład “Karo” pasuje do słowa w “Karo Best Friend” przed “Karol”. Bez dopasowania pisownia i brzmienie mogą podpowiedzieć “Karo” dla “Krao” lub “Caro”. Ranking porównuje litery, prefiksy i brzmienie; nie podaje prawdopodobieństwa. Bardzo krótkie słowa wymagają dokładnego lub odmienionego dopasowania. Sugestia wymaga potwierdzenia lub wyboru. Przy SMS-ie wysłuchaj całej wiadomości i powiedz osobno “tak”, aby ją wysłać.

Tylko wersja mówiona rozwija “GPS”, “Wi-Fi”, “5 min”, “21°C”, “12,50 zł”, “50 km/h” i “15%”. Wyświetlanie i wysyłana wiadomość zachowują oryginalny zapis. Ilości obsługują nieujemne liczby całkowite do 999 i opcjonalnie dwa miejsca po przecinku dla złotych.

Aby rozszerzyć [zanonimizowany korpus](core/src/test/resources/polish-voice.tsv), dopisz linię rozdzieloną tabulatorami: rodzaj, syntetyczna wypowiedź, oczekiwany wynik. Użyj `speak` dla wypowiedzianego tekstu, `same` dla równoważnego dokładnego polecenia, `sms` dla nieskróconego adresu, `call` dla przyimka i nazwy albo `reject` / `whatsapp` z `-` w ostatniej kolumnie. Uruchom `./gradlew :core:test`. Używaj wyłącznie wymyślonych przykładów.

## Wygląd

OFFKA bierze kolory z telefonu: z tapety lub z tego, co wybrano w Androidzie, jasne lub ciemne. Ekran w samochodzie rysuje AARE i wygląda jak wcześniej.

Jeden duży kształt na środku głównego ekranu, a mniejszy w panelu, pokazuje, co OFFKA robi. Tekst pod nim zawsze mówi to samo.

| OFFKA | Kształt |
|---|---|
| czeka lub się przygotowuje | mały i nieruchomy |
| słucha | rośnie i maleje wraz z głośnością twojego głosu |
| czeka na twoją odpowiedź na pytanie | taki sam w drugim kolorze |
| rozpoznaje lub działa | przechodzi z jednego kształtu w następny |
| mówi | pulsuje równomiernie |
| zakończyła | zatrzymuje się, w kolorze błędów, jeśli coś nie zadziałało lub nie mogło zostać wypowiedziane |

Głośność dla kształtu to liczba, która istnieje tylko wtedy, gdy OFFKA słucha. Nie jest przechowywana ani zapisywana w dzienniku. Niezależnie od niej [dziennik](#dziennik) nadal zawiera trzy wartości głośności całego nagrania.

Okrągły przycisk w prawym dolnym rogu otwiera menu: "Dom", "Nazwy kontaktów i aplikacji", "Kalendarz", "Gotowość" i "Opcje". Wstecz, krzyżyk lub dotknięcie obok menu je zamyka. Kropka na przycisku i przy "Gotowość" oznacza, że coś [nie działa](#czy-wszystko-gotowe). To, co wyłączono, czego nie udało się sprawdzić, oraz funkcja, której brakuje uprawnienia, nie dają kropki. Wyjątkiem jest mikrofon: bez jego uprawnienia OFFKA nic nie słyszy, więc to jest problem. Główny ekran sprawdza to, gdy jest pokazywany i po każdej Sesji, a nie w jej trakcie.

Przy wyłączonych animacjach w Androidzie nic się nie porusza, a kształt nie podąża za głosem.

## Opcje

Ekran "Opcje", otwierany z [menu](#wygląd), decyduje, co OFFKA robi na zablokowanym telefonie, które funkcje działają i czy panel zamyka się po krótkiej odpowiedzi. Zmiana działa od razu i zostaje po ponownym uruchomieniu. Jeśli zapis się nie uda, przełącznik wraca, a ekran mówi "Nie udało się zapisać."

W sekcji „Funkcje” przełącznik [„Dźwięk startowy po odpowiedzi”](#dźwięk-startowy) jest domyślnie włączony. Wyłącz go, żeby na telefonie odpowiadać od razu po słowach OFFKA.

"Muzyka i odtwarzanie" obejmuje też głośność muzyki, np. "ciszej". Głośność własnego głosu OFFKA można nadal zmieniać.

"Na zablokowanym telefonie" oferuje trzy wybory:

- "Wszystko działa" jest pierwszy i zachowuje wcześniejsze zachowanie. Na telefonie nawigacja i otwieranie aplikacji nadal czekają na odblokowanie, natomiast odtwarzanie, szybkie odpowiedzi i sterowanie telefonem, połączenia, oddzwanianie, [wiadomości](#wiadomości), kalendarz i przypomnienia działają.
- "Bez danych osobistych" odmawia połączeń, oddzwaniania, wiadomości, kalendarza i przypomnień, gdy telefon jest zablokowany. Przed odmową nie są odczytywane żadne dane osobiste: "Telefon jest zablokowany. Odblokuj go i powtórz polecenie." Inne funkcje działają zgodnie z ich przełącznikami.
- "Nic nie działa" nie pozwala OFFKA słuchać, gdy telefon jest zablokowany. Pokazuje i wypowiada tę samą odmowę, niczego nie nagrywa, a panel telefonu zostaje do zamknięcia.

Telefon z wyświetlonym ekranem blokady liczy się jako zablokowany, także bez kodu PIN. OFFKA sprawdza blokadę, gdy Sesja się zaczyna i ponownie, gdy wykonuje Polecenie lub odpowiedź na pytanie. Jeśli telefon jest w międzyczasie zablokowany, odpowiedź, która miałaby zadzwonić, wysłać SMS-a lub zmienić kalendarz, zostaje zamiast tego odrzucona.

Przełącznik "W samochodzie działa mimo blokady" jest domyślnie włączony. Pozwala tylko przyciskowi głosowemu na ekranie samochodu działać jak na odblokowanym telefonie. Otwieranie OFFKA z listy aplikacji AARE, zestawy słuchawkowe i wszystko inne nadal podlegają wybranemu poziomowi blokady. Po wyłączeniu przycisk głosowy w samochodzie też mu podlega.

"Funkcje" mają przełącznik dla "Dzwonienie", "Oddzwanianie", "Kalendarz i przypomnienia", "Muzyka i odtwarzanie", "Otwieranie aplikacji" i "Wiadomości". Wszystkie są włączone poza "Oddzwanianie" i "Wiadomości", które są wyłączone, dopóki nie włączy się ich tutaj. Oddzwanianie wymaga też "Dzwonienie". Fraza dotycząca wyłączonej funkcji jest nadal rozumiana, a OFFKA mówi na przykład "Muzyka i odtwarzanie są wyłączone w opcjach OFFKA." Jej dane nie są najpierw odczytywane. "Panel po krótkiej odpowiedzi" jest domyślnie włączony: w panelu asystenta odpowiedź, która jest tylko pokazywana, taka jak "Pauza." lub "Gram.", zamyka panel po około 2 sekundach. Po wyłączeniu panel zostaje do zamknięcia. Odpowiedzi wypowiadane dalej go zamykają po wypowiedzeniu.

Wszystkie wybory są przechowywane w jednym pliku ustawień na telefonie, poza kopiami zapasowymi. Jeśli ten plik lub zapisane w nim wartości są uszkodzone, obowiązują ich początkowe wartości. Na zablokowanym telefonie osobiste polecenia są odrzucane z komunikatem "Nie udało się odczytać opcji. Odblokuj telefon i sprawdź ekran Opcje." Ekran "Opcje" mówi "Zapisane opcje zostały utracone. Zmień dowolną opcję, aby zapisać je ponownie.", dopóki jedna nie zostanie zapisana.

## Czy wszystko gotowe

Ekran "Gotowość", otwierany z [menu](#wygląd), wymienia to, czego OFFKA potrzebuje: domyślną rolę asystenta, uprawnienie do mikrofonu, zestawy słuchawkowe, Marmalade STT z polskim silnikiem, polski głos, dostęp do powiadomień, zapisany dom, uprawnienia do kontaktów i połączeń, oddzwanianie z uprawnieniem do rejestru połączeń telefonu, wiadomości z uprawnieniem do SMS-ów, opcjonalną aplikację WhatsApp z dostępem do kontaktów, uprawnienie do kalendarza, aplikację zegara z uprawnieniem do minutników i budzików, Velę, ArchiveTune i AARE. Dla każdego problemu mówi, co nie działa i jak to naprawić, i otwiera właściwy ekran, gdy taki istnieje. Sprawdza wszystko ponownie za każdym razem, gdy jest pokazywany, bez dźwięku i bez korzystania z mikrofonu. "Nie udało się sprawdzić" oznacza, że aplikacja nie dała użytecznej odpowiedzi, więc pozycja może być w porządku.

Pozycja dotycząca funkcji wyłączonej w "Opcje" nie jest problemem i stoi po prawdziwych problemach, a przed tym, co gotowe: "Wyłączone w opcjach.", z przyciskiem "Otwórz Opcje". Pozycja, której brakuje uprawnienia Androida, mówi "Wyłączone." z brakującym uprawnieniem, na przykład "Brakuje uprawnienia do kontaktów.", i otwiera właściwe ustawienia. Dotyczy to "Słuchawki", "Kontakty i telefon", "Dostęp do powiadomień", "Kalendarz", "Oddzwanianie", "Wiadomości" i "WhatsApp" oraz "ArchiveTune", gdy muzyka jest wyłączona. "Otwieranie aplikacji" nie wymaga uprawnienia i pokazuje tylko, czy jego przełącznik jest włączony. "Dostęp do powiadomień" nadal wskazuje brak dostępu przy wyłączonej muzyce, ponieważ Nie przeszkadzać, [czytanie powiadomień](#czytanie-powiadomień) i [odpowiadanie](#odpowiadanie) też go potrzebują. Funkcja, której brakuje uprawnienia, liczy się jako wyłączona wszędzie: przy połączeniach podaje kontakty lub telefon, jak w "Dzwonienie jest wyłączone, bo OFFKA nie ma uprawnienia do kontaktów." lub "…do telefonu."

Sam pyta AARE, czy OFFKA jest jego asystentem, co działa bez samochodu. Czego nie może sprawdzić:

- jaką aplikację nawigacji użyje AARE. AARE nikomu tego nie mówi, więc ekran zawsze przypomina, aby raz otworzyć Velę z listy aplikacji AARE;
- czy mikrofon jest wyłączony dla wszystkich aplikacji przez własny przełącznik Androida. Pozycja mikrofonu mówi wtedy nadal "Gotowe";
- jakiego silnika używa Marmalade STT. Marmalade nie podaje tego, więc jego pozycja daje wskazówkę o silniku, ilekroć Marmalade jest zainstalowany;
- czy Vela, ArchiveTune, AARE i silnik syntezy mowy robią potem to, o co prosi OFFKA.

OFFKA nie może odczytać, jakiego silnika używa Marmalade STT, więc ilekroć Marmalade jest zainstalowany, jego pozycja dodaje wskazówkę, także gdy mówi "Gotowe" lub "Nie udało się sprawdzić". Wskazówka nie jest problemem i nie dodaje kropki. W polskim teście porównawczym Marmalade najlepiej wypadły Cohere Transcribe 2 Nano i Canary 1B v2 z ustawionym językiem polskim. Wskazówka mówi, aby wybrać jeden z nich na zakładce Silniki w Marmalade, najpierw go pobierając w razie potrzeby, i włączyć "Keep the engine loaded after use" w sekcji Advanced, aby słuchanie zaczynało się szybciej. Przycisk "Otwórz Marmalade STT" jest pokazywany tylko wtedy, gdy Marmalade ma ekran do otwarcia, niezależnie od tego, co mówi pozycja; bez niego wskazówka mówi, gdzie szukać.

Jeśli "Słuchawki" mówią, że używana jest inna aplikacja, choć nie zainstalowano żadnej innej, poszukaj drugiej kopii OFFKA: wersja debug i wersja wydania liczą się jako dwie aplikacje.

Nie wymieniono: uprawnienia do lokalizacji. Potrzebuje go tylko ekran "Dom", który sam o nie prosi.

### Dziennik

Przycisk "Dziennik" na tym samym ekranie otwiera własny dziennik OFFKA, z najnowszym wpisem na początku. Pomaga później ustalić, dlaczego coś poszło nie tak, na przykład w samochodzie. Zawiera czasy, rodzaje zdarzeń i wyniki, czasy trwania, głośność nagrania, ilość wolnej pamięci, wersje OFFKA, Marmalade, AARE i Androida oraz powód, dla którego Android ostatnio zakończył OFFKA. Nigdy nie zawiera słów, nazw, tytułów, liczb ani miejsc, ani żadnego nagrania.

Dziennik przechowuje dzisiejszy dzień i cztery poprzednie, najwyżej 1 MB, i nie jest objęty kopiami zapasowymi. Starsze wpisy są usuwane przy następnym użyciu OFFKA. "Udostępnij" przekazuje go wybranej aplikacji jako plik tekstowy. Sama OFFKA nigdzie go nie wysyła. "Wyczyść" pyta raz i usuwa go. Jeśli wpisów nie udało się zapisać, późniejsza linia mówi, ile ich było.

Czego szukać po nieudanym słuchaniu:

- `Session: Car microphone, try 2 of 3: unavailable, without sound, after 2010 ms`: która próba, jak się skończyła i czy był dźwięk. Linia `CarMicrophone` przed nią mówi, czy mikrofon odmówił, był niemy czy został zamknięty.
- `SpeechRecognition: Listening: …`: ile trwał pierwszy dźwięk i Marmalade, kto zakończył słuchanie oraz głośność najcichszej, środkowej i najgłośniejszej dziesiątej części sekundy. Te czasy liczą od początku tego słuchania: zaraz po `Session: Focus …`, ale z zestawem słuchawkowym po jego dźwięku startowym. `Session: Focus …` liczy od chwili, gdy OFFKA dowiedziała się o naciśnięciu, lub od końca swojego pytania. To, co AARE i Android zajęły wcześniej, nie jest mierzone.
- `Session: Phone microphone: …`, poza samochodem, czasy od początku otwierania mikrofonu. Przy ponownym nasłuchu na telefonie przygotowanie zaczyna się, gdy OFFKA zaczyna mówić:
  - `first sound after 80 ms`: mikrofon dostarcza dźwięk. Przygotowany mikrofon czeka z sygnałem do końca wypowiedzi OFFKA.
  - `start sound ended after 540 ms`: od tego momentu jesteś słyszany.
  - `the first 470 ms left out`: czas nagrania odrzuconego od początku rejestracji, w tym wypowiedź OFFKA przy przygotowanym mikrofonie i ewentualny sygnał. Zapisuje się tylko wtedy, gdy coś przychodzi potem.
  - `unavailable, without sound, after 2010 ms`: jak zakończyło się nagrywanie. `unavailable` oznacza, że się zepsuło lub że Android je wyciszył, a `no more wanted`, że zakończyła je OFFKA lub Marmalade. `with only zeros` oznacza, że mikrofon działał, ale dawał całkowitą ciszę, jak wtedy gdy Android go wycisza. Po 2 sekundach tego OFFKA daje za wygraną.
- `Memory: …`: wolna pamięć w tym momencie.
- `Offka: Last end: LOW_MEMORY at …`: dlaczego i kiedy Android ostatnio zakończył OFFKA. Zapisywane przy każdym uruchomieniu OFFKA.

## Uruchamianie gestem asystenta

OFFKA może być domyślnym asystentem cyfrowym telefonu. Wybierz ją w ustawieniach Androida w Aplikacje, Domyślne aplikacje, Aplikacja asystenta cyfrowego. OFFKA nie może wybrać się sama. Marmalade STT pozostaje modułem rozpoznawania mowy telefonu.

Gest otwiera wtedy panel na dole ekranu, już nasłuchujący. Używana aplikacja pozostaje widoczna nad nim. Gest to przesunięcie od dolnego rogu lub przytrzymanie przycisku zasilania, jeśli ustawienia Androida przypisują je asystentowi. W trakcie Sesji, niezależnie od ekranu, który ją rozpoczął, gest ją kończy.

Panel zamyka się sam, gdy odpowiedź zostanie wypowiedziana lub Sesja została anulowana. Zostaje, jeśli odpowiedzi nie udało się wypowiedzieć. Przy włączonym "Panel po krótkiej odpowiedzi", po udanym poleceniu [odtwarzania](#odtwarzanie) lub [muzyki na życzenie](#muzyka-na-życzenie), którego odpowiedź jest tylko pokazywana, zamyka się po 2 sekundach. Po wyłączeniu ten panel zostaje do zamknięcia. Wstecz lub dotknięcie poza nim zamyka go i zatrzymuje OFFKA.

Gest działa też na ekranie blokady (na Pixel 9 z GrapheneOS jest to przesunięcie od rogu). Panel pokazuje się nad ekranem blokady, a nic innego z OFFKA. To, co tam działa, zależy od "Na zablokowanym telefonie" w [Opcjach](#opcje); przy pierwszym wyborze, "Wszystko działa", zachowuje wcześniejsze zachowanie. OFFKA nigdy nie odblokowuje telefonu, więc gdy jest zablokowany:

- nawigacja nie startuje i żadna aplikacja się nie otwiera. OFFKA prosi o odblokowanie telefonu i powtórzenie polecenia, którego nie pamięta. Dotyczy to także ekranu blokady bez kodu PIN;
- [odtwarzanie](#odtwarzanie) działa, łącznie z pytaniem, co gra, a także [szybkie odpowiedzi i sterowanie telefonem](#szybkie-odpowiedzi-i-sterowanie-telefonem): czas, data, bateria, obliczenia, jednostki, głośność, latarka i Nie przeszkadzać;
- Android nie może zapytać o mikrofon. Zezwól na niego raz, gdy telefon jest odblokowany: otwórz OFFKA i naciśnij "Mów".

Przy "Bez danych osobistych" połączenia, oddzwanianie, wiadomości, kalendarz i przypomnienia są odrzucane, gdy telefon jest zablokowany, i nic osobistego nie jest odczytywane. Przy "Nic nie działa" gest tylko pokazuje i wypowiada odmowę, niczego nie nagrywa i zamyka się po odrzuceniu. Odblokowanie telefonu pozwala wszystkim trzem poziomom działać jak zwykle.

Każdy, kto trzyma zablokowany telefon, może nadal mówić do OFFKA przy "Wszystko działa", a panel pokazuje rozpoznane słowa. Może wtedy zapytać, co gra, i usłyszeć tytuł i wykonawcę, w tym rozdział i autora audiobooka, [zadzwonić do twoich kontaktów](#połączenia) i usłyszeć ich nazwy, [wysłać im SMS-a](#wiadomości), jeśli włączysz wiadomości, oraz usłyszeć i dodać [wydarzenia i przypomnienia w twoim kalendarzu](#kalendarz). Odpowiadając na jego pytania, może też nauczyć OFFKA, kogo oznacza dana nazwa, co zmienia, do kogo później zadzwoni lub komu wyśle SMS-a w twoim imieniu. Aby temu zapobiec bez zmiany uprawnień, wybierz "Bez danych osobistych" lub "Nic nie działa" w [Opcjach](#opcje). Wybranie innego asystenta lub wyłączenie jego gestów w ustawieniach Androida zapobiega tylko uruchomieniu gestem.

[Sygnały zestawów słuchawkowych](#uruchamianie-z-zestawu-słuchawkowego) nie zależą od wybranego asystenta. Obcy może podłączyć przewodowy zestaw słuchawkowy lub użyć twojego i uruchomić OFFKA na zablokowanym telefonie jego przyciskiem. Co temu zapobiega:

- Wybierz "Nic nie działa" w [Opcjach](#opcje), aby zatrzymać uruchamianie na zablokowanym telefonie, lub "Bez danych osobistych", aby chronić dane osobiste przed osobą, która go uruchomi. Zestawy słuchawkowe podlegają temu samemu wyborowi blokady; obejście w samochodzie dotyczy tylko jego przycisku głosowego.
- Odbierz OFFKA uprawnienie do mikrofonu. Wtedy nie słucha nikogo, cokolwiek by ją uruchomiło, i tylko pokazuje dlaczego. Ty też nie możesz z niej korzystać.
- Wybierz inną aplikację do tych sygnałów, jeśli jakaś się zgłosi. Jeśli Android nie pyta, wyczyść najpierw domyślne ustawienia OFFKA, jak opisano [niżej](#uruchamianie-z-zestawu-słuchawkowego). OFFKA nie będzie się wtedy już uruchamiać z twojego zestawu słuchawkowego.
- Odbierz uprawnienia do kontaktów i telefonu. OFFKA nadal się uruchamia, ale do nikogo nie dzwoni i nie czyta żadnych nazw. Uprawnienie do kalendarza można odebrać w ten sam sposób.

GrapheneOS domyślnie blokuje nowe połączenia USB, gdy telefon jest zablokowany, co powinno też zablokować zestaw słuchawkowy USB-C podłączany wtedy. Nie było to sprawdzane.

## Uruchamianie z zestawu słuchawkowego

OFFKA reaguje też na pozostałe sygnały, którymi Android uruchamia asystenta. Każdy otwiera ten sam panel, już nasłuchujący, także przy zablokowanym telefonie i wyłączonym ekranie, chyba że wybrany poziom blokady tego odmawia. Ekran wtedy się włącza, ponieważ Android daje mikrofon tylko widocznej aplikacji. Niczego z tego nie sprawdzono jeszcze na telefonie ani z zestawem słuchawkowym.

| Sygnał | Wysyłany przez Androida dla |
|---|---|
| `VOICE_COMMAND` | Przycisku zestawu słuchawkowego Bluetooth lub samochodu z głośnomówiącym |
| `VOICE_SEARCH_HANDS_FREE` | Długiego naciśnięcia na przewodowym zestawie słuchawkowym lub przycisku głosowego, gdy telefon jest zablokowany lub jego ekran wyłączony |
| `WEB_SEARCH` (mowy) | Tego samego, gdy telefon jest odblokowany |
| `VOICE_ASSIST` | Długiego naciśnięcia przycisku zasilania lub Wstecz, w telefonach tak skonfigurowanych |

Bycie domyślnym asystentem nie ma tu znaczenia: każda aplikacja może się zgłosić do tych sygnałów. Jeśli jest ich kilka, Android pyta raz, której użyć. Wybierz OFFKA i "Zawsze" ("Always").

Pozycja "Słuchawki" na ekranie "Gotowość" mówi, czy używana jest inna aplikacja. Obejmuje pierwsze trzy sygnały, te od zestawów Bluetooth i przewodowych, a nie długie naciśnięcie zasilania lub Wstecz. Może więc zostać, gdy przycisk zestawu Bluetooth już uruchamia OFFKA, bo inna aplikacja jest używana do przewodowego. Naciśnij wtedy przycisk przewodowego zestawu słuchawkowego, przy zablokowanym i odblokowanym telefonie, i też wybierz tam OFFKA.

Jeśli Android nie pyta, bo inna aplikacja została już wybrana z "Zawsze", trzeba najpierw wyczyścić ten wybór: w ustawieniach Androida otwórz Aplikacje, tę inną aplikację, "Otwieraj domyślnie" i "Wyczyść ustawienia domyślne". Następny sygnał zapyta wtedy ponownie. Nazwy mogą się różnić między wersjami Androida.

Naciśnięcie w trakcie Sesji ją kończy. Dotknięcie poza panelem nie zamyka go po tych sygnałach, żeby kieszeń nie mogła zakończyć Sesji. Wstecz i przycisk w panelu to robią.

### Mikrofon zestawu słuchawkowego

Po naciśnięciu przycisku zestawu Bluetooth OFFKA słucha przez ten zestaw. Android pozwala jej na to tylko z uprawnieniem do urządzeń w pobliżu, o które OFFKA nigdy nie prosi. Zezwól na nie w ustawieniach aplikacji, które otwiera pozycja "Słuchawki". Po każdym innym uruchomieniu używany jest mikrofon telefonu. Przy podłączonym przewodowym zestawie słuchawkowym Android sam bierze mikrofon zestawu.

Mikrofon potrzebuje połączenia zestawu do rozmów. Android 17 otwiera je dopiero, gdy coś jest nagrywane z zestawu, więc OFFKA zaczyna nagrywać od razu i czeka do 5 sekund, aż połączenie będzie otwarte, a mikrofon naprawdę zacznie dawać dźwięk. Dopiero wtedy w zestawie słuchawkowym pojawia się dźwięk startowy. Mów po nim. To, co nagrano do jego zakończenia, jest odrzucane. OFFKA zamyka połączenie przed każdą odpowiedzią i na końcu Sesji. Gdy jest otwarte, muzyka nie może grać. Po pytaniu OFFKA otwiera je ponownie w ten sam sposób.

Jeśli dźwięku nie ma na czas, OFFKA mówi "Mikrofon słuchawek nie działa. Spróbuj jeszcze raz." i kończy Sesję. Nigdy nie słucha zamiast tego przez telefon. Słyszysz to 5 do 7 sekund po naciśnięciu: zamknięcie wcześniejszego połączenia i tego może dodać do 1 sekundy każdy. Dziennik mówi, po jakim czasie połączenie było otwarte i przyszedł pierwszy dźwięk oraz co zakończyło czekanie.

Bez uprawnienia OFFKA słucha przez telefon od razu i mówi o tym przy następnej odpowiedzi, w każdej Sesji.

Znane ograniczenia:

- Sprawdzone na Pixel 9 z Androidem 17 i jednym zestawem słuchawkowym: nagrywanie OFFKA otworzyło połączenie po około 0,3 sekundy, a pierwszy dźwięk przyszedł po 0,6 do 0,8 sekundy. Nie sprawdzono: starszego Androida, zestawu bez działającego mikrofonu i drugiego naciśnięcia w trakcie czekania.
- Zestaw, który nie wysyła żadnego dźwięku, nawet szumu, gdy milczysz, wygląda tak, jakby jego mikrofon nie działał, i wtedy OFFKA daje za wygraną. Dziennik mówi wtedy "without any sound". "silenced by Android" oznacza, że Android nie pozwolił OFFKA nagrywać.
- Drugie naciśnięcie kończy czekanie. Zanim połączenie jest otwarte, OFFKA dowiaduje się o nim tylko wtedy, gdy Android to powie: innym sygnałem lub od Androida 16 QPR2 (API 36.1) wiadomością, że polecenie głosowe ma zostać zatrzymane. W przeciwnym razie 5 sekund mija. Połączenie, z którego rezygnuje sam Android, wygląda jak takie naciśnięcie, więc "Przerwano." może też to oznaczać.
- Naciśnięcie, które kończy Sesję, też nie otrzymuje odpowiedzi. Przez około 5 sekund po nim następne naciśnięcie może niczego nie robić.
- Bez uprawnienia przycisk nie dostaje żadnej odpowiedzi. Przez około 5 sekund, dopóki zestaw nie da za wygraną, kolejne naciśnięcie może nic nie robić.
- Przez zestawy słuchawkowe można słuchać tylko te używające profilu Bluetooth hands-free, a nie te połączone wyłącznie przez LE Audio.
- Dźwięk ma jakość rozmowy telefonicznej, więc rozpoznawanie może być gorsze niż przez telefon.

## W samochodzie

OFFKA ma aplikację samochodową dla AARE (`net.prototux.aare`, napisaną pod wersję 1.6.0), otwartoźródłowej alternatywy dla Android Auto. Nie działa z Android Auto Google'a. Sprawdzono ją z desktopowym head unitem AARE, jeszcze nie w samochodzie.

W ustawieniach asystenta głosowego AARE wybierz OFFKA. "Tak samo jak w telefonie" też działa, jeśli OFFKA jest domyślnym asystentem telefonu. Najpierw zezwól raz na mikrofon na telefonie, otwierając tam OFFKA i naciskając "Mów": samochód nie może o niego zapytać.

- Przycisk głosowy otwiera pasek AARE nad bieżącym ekranem. Mów po dźwięku startowym, gdy pasek pokazuje "Słucham". W trakcie Sesji, niezależnie od ekranu, który ją rozpoczął, przycisk lub przycisk zatrzymania na pasku ją kończy.
- Po odpowiedzi pasek zostaje, aż AARE go zamknie, około 9 sekund. Domyślnie w AARE naciśnięcie w tym czasie tylko zamyka pasek. Po wypowiedzianej odpowiedzi, że otwierana jest trasa, OFFKA zamyka pasek od razu, ponieważ zakrywa przycisk do naciśnięcia.
- Otwarcie OFFKA z listy aplikacji AARE też zaczyna słuchanie. Opuszczenie jej ekranu kończy Sesję, chyba że AARE został już poproszony o trasę lub aplikację: odpowiedź jest wtedy dokańczana.
- Telefon może zostać zablokowany z wyłączonym ekranem, a przycisk głosowy działa jak na odblokowanym telefonie, gdy włączone jest "W samochodzie działa mimo blokady". Nic się na nim nie otwiera. Inne wybory blokady i przełącznik opisano w [Opcjach](#opcje).

OFFKA słucha przez mikrofon samochodu. Jeśli nie można go otworzyć lub nie daje dźwięku przez 2 sekundy, OFFKA próbuje jeszcze raz, w sumie trzy razy. Dopiero potem przejmuje go mikrofon telefonu, co może trwać około 8 sekund. Po tym mikrofon samochodu dostaje jedną próbę za każdym razem, aż znów zadziała lub samochód połączy się od nowa. W międzyczasie ekran pokazuje "Przygotowuję słuchanie…". Jeśli mikrofon telefonu też nie daje dźwięku, jak przy zablokowanym telefonie, OFFKA mówi "Mikrofon samochodu nie odpowiada. Naciśnij przycisk jeszcze raz."

Jeśli dźwięk się urwie, gdy mówisz, OFFKA wykonuje to, co usłyszała do tej pory. Jeśli było go mniej niż pół sekundy, próbuje jeszcze raz i odtwarza dźwięk startowy po raz kolejny. W samochodzie słucha najwyżej 12 sekund, bo w hałasie Marmalade może nie zauważyć, że skończyłeś.

W obu przypadkach może brakować końca tego, co powiedziałeś. Przed nowym wydarzeniem OFFKA pyta wtedy na przykład "Dodać: Dentysta, piątek 8 stycznia, od 10:00 do 11:00?" i czeka na "tak". Wszystko inne jest wykonywane od razu.

AARE może też sam wysyłać dźwięk telefonu, gdy samochód nie ma mikrofonu lub go odmawia. Tak czy inaczej OFFKA mówi o tym razem z następną odpowiedzią, raz na połączenie z AARE. Zamknięcie paska po trasie kończy połączenie, więc następna Sesja mówi o tym ponownie.

### Dźwięk startowy w samochodzie

W samochodzie dźwięk oznacza "mów teraz". Pojawia się, gdy mikrofon daje dźwięk i Marmalade jest gotowy, i ponownie za każdym razem, gdy OFFKA słucha po pytaniu lub prośbie o powtórzenie. Mów, gdy dźwięk się skończy: to jest sygnał. To, co powiesz przed nim, w jego trakcie lub w ćwierci sekundy po nim, nie jest użyte. Jeśli nie słyszysz dźwięku, poczekaj na "Słucham" na ekranie samochodu, policz do jednego i mów. Jeśli OFFKA nie może słuchać, mówi dlaczego.

Głośniki samochodu mogą potrzebować chwili, aby przełączyć się z muzyki. OFFKA odtwarza więc najpierw coś zbyt cichego, by to usłyszeć, przez co najmniej pół sekundy, i zatrzymuje to po dźwięku startowym. Znane ograniczenie: samochód może wyciszyć głos, gdy jego mikrofon jest otwarty, i wtedy dźwięku nie słychać. To jest nowe i nie było jeszcze sprawdzane z desktopowym head unitem AARE ani w samochodzie.

### Nawigacja w samochodzie

Frazy są takie same jak [na telefonie](#nawigacja). AARE (`car_navigate`) otwiera trasę w aplikacji nawigacji samochodu, także gdy telefon jest zablokowany, jeśli opcje blokady na to pozwalają. OFFKA nigdy nie zaczyna prowadzenia:

- "Prowadź do domu" pokazuje trasę do domu zapisanego w OFFKA. Naciśnij "Jedź" na ekranie samochodu.
- "Nawiguj do Krakowa" pokazuje listę miejsc. Wybierz jedno, a potem naciśnij "Jedź".

AARE używa aplikacji nawigacji używanej ostatnio w samochodzie lub jedynej. Aby uzyskać Velę, otwórz ją raz w samochodzie z listy aplikacji AARE. "Jedź" to nazwa przycisku Veli; inna aplikacja może nazywać go inaczej.

OFFKA musi być asystentem wybranym w AARE, ponieważ AARE nie przyjmuje poleceń od żadnej innej aplikacji. Jeśli AARE odmówi lub nie odpowie w ciągu 5 sekund, OFFKA to mówi i nie otwiera trasy na telefonie zamiast tego. Po "AARE nie odpowiada" trasa nadal może otworzyć się później. Przycisk głosowy i przycisk zatrzymania wyciszają OFFKA, ale nie cofają trasy, o którą AARE został już poproszony. Sprawdzono to z desktopowym head unitem AARE, jeszcze nie w samochodzie.

Znane ograniczenia:

- Jeśli samochód się rozłączy, gdy pasek jest otwarty, AARE 1.6.0 otwiera OFFKA jeszcze raz. OFFKA otwiera mikrofon na około pół sekundy i dźwięk startowy może zagrać. AARE utrzymuje też to połączenie, więc przy następnych jazdach OFFKA nie powtarza, że używa mikrofonu telefonu.
- Każda aplikacja na telefonie, która poprosi o uprawnienie AARE do pokazywania aplikacji samochodowych, może otworzyć OFFKA tak jak AARE, zacząć słuchać i odczytać rozpoznane słowa. Wypowiedziana wtedy fraza może też zmienić trasę na ekranie samochodu. Android przyznaje to uprawnienie bez pytania.

### Bez samochodu

Desktopowy head unit AARE zamienia komputer w samochód. Podłącz telefon z debugowaniem USB, włącz "Head unit server" w ustawieniach AARE i uruchom `./headunit.sh` w kopii [repozytorium AARE](https://github.com/prototux/AARE). Zobacz [jego instrukcje](https://github.com/prototux/AARE/wiki/Developers). Zaufaj nowemu head unitowi, gdy AARE o to poprosi. W jego oknie V to przycisk głosowy, a Esc to Wstecz, a mikrofon komputera jest mikrofonem samochodu.

Jeśli nic nie słychać, poszukaj `AudioHardening` w wyniku `adb shell dumpsys audio`: nowsze wersje Androida mogą odmawiać dźwięku aplikacjom, które nie są na ekranie.

## Nawigacja

- "Prowadź do domu" otwiera trasę do zapisanego domu.
- "Nawiguj do Krakowa" otwiera trasę do miejsca, które Vela znajdzie dla słów tak, jak zostały wypowiedziane.

Podobne czasowniki, zwroty grzecznościowe i brakujące znaki diakrytyczne też działają. Na telefonie trasy otwierają się tylko w Veli (`app.vela`, napisanej pod wersję 0.5.3874), a OFFKA mówi, co otwiera, gdy Vela się pojawia. Nie może sprawdzić, co Vela robi dalej.

Vela nie pozwala innym aplikacjom na telefonie używać swojego zapisanego domu, więc OFFKA trzyma kopię współrzędnych. Ustaw go na ekranie "Dom", otwieranym z [menu](#wygląd), na jeden z trzech sposobów:

- zapisz bieżącą lokalizację;
- wklej współrzędne, takie jak `50.0614, 19.9366`;
- w Veli wybierz Udostępnij i "Map pin (geo:)" ("Pinezka mapy (geo:)"), wybierz OFFKA i potwierdź. "Open in another maps app" nie wymienia OFFKA.

Zapisywanie bieżącej lokalizacji to jedyne użycie uprawnienia do lokalizacji. Wymaga dokładnej lokalizacji, prosi o nie przy pierwszym użyciu i działa tylko, gdy ekran jest otwarty. Dom jest przechowywany tylko na telefonie i nie jest objęty kopiami zapasowymi.

## Odtwarzanie

Te sterują muzyką lub audiobookiem na telefonie, w dowolnym odtwarzaczu, który oferuje polecenie, na telefonie i w samochodzie, także gdy telefon jest zablokowany przy "Wszystko działa" lub "Bez danych osobistych":

- "Pauza", "zapauzuj", "wstrzymaj", "zatrzymaj" lub "stop" wstrzymuje ją. Pozostaje wstrzymana, gdy OFFKA się kończy.
- "Wznów", "graj dalej", "odtwarzaj dalej" lub samo "odtwarzaj" wznawia odtwarzanie w odtwarzaczu użytym ostatnio. Jeśli ten odtwarzacz jest zamknięty, OFFKA każe Androidowi go uruchomić.
- "Następny" i "poprzedni" przewijają, a muzyka gra dalej.

Można dodać zwroty grzecznościowe i jedno z "muzykę", "utwór", "piosenkę", "rozdział" lub "odtwarzanie", jak w "Następny rozdział, proszę". Z każdym innym słowem OFFKA nie rozumie. Po udanym poleceniu milczy i tylko je pokazuje, żeby nie mówić przez muzykę. To, co się nie udało, wypowiada na głos.

Polecenia działają na odtwarzaczu, który grał, gdy OFFKA zaczęła słuchać. Liczy się tylko dźwięk odtwarzany na tym telefonie: odtwarzacz sterujący innym urządzeniem, taki jak KDE Connect, jest ignorowany. OFFKA nie może sprawdzić, czy odtwarzacz był posłuszny, z wyjątkiem sytuacji po "Wznów", gdy czeka do 5 sekund, aż odtwarzacz zacznie grać.

### Co gra

Te pytania działają na telefonie, w samochodzie, także gdy telefon jest zablokowany przy "Wszystko działa" lub "Bez danych osobistych", oraz z [panelu asystenta](#uruchamianie-gestem-asystenta). Odpowiadają o odtwarzaczu, który grał, gdy Sesja się zaczęła, w każdej aplikacji, która podaje Androidowi tytuł i wykonawcę, takiej jak Spotify lub Audiobookshelf:

- "Co gra?", "co teraz gra?", "co to za utwór", "co to za piosenka", "co to za muzyka", "jaki to utwór?" i "czego słucham?" mówią tytuł i wykonawcę, tak jak podaje je odtwarzacz, na przykład "Dziwny jest ten świat, Czesław Niemen." Przy audiobooku tytuł jest tym, co podaje jego odtwarzacz, często rozdziałem, a wykonawcą jest autor.
- "Kto to śpiewa?", "kto to gra?" i "kto to jest za wykonawca?" mówią tylko wykonawcę, na przykład "Czesław Niemen."

Zwroty grzecznościowe mogą pojawić się gdziekolwiek, jak w "Proszę, co gra?", a wielkość liter i brakujące znaki diakrytyczne nie mają znaczenia. Gdy brakuje tytułu lub wykonawcy, OFFKA mówi drugie. Jeśli brakuje wykonawcy, mówi "Wykonawcy nie znam." po tytule lub samo w odpowiedzi na "Kto to śpiewa?". Jeśli odtwarzacz nie podaje ani tytułu, ani wykonawcy, "Co gra?" mówi "Odtwarzacz nie podaje tytułu." Jeśli nic nie grało, gdy Sesja się zaczęła, w tym odtwarzacz już wstrzymany, lub jeśli zapamiętany odtwarzacz zamknął się w trakcie Sesji, OFFKA mówi tylko "Nic teraz nie gra." Odtwarzacz zapamiętany jako grający, gdy Sesja się zaczęła, jest nadal odczytywany, gdy OFFKA trzyma go wstrzymanego. Potem OFFKA wypowiada odpowiedź, a muzyka gra dalej, jak po każdej innej odpowiedzi.

Tytuł i wykonawca nigdy nie trafiają do dziennika, nigdy nie są zapisywane na telefonie i nigdy nie są pokazywane po Sesji. W trakcie Sesji OFFKA wypowiada je i pokazuje na telefonie lub ekranie samochodu. Gdy Sesja się kończy, tytuł i wykonawca są porzucane i zostaje tylko ogólna odpowiedź, "Muzyka gra dalej.", gdy odczytano odtwarzacz. Dziennik przechowuje tylko rodzaje. Polski głos czyta zagraniczne tytuły według polskich zasad, więc ich wymowa może być niedoskonała. OFFKA nie podaje nazw albumów, czasu do końca ani tego, co grało wcześniej ("Co grało?" nie jest rozumiane). Odczytuje tylko to, co podaje odtwarzacz na telefonie: nie rozpoznaje muzyki po dźwięku ani z innego urządzenia i nie potrzebuje internetu.

Nie wypróbowano jeszcze na telefonie ze wszystkimi odtwarzaczami. Jeszcze do sprawdzenia na Pixel 9: "Co gra?" i "Kto to śpiewa?" ze Spotify, ArchiveTune i Audiobookshelf, także gdy telefon jest zablokowany, z samym tytułem, samym wykonawcą lub bez metadanych, z odtwarzaczem już wstrzymanym, gdy Sesja się zaczyna, z odtwarzaczem zamkniętym lub zmienionym w trakcie Sesji oraz bez dostępu do powiadomień. Do sprawdzenia też: jak dobrze można zrozumieć zagraniczny tytuł, to samo w samochodzie przez AARE oraz czy "Dziennik" nie ma tytułu, wykonawcy ani nazwy odtwarzacza.

### Dostęp do powiadomień

Android pozwala aplikacji sterować innymi odtwarzaczami i czytać, co grają, tylko jeśli ma dostęp do powiadomień. Ekran "Gotowość" otwiera przełącznik. Bez dostępu przestają działać [czytanie powiadomień](#czytanie-powiadomień), [odpowiadanie](#odpowiadanie), polecenia odtwarzania, pytanie [co gra](#co-gra), [muzyka na życzenie](#muzyka-na-życzenie) i [Nie przeszkadzać](#nie-przeszkadzać). Tylko polecenia odczytu i odpowiedzi przy włączonej funkcji "Wiadomości" zaglądają do powiadomień. Pytanie, co gra, dostaje odpowiedź ze sterowania odtwarzaniem: "OFFKA nie ma dostępu do powiadomień, a bez niego nie steruje odtwarzaniem. Sprawdź ekran Gotowość." Pozostałe [szybkie odpowiedzi i sterowanie telefonem](#szybkie-odpowiedzi-i-sterowanie-telefonem) nadal działają.

Przy aplikacji zainstalowanej z pliku Android może najpierw odmówić przełącznika. Otwórz wtedy stronę OFFKA w ustawieniach Androida w Aplikacje, wybierz "Zezwól na ograniczone ustawienia" w menu na górze i spróbuj ponownie.

## Muzyka na życzenie

OFFKA przekazuje nazwę wykonawcy, tytułu lub albumu do ArchiveTune (`moe.rukamori.archivetune`, sprawdzone na telefonie z 16.1.0), która szuka jej i odtwarza to, co znajdzie:

- "Zagraj", "graj", "puść", "puszczaj", "zapuść", "odtwórz", "odtwarzaj", "posłuchajmy", "posłucham", "posłuchałbym", "posłuchałabym" lub "chcę", "chciałbym" albo "chciałabym" z "posłuchać", oraz nazwa, jak w "Zagraj Kuba Badach, Jazzy Christmas". "Muzykę", "utwór", "piosenkę", "album", "płytę" lub "zespół" mogą stać przed nazwą i nie są wyszukiwane.
- "Włącz", "włączaj", "uruchom" lub "odpal" wymaga jednego z tych słów, jak w "Uruchom muzykę: Robbie Williams", bo inaczej może chodzić o aplikację.
- Bez nazwy, jak w "Zagraj muzykę", robi to samo co "Wznów". "Zagraj następny utwór" przewija.

Zawsze odtwarza w ArchiveTune, także gdy gra Spotify lub inny odtwarzacz. To, co grało wcześniej, jest zatrzymywane na dobre, także jeśli nic nie zostanie znalezione lub brakuje ArchiveTune. Jeśli ArchiveTune zacznie grać w ciągu 15 sekund, OFFKA milczy i pokazuje "Gram.". W przeciwnym razie mówi, że ArchiveTune nie wystartowała. Żaden ekran ArchiveTune nie jest otwierany, a aplikacja może być wcześniej zamknięta.

Znane ograniczenia:

- ArchiveTune odpowiada tylko utworami ze swojej biblioteki i z YouTube. Po poproszeniu o album grają pasujące utwory, a nie cały album w kolejności.
- OFFKA nie sprawdza, czy muzyka pasuje, i nie potrafi odróżnić "nic nie znaleziono" od "brak internetu".
- Po niepowodzeniu lub anulowaniu ArchiveTune może mimo to wystartować później.

Sama OFFKA nie ma uprawnienia do sieci, ale nazwa opuszcza telefon: ArchiveTune wysyła ją do internetu, aby jej poszukać. Wymaga to [dostępu do powiadomień](#dostęp-do-powiadomień), ponieważ ArchiveTune przyjmuje polecenia tylko od aplikacji, które go mają.

### Muzyka bez wyraźnego polecenia

Jeśli OFFKA nie rozumie pierwszej frazy wypowiedzianej po jej uruchomieniu, a nie jest to [błędnie zapisane połączenie](#połączenia), ale wspomina o muzyce, jak "Album GTA 6", "Zespół Kult" lub "Możesz puścić Kult", pyta na przykład "Zagrać: GTA 6?" i nic nie odtwarza, zanim nie odpowiesz:

- "Tak", "jasne", "dobra", "zagraj", "puść to" lub sama nazwa odtwarzają ją.
- "Nie" sprawia, że OFFKA mówi "Powiedz jeszcze raz." i słucha jeszcze raz.
- Polecenie, takie jak "Zagraj Niemena", "Pauza" lub "Nie, zagraj Niemena", jest zamiast tego wykonywane. O [prawie poprawne połączenie](#połączenia), takie jak "Zadzwonię do Kasi" lub "Nie, zadzwonię do Kasi", OFFKA pyta.
- "Anuluj" kończy Sesję.
- Po każdej innej odpowiedzi lub ciszy mówi, że nie rozumie, i kończy.

Samej nazwy, takiej jak "Kuba Badach Jazzy Christmas", nie wystarcza: powiedz przed nią "Zagraj". OFFKA prosi o jej powtórzenie, jak przy wszystkim innym, czego nie rozumie. Prosi też o powtórzenie, jeśli fraza ma więcej niż osiem słów, zaczyna się jak jedno z jej poleceń ("zadzwoń", "otwórz") lub jak pytanie ("co", "jaka", "o której"), zawiera tylko słowa takie jak "halo" lub "dobra", albo jeśli brakuje ArchiveTune lub dostępu do powiadomień.

## Szybkie odpowiedzi i sterowanie telefonem

Te odpowiadają wyłącznie z telefonu i działają bez internetu, także gdy telefon jest zablokowany przy "Wszystko działa" lub "Bez danych osobistych", oraz z [panelu asystenta](#uruchamianie-gestem-asystenta). Polecenia i wyniki trafiają do [dziennika](#dziennik) tylko jako rodzaje, nigdy jako liczby lub wypowiedziane słowa.

### Szybkie odpowiedzi

- **Czas:** "Która godzina?", "Która jest godzina?", "Jaka godzina?", "Jaka jest godzina?", "Którą mamy godzinę?", "Który jest czas?" → "Jest 14:20."
- **Data:** "Jaki dziś dzień?", "Jaki dzisiaj dzień?", "Który dziś dzień?", "Jaka dziś data?", "Która data?" → "Niedziela, 27 grudnia 2026." Ekran pokazuje cyfry, ale OFFKA wszystkie swoje godziny i daty mówi słowami: "Jest czternasta dwadzieścia.", "Niedziela, dwudziesty siódmy grudnia dwa tysiące dwudziestego szóstego."
- **Dzień tygodnia dla daty:** "Jaki dzień tygodnia będzie 3 stycznia?", także z "wypada", "jest" lub "to", oraz "jutro", "dziś" lub "w piątek" → "Niedziela." Brakujący dzień ("Jaki dzień tygodnia będzie?") nie jest rozumiany.
- **Bateria:** "Ile mam baterii?", "Ile masz baterii?", "Jaki poziom baterii?", "Ile procent baterii?", "Jaki stan baterii?" → "78 procent.", a podczas ładowania "78 procent. Ładuje się." Jeśli telefon nie podaje poziomu, OFFKA mówi "Nie udało się odczytać baterii."

Czas to czas lokalny telefonu. OFFKA nie podaje czasu w innych miastach, pogody ani czasu i daty w jednym pytaniu.

### Obliczenia i jednostki

- **Sumy:** po dwie liczby naraz, z "razy", "plus", "dodać", "minus", "odjąć", "podzielić przez" (lub "podziel przez") i "procent z" (lub "procent ze"). Na przykład "Ile to 12 razy 7?" → "84.", "Ile to 15 procent z 80?" → "12." i "Ile to 10 podzielić przez 3?" → "Około 3,33." "Ile to" można pominąć, a suma może też zaczynać się od "Ile wynosi" lub "Ile jest".
- Liczby można zapisywać cyframi lub polskimi słowami. Polskie słowa obejmują liczby całkowite od zera do 999, a cyfry także powyżej. Ułamki dziesiętne i zwykłe też działają: "2,5", "2.5", "dwa przecinek pięć", "dwa i pół", "pół", "ćwierć", "półtora" oraz formy dopełniacza takie jak "osiemdziesięciu".
- Wyniki mają najwyżej dwa miejsca po przecinku, z przecinkiem. Zaokrąglony wynik zaczyna się od "Około", a taki, który zaokrąglony byłby zerem, to "Mniej niż 0,01." Liczba taka jak "1.500" nie jest rozumiana, bo może też oznaczać półtora; "1500" i "1,5" są jasne.
- Dzielenie przez zero mówi "Nie da się dzielić przez zero." i nie daje wyniku.
- **Jednostki:** długość, masa, objętość i temperatura, tylko w obrębie jednego rodzaju. Działają oba porządki: "Ile to 5 mil w kilometrach?" → "Około 8,05." i "Ile kilogramów to 10 funtów?" → "Około 4,54." Przyimki to "w", "we" i "na".
- Długość: mm, cm, m, km, cal (inch), stopa (foot), jard (yard), mila (mile). Masa: mg, g, dag, kg, tona, funt (pound), uncja (ounce). Objętość: ml, cl, dl, l, galon, kwarta (quart), pinta (pint). Temperatura: stopnie Celsjusza, Fahrenheita i kelwiny.
- Przeliczenie między różnymi rodzajami mówi "Nie da się tego przeliczyć."

Nie ma walut ani sum z więcej niż dwiema liczbami. Niejasne sumy i jednostki nie są rozumiane, a minus zapisany przed liczbą nie jest zgadywany jako dodatni.

### Głośność

- "Ciszej", "głośniej", "ścisz muzykę", "przycisz trochę muzykę, proszę", "Możesz ściszyć muzykę?", "Zmniejsz głośność", "Zwiększ głośność", "Podgłoś muzykę" i podobne zmieniają muzykę o około 10 procent jej zakresu, co najmniej o jeden poziom. "Dużo ciszej" lub "dużo głośniej" zmieniają ją o około 30 procent.
- "Głośność na 50 procent", "Głośność 50 procent", "Muzyka na 50 procent", "Dźwięk na 50%" ustawiają głośność muzyki na ten procent. "Wycisz muzykę", "Wycisz" lub "Wycisz dźwięk" ustawiają ją na zero.
- "Mów ciszej", "mów głośniej", "Mów dużo ciszej" i podobne zmieniają własny głos OFFKA w ten sam sposób, ale nigdy do zera. Przed Androidem 17 to głośność muzyki; od Androida 17 to własny strumień asystenta.
- OFFKA potwierdza poziom odczytany z telefonu: "Muzyka na 40 procent.", "Mówię na 20 procent.", "Muzyka na 0 procent." Gdy muzyka jest już na końcu zakresu, mówi "Muzyka jest już najgłośniej." lub "Muzyka jest już najciszej." Dla własnego głosu: "Mówię już najgłośniej." lub "Mówię już najciszej."
- Android może pozwolić telefonowi osiągnąć niższy poziom niż wybrany, na przykład ze słuchawkami. OFFKA mówi wtedy poziom, który naprawdę osiągnięto. Stałe wyjście lub inna awaria mówią "Nie udało się zmienić głośności."
- Dzwonek, budziki, połączenia i powiadomienia mają własne głośności i nie są zmieniane: "Ścisz dzwonek" i "Głośniej alarm" nie są rozumiane.

W samochodzie, którego system dźwięku ma własną głośność, "ciszej" może zmienić tylko poziom telefonu, bez słyszalnej zmiany. Zmiana jest tak czy inaczej odczytywana z telefonu. Sterowanie głośnością głosem nie było jeszcze sprawdzane na telefonie ani w samochodzie.

### Latarka

- "Włącz latarkę" włącza latarkę, a "Wyłącz latarkę" ją wyłącza; formy grzecznościowe takie jak "Czy możesz włączyć latarkę?" i "Zgaś latarkę" też działają.
- OFFKA potwierdza stan odczytany z telefonu: "Latarka włączona." lub "Latarka wyłączona." Jeśli latarka jest już włączona, zostaje włączona i OFFKA to mówi.
- Gdy aparat jest w użyciu lub telefon nie ma aparatu z lampą błyskową, nic się nie zmienia i OFFKA mówi "Nie udało się włączyć latarki." lub "Nie udało się wyłączyć latarki."

Latarka nie wymaga nowego uprawnienia. Android może ją wyłączyć, gdy aplikacja, która ją włączyła, się kończy, co może się zdarzyć jakiś czas po Sesji. Nie było to jeszcze sprawdzane na telefonie. "Włącz latarkę" nigdy nie otwiera aplikacji, a "Włącz Latarnik" nadal otwiera aplikację Latarnik.

### Nie przeszkadzać

- "Włącz nie przeszkadzać", także z "tryb" i "nieprzeszkadzać", włącza Nie przeszkadzać, dopóki nie zostanie wyłączone. Połączenia i budziki przechodzą, jak pozwalają ustawienia Nie przeszkadzać w twoim telefonie.
- OFFKA używa trybu priorytetowego Androida, nigdy całkowitej ciszy. Jeśli Nie przeszkadzać jest już włączone, tryb telefonu zostaje bez zmian, a OFFKA mówi "Nie przeszkadzać włączone."
- "Wyłącz nie przeszkadzać", także z "usuń", "skasuj", "odwołaj", "anuluj", "zdejmij" i ich bezokolicznikami takimi jak "usunąć", "skasować", "odwołać", "anulować", "zdjąć" lub "zdejmować", kończy tylko tryb włączony przez samą OFFKA. Może to zrobić także po ponownym uruchomieniu OFFKA lub telefonu. Tryb włączony przez użytkownika zostaje włączony: "Ten tryb włączono na telefonie, więc nie mogę go wyłączyć." Gdy jest już wyłączony: "Nie przeszkadzać jest wyłączone."
- Potwierdzenie jest odczytywane z telefonu: "Nie przeszkadzać włączone." lub "Nie przeszkadzać wyłączone." Niepowodzenie mówi "Nie udało się włączyć nie przeszkadzać." lub "Nie udało się wyłączyć nie przeszkadzać."

Potrzebuje tego samego [dostępu do powiadomień](#dostęp-do-powiadomień) co odtwarzanie, bez nowego uprawnienia. Bez niego nic się nie zmienia i OFFKA mówi "Nie przeszkadzać jest wyłączone w OFFKA, bo nie ma on dostępu do powiadomień." Nie ma Nie przeszkadzać na czas ("na godzinę" nie jest rozumiane), a OFFKA nie zmienia Wi-Fi, Bluetootha ani jasności. Nie przeszkadzać głosem nie było jeszcze sprawdzane na telefonie.

Ręczne sprawdzenia, które wciąż trzeba zrobić na Pixel 9, to każde sterowanie przy zablokowanym i odblokowanym telefonie, latarka dziesięć minut po Sesji oraz głos OFFKA przy włączonym Nie przeszkadzać. W samochodzie: "ciszej" i "głośniej" przy grającej muzyce.

## Połączenia

OFFKA dzwoni do osób z kontaktów telefonu, na telefonie i w samochodzie. Działa, gdy telefon jest zablokowany przy "Wszystko działa", lub z przycisku głosowego samochodu z włączonym obejściem. "Bez danych osobistych" i "Nic nie działa" odmawiają, chyba że obowiązuje obejście w samochodzie:

- "Zadzwoń do Karoli", także z "dzwoń do" lub "zatelefonuj do", oraz "Połącz mnie z Karolą".

Imię i nazwisko mogą być odmienione, w dowolnej kolejności i bez znaków diakrytycznych. Przed każdym połączeniem OFFKA pyta "Zadzwonić do: Karola Nowak?" i dzwoni tylko po "tak", także jeśli pasuje tylko jeden kontakt. Potem mówi "Dzwonię: Karola Nowak." i dzwoni. Zakończ Sesję, gdy mówi, a połączenia nie będzie. Jeśli nazwy nie można wypowiedzieć na głos, na przykład bez polskiego głosu, połączenia też nie ma.

Jeśli nie jest pewne, kto lub który numer jest brany pod uwagę, pyta o to najpierw:

- Pasują dwa lub trzy kontakty albo numery: wymienia je. Odpowiedz nazwą lub jej częścią, rodzajem numeru takim jak "komórka" albo "pierwszy", "drugi", "trzeci". Numer oznaczony jako domyślny w Kontaktach jest używany bez pytania, który.
- Pasuje więcej kontaktów lub żaden: prosi o imię i nazwisko.
- Istnieje tylko podobna nazwa: pyta, czy chodzi o ten kontakt, i czeka na "tak" lub "nie". "Tak" tutaj wystarcza do połączenia.

"Nie", "żaden" i "anuluj" kończą Sesję. Każde pytanie jest powtarzane raz po niejasnej odpowiedzi.

Moduł rozpoznawania mowy czasem zapisuje początek błędnie, jak w "Zadzwonię do Kasi", "Zadzwonił do Kasi" lub "Za dzwon do Kasi". Jeśli nazwa po "do" pasuje do kontaktu, OFFKA pyta "Zadzwonić do: Kasia Zielińska?" i dzwoni tylko po "tak". Jeśli pasuje kilka kontaktów, najpierw pyta który. Jeśli nie pasuje żaden, tylko podobny albo tylko jeden bez numeru, OFFKA traktuje frazę jak każdą inną, której nie rozumie. Na zablokowanym telefonie przy "Wszystko działa" nie pyta "Zadzwonić do: …?", bo wymieniłoby to kontakt, z wyjątkiem samochodu z przycisku głosowego z włączonym obejściem. "Bez danych osobistych" i "Nic nie działa" odmawiają zamiast tego połączenia. Traktuje też frazę jako nierozumianą bez [uprawnień do połączeń](#uprawnienia-do-połączeń). "Połącz mnie z" musi być rozumiane dokładnie.

### Nazwy kontaktów

Gdy OFFKA musiała zapytać, kogo masz na myśli, zapamiętuje nazwę, którą powiedziałeś najpierw, gdy połączenie zostanie nawiązane. Po "Zadzwoń do Karo" pyta, kto to jest, a od tego czasu pyta tylko, czy zadzwonić. Zapamiętana nazwa działa tylko wtedy, gdy to wszystko, co powiedziałeś, także odmieniona. Późniejszy wybór zastępuje wcześniejszy.

Ekran "Nazwy kontaktów i aplikacji", otwierany z [menu](#wygląd), wymienia te nazwy tak, jak zostały wypowiedziane, na przykład "do Karoli". Można tam je usunąć lub wpisać nową i wybrać jej kontakt. Przechowywane są tylko nazwy i odniesienia do kontaktów, na telefonie i poza kopiami zapasowymi. Zmiana nazwy kontaktu ich nie psuje. Ten sam ekran zawiera [nazwy aplikacji](#nazwy-aplikacji).

### Uprawnienia do połączeń

OFFKA potrzebuje dostępu do kontaktów i do telefonu. Nigdy nie prosi o nie w trakcie Sesji. Ekran "Gotowość" otwiera ustawienia aplikacji, gdzie zezwala się na oba w uprawnieniach. Tylko odczytuje kontakty i nigdy ich nie zmienia.

Znane ograniczenia:

- Każdy, kto trzyma zablokowany telefon, może uruchomić OFFKA, zadzwonić do twoich kontaktów i usłyszeć ich nazwy, chyba że wybrano "Bez danych osobistych" lub "Nic nie działa" albo wyłączono dzwonienie w [Opcjach](#opcje).
- Nie przyjmuje podyktowanych numerów, a Android nie pozwala takim aplikacjom dzwonić na numery alarmowe.
- Pseudonimy, firmy i relacje zapisane w Kontaktach nie są wyszukiwane. Nietypowe odmiany mogą liczyć się tylko jako podobne.
- Przy dwóch kartach SIM i braku domyślnej do połączeń Android pyta na ekranie telefonu.
- OFFKA przekazuje połączenie Androidowi i nie wie, czy zostało połączone.

### Oddzwanianie

- "Oddzwoń", "Kto dzwonił" i "Kto do mnie dzwonił", także ze zwrotami grzecznościowymi. "Oddzwoń do Karoli" wskazuje osobę, a "Oddzwoń do niego" oznacza ostatniego dzwoniącego. Moduł rozpoznawania mowy często zapisuje "oddzwoń" jako "odzwoń", "oddwoń" lub "oddzwój", co znaczy to samo, podobnie jak "oddzwonię".
- Patrzy na nieodebrane i odrzucone połączenia z ostatnich siedmiu dni. Zablokowane połączenia nigdy się nie liczą, a połączenie przestaje się liczyć, gdy od tego czasu rozmawiałeś z tym numerem, w dowolnym kierunku i przez co najmniej sekundę.
- Najnowszy dzwoniący, do którego można oddzwonić, jest podawany: "Nieodebrane od: Karola, dziś o 14:20. Oddzwonić?" lub "Odrzucone od: …". Kilka nieodebranych lub odrzuconych połączeń z tego samego numeru, także zapisanych inaczej, liczy się jako jedno: "Nieodebrane 3 razy, ostatnio dziś o 14:20, od: Karola." Numer spoza Kontaktów jest mówiony w całości: "numer 600 100 200". Numer współdzielony przez kilka kontaktów wymienia je wszystkie: "Mama lub Tata". Bez dostępu do kontaktów mówi zamiast tego numer.
- Ukryty numer jest pomijany, gdy można oddzwonić na inny numer. Gdy dzwoniły tylko ukryte numery, OFFKA mówi "Dzwonił ktoś z ukrytego numeru, dziś o 14:20. Nie da się oddzwonić." Gdy nie ma nic, "W ostatnim tygodniu nie ma nieodebranych połączeń."
- "Tak", "oddzwoń" lub "zadzwoń" zgadza się, także ze zwrotami grzecznościowymi. OFFKA mówi "Dzwonię: Karola." i dzwoni na dokładnie ten numer, który dzwonił. "Nie", "żaden" lub "anuluj" kończy z "Nie dzwonię." Jedna niejasna odpowiedź jest ponawiana pytaniem; po kolejnej lub dwukrotnej ciszy do nikogo się nie dzwoni.
- Z nazwą osoba jest znajdowana jak przy "Zadzwoń do Karoli". Jeśli pasuje kilka, używana jest jedyna, która dzwoniła. OFFKA zadaje to samo pytanie, na przykład "Nieodebrane od: Karola Nowak, dziś o 14:20. Oddzwonić?", i dzwoni na numer, który dzwonił, tylko po potwierdzeniu. Jeśli ta osoba nie dzwoniła, jest to zwykłe połączenie, więc jeśli OFFKA musi zapytać, o kogo chodzi, twoja odpowiedź jest zapamiętywana jak zwykle.
- Oddzwanianie jest wyłączone, dopóki nie włączysz go w [Opcjach](#opcje), nawet jeśli Android sam przyznał uprawnienie. Wymaga też włączonego "Dzwonienie". Gdy jest wyłączone, rejestr połączeń nigdy nie jest odczytywany: "Oddzwoń" mówi "Oddzwanianie jest wyłączone w opcjach OFFKA.", a "Oddzwoń do Karoli" to zwykłe połączenie. Przy wyłączonym "Dzwonienie" oba mówią "Dzwonienie jest wyłączone w opcjach OFFKA."
- Włączone bez uprawnienia: "Oddzwoń" mówi "Oddzwanianie nie działa, bo OFFKA nie ma uprawnienia do rejestru połączeń." Pozycja w "Gotowość" mówi wtedy "Wyłączone. Brakuje uprawnienia do rejestru połączeń." i otwiera ustawienia aplikacji; można też wyłączyć oddzwanianie w "Opcje" bez przyznawania go. Rejestr, którego nie można odczytać lub który zajmuje ponad 5 sekund, daje "Nie udało się odczytać połączeń." Prośba z nazwą w obu przypadkach jest zwykłym połączeniem, chyba że kontakty też zajmują ponad 5 sekund. Jeśli zbyt wolne są tylko kontakty, "Oddzwoń" mówi numer zamiast nazwy. Bez uprawnienia do dzwonienia OFFKA podaje, kto dzwonił, i mówi "Nie mogę oddzwonić, bo OFFKA nie ma uprawnienia do telefonu." bez pytania.

Uprawnienie do rejestru połączeń telefonu to `READ_CALL_LOG`. Domyślna rola asystenta je obejmuje, więc Android może przyznać je bez pytania, gdy OFFKA je zadeklaruje; przełącznik "Oddzwanianie" w "Opcje" nadal pozostaje wyłączony, dopóki go nie włączysz. To uprawnienie jest silnie ograniczone: instalator musi na nie pozwolić. `adb install` robi to domyślnie; inny sposób instalacji może tego nie robić, a wtedy ustawienia Androida nie oferują dla niego uprawnienia.

Oddzwanianie pokazuje tylko najnowszego dzwoniącego. Nie ma listy wszystkich nieodebranych połączeń, nie oferuje kolejnego dzwoniącego po "nie", niczego nie oznacza jako przeczytane i nie wysyła żadnej wiadomości ani poczty głosowej. Nigdy nie zmienia, nie przechowuje ani nie kopiuje rejestru telefonu; własny dziennik OFFKA zawiera tylko rodzaje wyników i liczby. Każdy, kto trzyma zablokowany telefon, może kazać OFFKA oddzwonić na numer najnowszego dzwoniącego po potwierdzeniu, gdy opcje blokady na to pozwalają. Nie sprawdzono jeszcze na telefonie, w tym czy Android sam przyznaje uprawnienie i czy oddzwanianie działa przy zablokowanym telefonie.

## Wiadomości

OFFKA wysyła nowego SMS-a do jednego z twoich kontaktów, dopiero po odczytaniu go i usłyszeniu "tak":

- "Wyślij SMS do Karoli: będę za 5 minut", "Napisz SMS do Karoli: …", "Napisz wiadomość do Karoli: …", "Wyślij wiadomość do Karoli: …" lub samo "Napisz do Karoli: …". Także "SMS do Karoli", "Wiadomość do Karoli" i "Eska do Karoli" bez czasownika oraz "Napisz mi SMS do Karoli". "Wyślij do Karoli" bez "SMS" nie jest rozumiane jako wiadomość.
- Nazwa kończy się na dwukropku, po którym jest spacja lub koniec, jeśli moduł rozpoznawania mowy go zapisał; dwukropek w tekście, jak w "17:30", zostaje w nim. W przeciwnym razie decydują kontakty: najwięcej słów po "do", które pasują do kontaktu, to nazwa, a reszta to tekst. "Napisz do Karoli Nowak będę później" wysyła "Będę później".
- Bez tekstu OFFKA pyta "Jaka treść?". Gdy go dyktujesz, pauza 1,2 sekundy kończy tekst zamiast zwykłych 0,5. W samochodzie tekst podyktowany po "Jaka treść?" może trwać do 30 sekund; tekst wypowiedziany w samym Poleceniu jest nadal ograniczony do 12 sekund, jak każde Polecenie.
- Odbiorca jest znajdowany jak przy [połączeniach](#połączenia), z [zapamiętanymi nazwami](#nazwy-kontaktów) i tymi samymi pytaniami. Nazwa zapamiętana po SMS-ie jest przechowywana jako "do Karoli", tak samo jak przy połączeniach, więc nazwa nauczona do SMS-a zmienia to, do kogo OFFKA dzwoni, i odwrotnie. Z kilku numerów używany jest jedyny komórkowy, w przeciwnym razie domyślny, a w przeciwnym razie OFFKA pyta, który.
- Tekst jest wysyłany tak, jak został rozpoznany, z wielką pierwszą literą i polskimi literami, nawet jeśli przez to składa się z kilku części SMS-a. OFFKA nigdy nie zmienia słów.

Przed wysłaniem OFFKA odczytuje go w całości: "SMS do: Karola Nowak. Treść: Będę za 5 minut. Wysłać?" Wysyła tylko wyraźne "tak" lub "tak, wyślij" po zakończeniu tego odczytu. Samo "Wyślij" i "tak, ale nie teraz" są niejasne: OFFKA odczytuje go jeszcze raz, a po drugiej niejasnej odpowiedzi nic nie wysyła. Cisza, odczyt, którego nie usłyszano w całości, drugie naciśnięcie, zatrzymanie lub dźwięk zajęty przez połączenie, zanim "tak" zostało zrozumiane, też niczego nie wysyłają. Po "nie" OFFKA prosi jeszcze raz o tekst i odczytuje go ponownie; drugie "nie" kończy. "Anuluj" kończy od razu. Gdzie OFFKA odpowiada, mówi "Nie wysyłam.", także gdy po dwukrotnym pytaniu "Jaka treść?" nie przyszedł żaden tekst.

To, co zostało odczytane, jest wysyłane: odbiorca, numer i tekst nie są ponownie wyszukiwane, nawet jeśli kontakt zostanie w międzyczasie przemianowany lub jego numer się zmieni. SMS jest wysyłany raz i nigdy nie jest powtarzany samoczynnie. Potem OFFKA mówi, jak poszło:

- "Wysłane.", gdy Android zgłosił każdą część jako wysłaną.
- "Nie udało się wysłać SMS-a, bo nie ma zasięgu.", jak w trybie samolotowym, lub "Nie udało się wysłać SMS-a.", gdy sieć go odmawia.
- "Nie wiem, czy SMS wyszedł. Sprawdź w aplikacji wiadomości.", gdy sieć nic nie mówi w ciągu 10 sekund. Mógł mimo to wyjść.
- "Wybierz w ustawieniach telefonu kartę SIM do SMS-ów." przy dwóch kartach SIM i żadnej wybranej do SMS-ów. Nic nie jest wysyłane.

Zatrzymanie po rozpoczęciu wysyłania nie cofa SMS-a: gdy "tak" zostało zrozumiane, SMS idzie, nawet jeśli zakończysz Sesję. Ponieważ OFFKA nie jest aplikacją telefonu do SMS-ów, Android sam przechowuje to, co wysłano, a twoja aplikacja wiadomości to pokazuje.

### Nowa wiadomość na WhatsApp

Powiedz „Napisz do Karoli na WhatsApp: będę za 5 minut”. Jeśli podasz tylko odbiorcę, na przykład „Wyślij WhatsApp do Karoli”, OFFKA zapyta „Jaka treść?”. Możesz też powiedzieć „na WhatsAppie” lub „przez WhatsApp”. Dwukropek oddziela adresata od treści: „Napisz do Karoli: mam nowy numer na WhatsApp” to SMS. Wybór numeru i jedna poprawka po „nie” działają jak przy SMS-ie.

Po pełnym odczycie zakończonym pytaniem „Przygotować?” powiedz „tak”. OFFKA otworzy rozmowę z wpisanym tekstem. **Sprawdź odbiorcę i treść, a następnie samodzielnie naciśnij Wyślij.** Tylko WhatsApp może poinformować, że numer nie jest zarejestrowany. OFFKA nie zachowuje szkicu i nie wysyła zastępczego SMS-a.

Włącz „Wiadomości” i zezwól na dostęp do kontaktów. Potrzebny jest odblokowany telefon, również w samochodzie. W samochodzie rozmowa otwiera się na telefonie i potrzebna jest zgoda na wyświetlanie nad innymi aplikacjami. Polski numer możesz zapisać jako `600100200`, `0600100200`, `48600100200`, `+48 600 100 200` lub `0048 600 100 200`. Spacje (także nierozdzielające), nawiasy, kropki i łączniki są pomijane. Numery zagraniczne zapisz z „+” lub „00”. Działa tylko zwykły WhatsApp (`com.whatsapp`), dla jednej osoby, bez grup i załączników. Gdy „Wiadomości” są włączone, a WhatsApp jest wyłączony lub niezainstalowany, ekran „Gotowość” pokazuje „Wyłączone. Brakuje aplikacji WhatsApp.” bez przycisku „Otwórz Opcje”. To nie jest problem. Otwarcie rozmowy wymaga jeszcze sprawdzenia na telefonie.

### Uprawnienia do SMS-ów

Wiadomości są wyłączone, dopóki nie włączysz "Wiadomości" w [Opcjach](#opcje), nawet jeśli Android sam przyznał uprawnienie. Gdy są wyłączone, nic nie jest czytane: "Wiadomości są wyłączone. Włącz je na ekranie Gotowość." Bez uprawnienia: "Wiadomości są wyłączone, bo OFFKA nie ma uprawnienia do SMS-ów.", a bez dostępu do kontaktów "…do kontaktów." Pozycja "Wiadomości" w "Gotowość" pokazuje jedno lub drugie. SMS jest osobisty: "Bez danych osobistych" i "Nic nie działa" odmawiają go na zablokowanym telefonie, chyba że obowiązuje obejście w samochodzie. Przy "Wszystko działa" każdy, kto trzyma zablokowany telefon, może wysłać SMS-a do twoich kontaktów po odczytaniu.

Uprawnienie to `SEND_SMS`. Jak `READ_CALL_LOG` należy do domyślnej roli asystenta i jest silnie ograniczone, więc obowiązują te [same uwagi](#oddzwanianie) o samodzielnym przyznawaniu go przez Androida i o instalacji. OFFKA nadal nie ma uprawnienia do sieci. Jej własny dziennik zawiera tylko rodzaj wyniku, liczbę części i czasy, nigdy tekstu, nazwy ani numeru.

Znane ograniczenia: brak podyktowanych numerów, brak kilku odbiorców, brak wysyłania później i brak obrazów. Nie sprawdzono jeszcze na telefonie, w tym czy Android sam przyznaje uprawnienie, długich wiadomości, trybu samolotowego i tego, czy normalne pauzy w dyktowaniu są łączone.

### Czytanie powiadomień

W „Opcjach” włącz „Wiadomości” i otwórz „Powiadomienia czytane na głos”. Wyszukaj i zaznacz aplikacje. Początkowo żadna aplikacja nie jest zaznaczona. Do odczytu potrzebny jest [dostęp do powiadomień](#dostęp-do-powiadomień).

Przy ustawieniu „Wszystko działa” każdy, kto trzyma zablokowany telefon, może usłyszeć nazwy rozmów, nadawców i treść wiadomości. „Bez danych osobistych” i „Nic nie działa” wymagają odblokowania. Wyjątkiem jest przycisk głosowy samochodu, gdy włączysz „W samochodzie działa mimo blokady”.

Jeśli odpowiedź jest niejasna, OFFKA pyta jeszcze raz, a po drugiej niejasnej odpowiedzi nic nie czyta. Możesz też usłyszeć:

- „Nie wybrano aplikacji do czytania powiadomień. Wybierz je w Opcjach.”
- „Nie ma powiadomień z wybranych aplikacji.”
- „Nie ma powiadomień z wiadomościami.”
- „Nie mogę odczytać powiadomień, bo OFFKA nie ma dostępu do powiadomień.”
- „Tej wiadomości nie ma już w powiadomieniach.”

„Co mam w powiadomieniach?”, „Jakie mam powiadomienia?”, „Co przyszło?” lub „Sprawdź powiadomienia” podaje liczbę rozmów, ich nazwy i aplikacje od najnowszej. Na „Przeczytać pierwszą?” odpowiedz „tak”, „pierwszą” albo „przeczytaj”. „Nie”, „anuluj” i cisza kończą odczyt. Jeśli powiadomienie zniknie, OFFKA nie przeczyta innego.

„Przeczytaj wiadomość”, „Przeczytaj powiadomienie” lub „Przeczytaj ostatnią wiadomość” od razu czyta najnowszą wiadomość, np. „Rodzina, Signal: Karola: Już jadę.” Gdy brakuje tekstu, usłyszysz „Treść jest ukryta.” Potem możesz osobno powiedzieć „Odpisz”.

OFFKA sprawdza na żądanie aktywne powiadomienia MessagingStyle z wybranych aplikacji, pomija podsumowania grup i nie oznacza wiadomości jako przeczytanych. Zapisuje tylko nazwy pakietów na telefonie. Dziennik nie zawiera nazw aplikacji, rozmów, nadawców ani treści.

### Odpowiadanie

Jeśli OFFKA pyta "Czy chodzi o …?", powiedz "tak", aby wybrać tę rozmowę, lub "nie", aby zakończyć. Na "WhatsApp czy SMS?" powiedz nazwę aplikacji. Jeśli wymienia różne osoby, powiedz pełne imię i nazwisko. Wybranie rozmowy nadal pozostawia osobne potwierdzenie przed wysłaniem.

- Brak dostępu: "Odpisywanie jest wyłączone, bo OFFKA nie ma dostępu do powiadomień."
- Brak kwalifikującego się powiadomienia: "Nie ma wiadomości, na którą mogę odpisać." Brak dopasowania osoby: "Nie ma wiadomości od tej osoby, na którą mogę odpisać."
- Tylko grupy: "Czekają tylko wiadomości z grup. Podaj nazwę grupy." Jeśli pominiesz nazwę grupy po "w grupie", usłyszysz "Podaj nazwę grupy." Nieznana grupa daje "Nie ma takiej grupy, na którą mogę odpisać." Powtórz polecenie z nazwą grupy.
- Jeśli rozmowa znika: "Tej wiadomości już nie ma w powiadomieniach, więc nie mogę odpisać." Jeśli aplikacja odmawia: "Nie udało się odpisać."
- Jeśli zatrzymasz w trakcie przekazywania lub zajmie to dłużej niż 10 sekund: "Nie wiem, czy odpowiedź została przekazana. Sprawdź w aplikacji wiadomości." Sprawdź przed ponowną próbą. OFFKA nigdy nie ponawia samoczynnie.

Powiedz "Odpisz: już jadę", aby odpowiedzieć w najnowszej rozmowie indywidualnej, lub "Odpowiedz Karoli: już jadę". Powiedz "Odpisz Karoli na WhatsApp", aby wybrać aplikację. Bez tekstu słyszysz "Karola, WhatsApp. Jaka treść?" Nazwij grupę wprost: "Odpisz w grupie Rodzina". OFFKA rozpoznaje ją jako grupę i pyta, gdy pasuje kilka rozmów.

Odpowiadanie wymaga "Wiadomości" i [dostępu do powiadomień](#dostęp-do-powiadomień). Obowiązują te same blokada osobistych poleceń i opcje samochodowe co przy SMS-ach. Każdy, kto może używać osobistych poleceń, może usłyszeć nazwę i aplikację oraz odpowiedzieć. Polecenie „Odpisz” korzysta z metadanych i przycisku odpowiedzi aktywnych powiadomień MessagingStyle. Wybór aplikacji do odczytu nie ogranicza odpowiadania.

Wysłuchaj "Odpowiedź do: Karola, WhatsApp. Treść: Już jadę. Wysłać?" Obowiązują te same zasady potwierdzenia, poprawiania i anulowania co przy SMS-ach. Po "tak" OFFKA sprawdza jeszcze raz to samo powiadomienie i nazwę i raz używa jego bieżącego przycisku odpowiedzi. Jeśli zniknęło, nie ma żadnego zastępstwa. "Przekazane do WhatsApp." oznacza, że aplikacja przyjęła odpowiedź; dostarczenie jest nieznane. Działa to z każdą aplikacją oferującą zgodne powiadomienie, w tym z SMS, Signal i Telegram. Testy na urządzeniu są w toku.

## Aplikacje

- "Otwórz Audiobookshelf", także z "uruchom", "włącz", "włączaj" lub "odpal", oraz z "aplikację" lub "apkę" przed nazwą.

OFFKA szuka wśród aplikacji na liście aplikacji telefonu, po nazwach tam pokazanych. Nazwa może być odmieniona, powiedziana częściowo albo zapisana razem lub osobno, jak "Archive Tune". Mówi "Otwieram: Audiobookshelf.", gdy aplikacja się pojawia.

Jeśli nie ma pewności, pyta, jak przy [połączeniach](#połączenia):

- Aplikacja, której cała nazwa została wypowiedziana, otwiera się od razu: "Otwórz Mapy" otwiera "Mapy", także jeśli istnieje "Mapy offline".
- Pasują dwie lub trzy aplikacje: wymienia je. Odpowiedz nazwą lub jej częścią albo "pierwsza", "druga", "trzecia".
- Pasuje więcej aplikacji: mówi ile, i prosi o pełną nazwę.
- Istnieje tylko podobna nazwa: pyta, czy chodzi o tę aplikację, i czeka na "tak", jej nazwę lub "nie". Nazwa zapisana tak, jak brzmi po polsku, też liczy się jako podobna: "odiobuk szelf" to Audiobookshelf, a "jutub" to YouTube. Jeśli brzmienie pasuje lepiej niż litery, OFFKA pyta o tę aplikację.
- Kilka aplikacji ma tę samą nazwę: OFFKA pyta "Są 2 aplikacje Zegar. Pierwsza czy druga?"

"Włącz", "włączaj", "uruchom" i "odpal" ze słowem takim jak "muzykę", "utwór" lub "album" dotyczą [muzyki](#muzyka-na-życzenie). Powiedz "Otwórz Muzyka" lub "Włącz aplikację Muzyka" dla aplikacji o takiej nazwie.

Na telefonie aplikacje otwierają się tylko, gdy jest odblokowany. Gdy jest zablokowany, OFFKA nie wymienia też żadnych zainstalowanych aplikacji. W samochodzie aplikacja otwiera się na ekranie samochodu przez AARE (`car_open`), także gdy telefon jest zablokowany, jeśli opcje blokady na to pozwalają, i nigdy zamiast tego na telefonie. OFFKA musi być asystentem wybranym w AARE. Wyłączenie "Otwieranie aplikacji" w [Opcjach](#opcje) odmawia jej wszędzie bez odczytywania listy zainstalowanych aplikacji.

### Nazwy aplikacji

Możesz nadać aplikacji własne nazwy, na przykład "audiobooki" dla Audiobookshelf. "Otwórz audiobooki" otworzy ją wtedy na telefonie i w samochodzie. Wpisz nazwę na ekranie "Nazwy kontaktów i aplikacji", naciśnij "Wybierz aplikację" i wybierz aplikację z listy, którą można filtrować po nazwie. Działa to bez dostępu do kontaktów. Aplikacja może mieć kilka nazw, ale nazwa ma tylko jedną aplikację: jeśli ma ją inna aplikacja, ekran mówi którą, i zastępuje ją dopiero po "Zmień". Kontakt może mieć tę samą nazwę, bo "zadzwoń do" nigdy nie oznacza aplikacji.

OFFKA zapamiętuje też nazwę sama. Gdy spytała "Czy chodzi o aplikację Audiobookshelf?", powiedziałeś "tak" i aplikacja się otworzyła, nie pyta już o tę nazwę. Jeśli potwierdziłeś złą aplikację, usuń nazwę na ekranie. Niczego nie uczy się:

- gdy poprosiła cię o wybór. Jeśli "Otwórz Audiobookshelx" jest tak blisko "Audiobookshelf", jak "Audiobookshelv", pyta za każdym razem "Którą aplikację: Audiobookshelf czy Audiobookshelv?";
- gdy może brakować końca polecenia lub gdy AARE otworzył inną aplikację albo żadnej. Jeśli AARE nie mówi, którą aplikację otworzył, twoje "tak" się liczy;
- gdy nazwa jest już jedną z twoich. Te zastępujesz tylko ty, na ekranie.

Co warto wiedzieć o tych nazwach:

- Twoja własna nazwa ma pierwszeństwo przed nazwami zainstalowanych aplikacji. Działa tylko wtedy, gdy to wszystko, co powiedziałeś, także odmieniona i zapisana razem lub osobno.
- Jeśli jej aplikacja nie jest zainstalowana, OFFKA mówi, że nie ma takiej aplikacji, i nie otwiera żadnej innej, nawet zainstalowanej aplikacji, która naprawdę tak się nazywa. Usuń nazwę na ekranie, aby otworzyć tamtą. Ekran oznacza takie nazwy, a działają one znów po zainstalowaniu aplikacji.
- Jeśli to, co powiedziałeś, pasuje do dwóch twoich nazw, a aplikacja jednej nie jest zainstalowana, OFFKA pyta, zanim otworzy drugą.
- Jeśli twoich nazw nie można odczytać, OFFKA pyta "Czy chodzi o aplikację …?" przed otwarciem jakiejkolwiek aplikacji. Jeśli nie znajdzie żadnej, mówi, że nie udało się otworzyć aplikacji.
- Po "włącz", "uruchom" i "odpal" słowa o [muzyce](#muzyka-na-życzenie) nadal mają pierwszeństwo. Dla takiej nazwy powiedz "otwórz".
- Przechowywane są tylko nazwa i odniesienie do aplikacji, na telefonie i poza kopiami zapasowymi.
- Nazw aplikacji nie wypróbowano jeszcze na telefonie.

### Ograniczenia otwierania aplikacji

- W samochodzie otwierają się tylko aplikacje, które AARE tam oferuje. AARE może wziąć inną aplikację o podobnej nazwie. OFFKA mówi wtedy, która została otwarta, lub że nie wie.
- AARE otwiera własne ekrany dla "Home", "Dashboard", "Map", "Apps", "App list" i "Launcher". OFFKA nie prosi go o aplikacje o tych nazwach i mówi, że nie otwierają się w samochodzie.
- Pasek AARE może zasłaniać część otwartej aplikacji, aż AARE go zamknie, około 9 sekund po odpowiedzi.
- Niczego poza pozycją nie odróżnia aplikacji o jednej nazwie, a OFFKA nie potrafi powiedzieć, która jest która. Z więcej niż trzech można wybrać tylko pierwsze trzy. W samochodzie AARE wybiera spośród nich.
- Android może zablokować otwarcie aplikacji, nie mówiąc o tym OFFKA, która wtedy nadal mówi "Otwieram". Widziano to na telefonie z aplikacją testową, która nie miała okna na ekranie. OFFKA ma okno, gdy otwiera aplikację.
- Po "AARE nie odpowiada" aplikacja nadal może otworzyć się później.
- Aplikacje profilu służbowego lub innego użytkownika telefonu nie są znajdowane.
- OFFKA nie zamyka żadnych aplikacji, nie otwiera żadnego miejsca wewnątrz aplikacji i nie pamięta, którą z kilku aplikacji wybrałeś, chyba że ich nazwa była tylko podobna, a wszystkie mają tę samą.
- Otwierania aplikacji nie wypróbowano jeszcze na telefonie, z desktopowym head unitem AARE ani w samochodzie.

## Minutniki i budziki

Ustawia je własna aplikacja zegara telefonu, bez otwierania ekranu. Działają tak samo na telefonie i w samochodzie, także gdy telefon jest zablokowany przy "Wszystko działa" lub "Bez danych osobistych". Samej OFFKA nie wypróbowano jeszcze z zegarem na telefonie, tylko z małą aplikacją testową.

- **Minutnik:** "Ustaw minutnik na dziesięć minut", także z "włącz" lub "nastaw", "minutnik dziesięć minut", "odlicz pół godziny". Od jednej sekundy do 24 godzin, słowami lub cyframi: "godzinę i 15 minut", "półtorej godziny", "kwadrans", "90 sekund".
- **Budzik:** "Obudź mnie o szóstej trzydzieści", "ustaw budzik na siódmą", także z "nastaw", "budzik na siedemnastą", z godzinami z [kalendarza](#dodawanie-wydarzenia), oraz "obudź mnie za osiem godzin" z każdym czasem trwania, jaki może mieć minutnik. Dzwoni, gdy ta godzina następnym razem nadejdzie. Można jednym słowem po "do" lub "na" powiedzieć, po co to jest, jak w "do pracy" lub "na pociąg", i można to pominąć.
- **Powtarzany budzik:** "codziennie", "w dni robocze", "od poniedziałku do piątku", "w weekendy", "w soboty", "w poniedziałki i środy", "w każdą niedzielę".

"Możesz ustawić minutnik na 10 minut", "możesz mnie obudzić o siódmej rano" i "proszę ustawić budzik na siódmą" też działają.

OFFKA powtarza, co ustawia: "Ustawiam minutnik na 10 minut.", "Ustawiam budzik na jutro, 6:30.", "Ustawiam budzik w dni robocze, 6:30." Zegar nikomu nie mówi, czy to zrobił, dlatego OFFKA nie mówi "ustawione".

Godzina od pierwszej do jedenastej bez "rano", "po południu", "wieczorem" lub "w nocy" jest pytaniem: "Rano czy po południu?" Nie jest, jeśli dzień zostawia tylko połowę: "dziś o siódmej" powiedziane w południe to 19:00, a "jutro o siódmej" to 7:00, ponieważ 19:00 jutro jest dalej niż o dobę. W kalendarzu zamiast tego przyjmuje się prawdopodobną, ale budzik w złej połowie dnia jest gorszy. "Wieczorem", "w nocy" lub godzina taka jak "siedemnasta" też jest odpowiedzią. "Dziś o pierwszej w nocy" powiedziane od 16:00 to najbliższa noc. Północ należy do końca powiedzianego dnia, więc "w soboty o północy" to "w nocy z soboty na niedzielę". OFFKA pyta też o brakujący lub niejasny czas trwania, godzinę lub dzień oraz czy dobrze zrozumiała frazę, której końca mogła nie usłyszeć. "Nie", "żaden" i "anuluj" kończą Sesję.

### Uprawnienie do minutników i budzików

OFFKA potrzebuje uprawnienia "Wyświetlanie nad innymi aplikacjami". Bez niego Android po cichu nie pozwala zegarowi wystartować, gdy nic z OFFKA nie jest na ekranie, jak w samochodzie, a OFFKA nie mogłaby tego zauważyć. Nie rysuje niczego nad innymi aplikacjami. Bez uprawnienia nic nie jest wysyłane do zegara, także na telefonie, a OFFKA to mówi. Pozycja "Minutniki i budziki" na ekranie "Gotowość" otwiera ekran Androida do tego uprawnienia. Nigdy nie jest o nie proszone w trakcie Sesji.

Znane ograniczenia:

- Głosem niczego nie anuluje się, nie zmienia ani nie wymienia. Na "wyłącz budzik" i podobne OFFKA mówi, że tego nie robi. Nie potrafi powiedzieć, ile zostało minutnikowi. Użyj aplikacji zegara.
- Budzik na dzień inny niż ten, w którym jego godzina nadejdzie najbliżej, jest odrzucany. "Jutro o północy" też.
- "W niedziele" brzmi jak "w niedzielę", więc samo oznacza jedną niedzielę. Powiedz "w każdą niedzielę".
- Minutniki i budziki nie dostają nazw. Z innym słowem niż jedno po "do" lub "na", jak w "na poranny trening", "na weekend" lub "codziennie oprócz niedzieli", budzik nie jest rozumiany. Dla minutnika OFFKA pyta wtedy jak długo.
- W noc zmiany czasu na zimowy godzina występuje dwa razy, a zegar bierze późniejszą. Jeśli "za dwie godziny" to wcześniejsza, OFFKA pyta o godzinę.
- "Za 10 sekund" to nie czas dla budzika, bo zegar zna tylko minuty.
- "Włącz budzik" nie włącza budzika, który sam ustawiłeś.
- Wszystkie mają etykietę "OFFKA" w zegarze. Bez niej zegar włączyłby twój własny budzik na tę samą godzinę zamiast dodać nowy.
- Z kilku aplikacji zegara OFFKA używa tej wybranej w Androidzie, a w przeciwnym razie własnej telefonu.
- Każdy, kto trzyma zablokowany telefon, może ustawiać minutniki i budziki, gdy wybrano "Wszystko działa" lub "Bez danych osobistych".

## Kalendarz

Działają tak samo na telefonie i w samochodzie, także gdy telefon jest zablokowany przy "Wszystko działa" lub z przycisku głosowego samochodu z włączonym obejściem. "Bez danych osobistych" i "Nic nie działa" ich odmawiają. Nie wypróbowano ich jeszcze na telefonie.

### Dodawanie wydarzenia

- "Dodaj spotkanie jutro o dziesiątej z Karolą", także z "zapisz", "wpisz" lub "wstaw". Liczy się jako to polecenie, jeśli powiedziano dzień, godzinę, "do kalendarza", "w kalendarzu" lub "wydarzenie".

Nazwa to to, co zostało, bez odmiany: "Dodaj dentystę jutro" daje "Dentystę". Android musi najpierw potwierdzić wydarzenie. Potem OFFKA powtarza wszystko: "Dodane: Spotkanie z Karolą, piątek 8 stycznia, od 10:00 do 11:00."

- **Dzień:** "dziś", "jutro", "pojutrze", "w piątek" (najbliższy po dzisiejszym), "w przyszły piątek" (ten z następnego tygodnia), "za trzy dni", "za tydzień", "za dwa tygodnie w piątek" (piątek tego tygodnia), "3 stycznia", "trzeciego stycznia 2028".
- **Godzina:** "o dziesiątej", "na dwunastą", "o 10:30", "wpół do ósmej", "za piętnaście ósma", "w południe", "od dziesiątej do dwunastej", "za dwie godziny", także z "rano", "po południu", "wieczorem" lub "w nocy". Bez takiego słowa pierwsza do szóstej jest po południu, a siódma do jedenastej rano. Jeśli to dziś minęło, to druga połowa dnia: "dziś o dziesiątej" powiedziane o 20:00 to 22:00. Koniec to następny raz, gdy jego godzina nadchodzi po początku: "od piątej do siódmej" to od 17:00 do 19:00, a "od dwudziestej drugiej do szóstej" kończy się następnego ranka.
- Bez końca wydarzenie trwa godzinę, a bez godziny cały dzień. "Urodziny", "imieniny" i "rocznica" bez godziny powtarzają się co rok.
- **Alert:** godzinę wcześniej, a dla całych dni dzień wcześniej o 9:00. Albo powiedz "przypomnij pół godziny wcześniej", "przypomnij dzień wcześniej" lub "bez przypomnienia". Jeśli na alert jest już za późno, OFFKA to mówi. Powiadomienie przychodzi z aplikacji kalendarza telefonu, a nie z OFFKA.

OFFKA pyta o brakującą nazwę lub dzień oraz o niejasny dzień lub godzinę, takie jak "od piątku do niedzieli", "około dziesiątej" lub "przed ósmą". Odpowiedź o nazwie może też zawierać dzień i godzinę. "Nie", "żaden" i "anuluj" kończą Sesję.

### Przypomnienia

- "Przypomnij mi o siedemnastej, żeby kupić mleko", "przypomnij mi jutro o ósmej o lekach", "przypomnij mi za pół godziny o praniu", także z "przypominaj", "ustaw przypomnienie" lub "dodaj przypomnienie".
- "Przypominaj mi codziennie o ósmej o lekach", także "co tydzień", "w każdy poniedziałek", "w niedziele", "co miesiąc dziesiątego", "co roku 3 stycznia".

Przypomnienie to wydarzenie trwające 15 minut w [tym samym kalendarzu](#który-kalendarz), z alertem na początku. Nie oznacza cię jako zajętego. Powiadomienie przychodzi z aplikacji kalendarza telefonu: OFFKA nie pokazuje żadnego, nic nie mówi, gdy przychodzi czas, i nie trzyma listy. Gdy Android potwierdzi wydarzenie z jego alertem, OFFKA powtarza wszystko: "Przypomnę jutro, 28 grudnia, o 17:00: Kupić mleko."

To, o czym przypomnieć, jest zachowywane tak, jak wypowiedziane, bez "żeby", "aby", "by" lub "że", ale z "o": "O lekach". Inne polecenie w nim, jak w "żeby zadzwonić do mamy", nie jest wykonywane. Dni i godziny są takie jak przy [wydarzeniach](#dodawanie-wydarzenia). Godzina bez dnia to następny raz, gdy nadejdzie. "Za pół godziny" jest zaokrąglane w górę do następnej pełnej minuty. Czas mniejszy niż 10 sekund od teraz liczy się jako miniony, bo Android może dostać wydarzenie za późno na jego alert. Bez godziny OFFKA zawsze pyta "O której?", a powiedziane wcześniej "wieczorem" liczy się do odpowiedzi. Pyta też, o czym przypomnieć, kiedy, którego dnia miesiąca lub roku oraz o wszystko niejasne. "Nie", "żaden" i "anuluj" kończą Sesję.

- Gdy godzina zostanie podana, kolejny czas po "żeby" lub "że" należy do tego, o czym przypomnieć: "jutro o ósmej, żeby zadzwonić o dziesiątej". Powtórzenie lub "jutro" na samym końcu nadal liczy się do przypomnienia. Po "codziennie" dzień tygodnia tam zostaje w tym, o czym przypomnieć. Dla innego dnia tam, jak w "o ósmej, żeby pójść do dentysty w piątek", OFFKA pyta, który dzień jest brany pod uwagę.
- Powtarzane przypomnienie nie ma końca. Usuń je w aplikacji kalendarza. Inne powtórzenia, takie jak "co drugi dzień", "w poniedziałki i środy", "co wieczór", "co kwartał" lub "codziennie od jutra", są odrzucane. Podobnie wyjątki i końce, gdziekolwiek powiedziane: "oprócz niedzieli", "przez tydzień", "do piątku". Przy "co miesiąc" dzień taki jak "do dziesiątego", a przy "co roku" każda data, jest terminem i zostaje w tym, o czym przypomnieć.
- "W niedziele" to każda niedziela, a "w niedzielę" jedna. Brzmią podobnie, więc zależy to od tego, które z nich zostanie rozpoznane. Odpowiedź mówi, które to jest.
- "Co miesiąc" trzydziestego pierwszego pomija krótsze miesiące, a "co roku" 29 lutego wszystkie poza latami przestępnymi. Jeśli zegary pomijają godzinę powtarzanego przypomnienia w jego pierwszym dniu, OFFKA zaczyna od następnego dnia, który ją ma. Nie sprawdzono, co kalendarz robi, gdy pomijają ją później.
- Głosem niczego nie odkłada się, nie zmienia ani nie usuwa, i nic nie zależy od miejsca ani osoby.
- Aplikacja kalendarza decyduje o dźwięku, a Nie przeszkadzać może go wyciszyć. Jeśli kalendarz jest zsynchronizowany, inne urządzenia też mogą ci przypominać.

### Odczyt planu dnia

- "Co mam dziś w kalendarzu?", "Co mam jutro?", "Jaki mam plan na piątek?"

Wymienia do trzech wydarzeń z kalendarzy pokazywanych przez aplikację kalendarza telefonu oraz ile ich jeszcze jest. Z dzisiejszych pomija to, co się zakończyło. Odrzucone wydarzenia też są pomijane. Przypomnienia są wymieniane jak każde inne wydarzenie.

### Który kalendarz

Ekran "Kalendarz", otwierany z [menu](#wygląd), wymienia kalendarze, które przyjmują wydarzenia. Wybierz tam jeden. Bez wyboru OFFKA używa jedynego pokazanego lub, spośród kilku, tego, który Android oznacza jako główny. Ukrytego używa tylko wtedy, gdy go wybierzesz. OFFKA przechowuje ID wybranego kalendarza i skrót jego konta i nazwy. Po zmianie jego nazwy wybierz go ponownie.

OFFKA nigdy nie prosi o uprawnienie w trakcie Sesji. Ekran "Gotowość" otwiera ustawienia aplikacji, gdzie zezwala się na kalendarz.

Znane ograniczenia:

- OFFKA nie zmienia ani nie usuwa wydarzeń, nikogo nie zaprasza i niczego nie wyszukuje ("Kiedy mam dentystę?"). Czas trwania ("na dwie godziny"), który powiesz, zostaje w nazwie i nie ma innego efektu.
- Powtarzane wydarzenia, takie jak "co piątek", są odrzucane, poza urodzinami i podobnymi corocznymi. [Przypomnienie](#przypomnienia) może się powtarzać. "Prezent na urodziny" to nie urodziny.
- Po "o", "na" i podobnych słowach liczebnik porządkowy to najczęściej godzina. OFFKA zna częste wyjątki, takie jak "o pierwszej pomocy" lub "na drugą dawkę", ale inna nazwa tego rodzaju może zostać wzięta za godzinę, co słyszysz, gdy jest powtarzana. Odwrotnie, "o drugiej grupy" lub podobne może stracić swoją godzinę.
- Z alertu można podać tylko, ile wcześniej. Z czymkolwiek innym o nim, jak "przypomnij o dziewiątej", całe polecenie nie jest rozumiane.
- Z "do listy", "do notatek", "do playlisty" i podobnymi to nie jest wydarzenie, chyba że powiedziano też "do kalendarza".
- Coroczne wydarzenie 29 lutego pojawia się tylko w latach przestępnych, choć OFFKA mówi "co roku".
- "Rano" lub "wieczorem" bez godziny zostaje w nazwie, a wydarzenie trwa cały dzień. Północ jako początek jest pytaniem, bo może należeć do obu dni.
- Wydarzenie już przekazane Androidowi zostaje, gdy zakończysz Sesję. Jeśli Android do tego czasu lub w ciągu 5 sekund nie odpowiedział, OFFKA nie wie, czy zostało dodane, i mówi o tym.
- Każdy, kto trzyma zablokowany telefon, może słuchać i dodawać wydarzenia oraz ustawiać przypomnienia przy "Wszystko działa". Wybierz "Bez danych osobistych" lub "Nic nie działa" w [Opcjach](#opcje), aby je odrzucać.

## Mowa

Mowa jest rozpoznawana na telefonie przez Marmalade STT (`app.marmalade.stt`, napisany pod wersję 1.3.1). Zainstaluj go i dodaj silnik obsługujący język polski. OFFKA sama nagrywa dźwięk, trzyma go tylko w pamięci i nie ma uprawnienia do sieci.

Odpowiedzi wypowiada domyślny silnik syntezy mowy telefonu, który potrzebuje polskiego głosu (na przykład SherpaTTS z zainstalowanym polskim głosem). Wybierz silnik w ustawieniach systemowych. Bez polskiego głosu odpowiedzi pojawiają się tylko na ekranie.

### Dźwięk startowy

Dwa krótkie wznoszące się dźwięki oznaczają "mów teraz". Są takie same na telefonie, w zestawie słuchawkowym i w samochodzie. OFFKA oblicza je sama, z nut `1-dwa-w-gore` w [`make_sounds.py`](experiments/sounds/make_sounds.py). Pojawiają się tylko wtedy, gdy mikrofon daje dźwięk. Jeśli nie daje, nie ma ich, a OFFKA mówi, co jest nie tak.

Na telefonie, także z zestawem przewodowym, OFFKA otwiera mikrofon już wtedy, gdy zadaje pytanie lub prosi o powtórzenie albo ponowne wypowiedzenie polecenia. Odrzuca to, co nagrywa do końca swojej wypowiedzi. Domyślnie zaraz potem słychać sygnał. Żeby móc odpowiedzieć od razu, wyłącz **Opcje → Funkcje → Dźwięk startowy po odpowiedzi**. Pierwszy nasłuch w każdej Sesji zawsze ma sygnał. W samochodzie i w Sesjach rozpoczętych przyciskiem zestawu Bluetooth sygnał i moment otwarcia mikrofonu pozostają bez zmian.

Mów, gdy się skończą. To, co nagrano do tego czasu, jest odrzucane, żeby dźwięki nie trafiły do tekstu. Wlicza się w to krótka cisza po nich, w której wędrują przez głośnik i z powrotem do mikrofonu: 150 ms na telefonie oraz 250 ms w samochodzie, w zestawie słuchawkowym i gdy cokolwiek innego połączone przez Bluetooth odtwarza dźwięk telefonu. Te długości są szacunkami i nie były jeszcze sprawdzane z nowym dźwiękiem. Jeśli dźwięki trafiają do tekstu, cisza jest za krótka. Jeśli pierwsze słowo jest ucięte, jest za długa.

Od końca dźwięku ekran pokazuje na telefonie "Słucham". Marmalade może jeszcze wtedy się przygotowywać, do 15 sekund po tym, jak mikrofon zaczął dawać dźwięk. To, co powiesz w międzyczasie, jest dla niego zachowywane. Jeśli do tego czasu nie jest gotowy, OFFKA mówi, że rozpoznawanie się nie udało. Jeśli sam mikrofon robi pauzę, gdy gra dźwięk, lub Android gubi część nagrania, tyle samo brakuje na początku tego, co mówisz.

Jeśli mikrofon telefonu daje tylko ciszę bez żadnego szumu przez 2 sekundy, OFFKA uznaje, że nie działa.

W zestawie słuchawkowym Bluetooth dźwięk może być odtwarzany jako dźwięk rozmowy, który ma własną głośność.

Gdy otwarty jest główny ekran lub panel, przyciski głośności są kierowane do głośności głosu i dźwięku startowego OFFKA (jeszcze nie sprawdzone na telefonie). Od Androida 17 ta głośność jest osobna od głośności muzyki. Wcześniej jest ta sama, więc muzyka zmienia się razem z nią. Na innych ekranach OFFKA przyciski robią to, co gdzie indziej w Androidzie.

OFFKA nie zauważa, że jej głos jest ściszony do zera. Kontakt jest wtedy wołany, choć nazwa była tylko pokazana.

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
