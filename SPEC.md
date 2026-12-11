# RCH: specifikacija

> Verzija 0.1 · 11. 12. 2026 · status: specifikacija i predlog izgleda; kod još ne postoji
> Redosled rada je u [ROADMAP.md](ROADMAP.md).

---

## 1. Vizija

**RCH** (Run · Cycle · Hike) je Android aplikacija za beleženje trčanja, vožnje bicikla i planinarenja, samo pomoću telefona.

- Snima rutu GPS-om i meri distancu, vreme, tempo ili brzinu, uspon i korake.
- Ima mnogo statistike: nedelja, mesec, godina, ukupno, po sportu.
- Lični rekordi i medalje, kao u Nike Run Club-u.
- Individualna je: nema feed-a, pratilaca, lajkova ni komentara. Deliš kada ti hoćeš, kao sliku.
- Uvozi celu istoriju iz Strave (ZIP arhiva) i pojedinačne GPX, TCX i FIT fajlove.
- Besplatna je za sve. Donacije dolaze kasnije.

## 2. Principi

1. **Telefon je glavni.** Snimanje i pregled rade bez interneta. Server čuva kopiju i vraća sve posle reinstalacije ili na novom telefonu.
2. **Bez društvenog sloja.** Nema javnih profila, pretrage drugih korisnika ni rang lista. Svako vidi samo svoje podatke (RLS).
3. **Server čuva samo sirove podatke:** aktivnosti, GPS tragove i profil. Statistika, rekordi i medalje se računaju na telefonu iz aktivnosti. Zato uvoz stare istorije odmah daje i rekorde i medalje.
4. **Podaci su korisnikovi.** Brisanje naloga briše sve sa servera.
5. **Štedi bateriju.** GPS radi samo dok traje snimanje. Van aktivnosti nema praćenja u pozadini.

## 3. Identitet

| Šta | Vrednost |
|---|---|
| Ime | RCH (radni naziv). Na Play-u „RCH: Run, Cycle, Hike“ |
| Paket | `app.rch` (konačno pre prve objave; posle se ne menja) |
| Sportovi | trčanje, bicikl, planinarenje |
| Jezici | engleski (podrazumevano), srpski ćirilica, srpski latinica |
| Jedinice | samo metrički: km, m, km/h, min/km |
| Cena | besplatno; donacije kasnije |

## 4. Arhitektura

```
Android (Compose, MapLibre, Room, foreground servis za snimanje)
        │  supabase-kt (Auth, PostgREST, Storage) · WorkManager za sinhronizaciju
        ▼
Supabase: Postgres + RLS · Auth (Google) · Storage (GPS tragovi)
```

### 4.1 Tehnologije

- AGP 9.5.3, Kotlin 2.4.21, Compose BOM 2026.09.00, Material 3, minSdk 26, targetSdk 37 (kao ostali projekti).
- Ručni DI: `AppContainer` u `RchApp`.
- Navigation Compose 2.10 sa `@Serializable` rutama.
- Room 2.8: lokalna baza i glavni izvor podataka.
- supabase-kt 3.9 (auth, postgrest, storage), Ktor OkHttp.
- Credential Manager i `googleid` za Google prijavu (isto kao AdRate).
- `play-services-location` (Fused Location) za GPS.
- MapLibre Native Android sa OpenFreeMap stilom (bez API ključa). `MapSnapshotter` pravi mapu za sliku za deljenje.
- WorkManager 2.12 za sinhronizaciju i uvoz.
- Garmin FIT SDK (Java) za FIT fajlove. GPX i TCX čitamo sami (`XmlPullParser`).
- Grafikoni: sopstveni Compose `Canvas`, bez biblioteke.
- Fontovi: Oswald za brojeve i naslove (ima ćirilicu), sistemski Roboto za tekst.

### 4.2 Struktura

```
supabase/migrations/   core (profili), activities, storage (+ tests/database pgTAP)
app/src/main/java/app/rch/
  data/       Room baza i DAO, Supabase klijent, repozitorijumi, sinhronizacija
  tracking/   TrackingService (foreground), izvor lokacije, filtriranje tačaka, auto-pauza, koraci, barometar
  domain/     računanje: distanca, splitovi, uspon, najbolji segmenti, rekordi, medalje, statistika
  importer/   Strava ZIP, GPX, TCX, FIT, mapiranje sportova, duplikati
  share/      pravljenje slike za deljenje
  ui/         navigation, home, record, activity, history, stats, medals, profile, settings, import
  util/       formatiranje (tempo, brzina, trajanje), jezik
app/src/test/  JVM testovi (računanje, parseri, medalje)
play/          Play listing, pravne stranice, uputstvo za objavu
```

### 4.3 Konfiguracija

Kao u AdRate-u: vrednosti dolaze iz `local.properties` (nije u git-u), a na CI-u iz env promenljivih.

| Ključ u `local.properties` | Env (CI) | Šta |
|---|---|---|
| `supabase.url` | `SUPABASE_URL` | adresa Supabase projekta |
| `supabase.key` | `SUPABASE_KEY` | publishable (anon) ključ |
| `google.webClientId` | `GOOGLE_WEB_CLIENT_ID` | OAuth **Web** client ID (i za Android prijavu) |
| `map.styleUrl` | `MAP_STYLE_URL` | opciono, podrazumevano OpenFreeMap „liberty“ (svetla) i „dark“ (tamna) |

Build bez Supabase vrednosti ne pada: aplikacija prikazuje ekran „Server nije podešen“.

### 4.4 Prijava

Isto kao AdRate: samo Google nalog, Credential Manager vraća ID token sa nonce-om, a Supabase (`signInWith(IDToken)`) pravi sesiju.
- Prijava je obavezna pri prvom pokretanju. Posle toga aplikacija radi i bez interneta.
- Pri odjavi se brišu lokalni podaci (posle provere da je sve poslato na server).

## 5. Sportovi i merenja

| | Trčanje | Bicikl | Planinarenje |
|---|---|---|---|
| Glavna mera | tempo (min/km) | brzina (km/h) | tempo (min/km) i vreme |
| GPS interval | 1 s | 1 s | 3 s (štedi bateriju) |
| Auto-pauza | uključena | uključena | isključena |
| Splitovi | na 1 km | na 5 km | na 1 km |
| Koraci i kadenca | da | ne | samo koraci |
| Posebno | rekordi na standardnim distancama | najbolja vremena na 10–100 km | najviša tačka, uspon po satu |

Za svaku aktivnost se meri:
- ukupno vreme i vreme u pokretu, distanca;
- prosečni i najbolji tempo ili brzina, splitovi;
- uspon i spust, najmanja i najveća visina;
- koraci i prosečna kadenca (senzor koraka, uz dozvolu „fizička aktivnost“);
- kalorije, samo procena (MET × težina × vreme), i to ako je težina uneta u profilu;
- mapa rute.

**Kvalitet podataka:**
- Tačke sa preciznošću lošijom od 25 m i nemogući skokovi brzine se odbacuju.
- Uspon: barometar ako ga telefon ima, inače GPS visina. Visina se glača, a promena se broji tek preko praga od 3 m, da šum ne pravi lažni uspon.
- Auto-pauza: trčanje staje ispod 0,5 m/s, a nastavlja iznad 1 m/s. Bicikl staje ispod 1 m/s, a nastavlja iznad 2 m/s. Vreme u pokretu se računa uvek, i za planinarenje.

### 5.1 Snimanje

- **Pre starta:** izbor sporta, stanje GPS signala („traži se signal“ / „spremno“), dugme Start.
- **Tokom:**
  - foreground servis tipa `location` i obaveštenje sa vremenom i distancom;
  - radi sa zaključanim ekranom;
  - velike brojke, pauza i nastavak;
  - kraj se potvrđuje dugim držanjem, da se ne prekine slučajno.
- **Prekid:** tačke se upisuju u Room na svakih 10 s. Ako sistem ugasi aplikaciju, aktivnost se posle ponovnog pokretanja nastavlja ili čuva.
- **Posle kraja:**
  - sažetak, automatski naslov („Jutarnje trčanje“, „Popodnevna vožnja“), beleška, sačuvaj ili odbaci;
  - aktivnost kraća od 100 m ili od 1 min nudi odbacivanje.
- **Štednja baterije:** uputstvo za Xiaomi, Samsung i Huawei (kako isključiti optimizaciju baterije za RCH). Prikazuje se jednom, posle prve aktivnosti.
- **Dozvole:** `ACCESS_FINE_LOCATION`, `FOREGROUND_SERVICE_LOCATION`, `POST_NOTIFICATIONS`, `ACTIVITY_RECOGNITION`. Bez `ACCESS_BACKGROUND_LOCATION`, jer servis kreće dok je aplikacija otvorena.

## 6. Aktivnosti, detalji i pretraga

- **Lista:** grupisana po mesecima, sa zbirom za svaki mesec. Svaka stavka ima mini mapu, sport, distancu, vreme i tempo ili brzinu.
- **Detalji:**
  - mapa i glavne brojke;
  - splitovi (tabela i stubići);
  - grafikoni visine i tempa ili brzine kroz distancu;
  - rekordi postignuti u toj aktivnosti;
  - izmena naslova, beleške i sporta, brisanje, deljenje.
- **Pretraga:** samo sopstvene aktivnosti.
  - Traži po tekstu (naslov, beleška, mesto), sportu, periodu i rasponu distance.
  - Mesto je naziv mesta gde je aktivnost počela. Dobija se od Android `Geocoder`-a u pozadini i čuva se uz aktivnost.

## 7. Statistika

- **Period:** nedelja, mesec, godina, sve. **Filter:** jedan sport ili „sve“.
- **Zbirovi:** broj aktivnosti, distanca, vreme, uspon, prosečni tempo ili brzina, najduža aktivnost.
- **Grafikoni:**
  - distanca po nedeljama ili mesecima;
  - poređenje sa prethodnim periodom („+12 % u odnosu na novembar“);
  - udeo sportova;
  - kalendar aktivnih dana.

## 8. Rekordi i medalje

### 8.1 Lični rekordi

Rekord je **najbolji segment unutar bilo koje aktivnosti**, ne samo cela aktivnost. Najbrži 5 km može biti deo trčanja od 12 km.

| Trčanje | Bicikl | Planinarenje |
|---|---|---|
| 1 km, 5 km, 10 km, polumaraton (21,1 km), maraton (42,2 km) | 10 km, 20 km, 40 km, 100 km | najduže planinarenje |
| najduže trčanje | najduža vožnja | najveći uspon |
| najveći uspon | najveći uspon | najviša tačka |

- Računa se kliznim prozorom po kumulativnoj distanci, u linearnom vremenu.
- Uvezene aktivnosti bez GPS traga (ručno unete u Stravi) ulaze samo u zbirove, ne i u segmente.

### 8.2 Medalje

Sve kategorije:

| Kategorija | Primeri |
|---|---|
| Rekordi | medalja za svaki novi lični rekord, sa istorijom obaranja |
| Prvi put | prva aktivnost u svakom sportu; prvih 5 km, 10 km, polumaraton, maraton; prvih 50 i 100 km biciklom; prvih 1000 m uspona |
| Nizovi | 3, 7, 14, 30 i 100 dana zaredom; 4, 12, 26 i 52 nedelje zaredom (bilo koji sport) |
| Ukupno | trčanje 50–5000 km, bicikl 100–10 000 km, planinarenje 25–500 km; ukupan uspon 1000 m, 8849 m („Everest“) i dalje |
| Mesečni izazovi | npr. „50 km trčanja“, „200 km biciklom“, „3 planinarenja“, „aktivan 12 dana“; ispunjen izazov ostaje kao medalja tog meseca („Decembar 2026“) |

- Zaključane medalje su sive i pokazuju napredak („312 / 500 km“).
- Posle aktivnosti koja otključa medalju prikazuje se kratka animacija.
- Medalje se računaju iz podataka. Uvoz stare istorije zato dodeljuje i stare medalje, sa pravim datumima.

## 9. Deljenje (slika)

Odobreno 11. 12. 2026 (opcija A).
- **Šabloni:**
  1. mapa rute i brojke;
  2. samo linija rute na providnoj pozadini, kao nalepnica preko fotografije;
  3. samo brojke;
  4. statistika za mesec ili godinu;
  5. nova medalja ili rekord.
- **Formati:** 1080 × 1920 (story) i 1080 × 1080 (objava).
- **Slanje:** Android meni za deljenje (`ACTION_SEND` + `FileProvider`) → WhatsApp, Instagram, Viber…
- **Privatnost:** prvih i poslednjih 200 m rute se po podrazumevanju ne vidi, da se ne vidi kuća. Ovo se isključuje u podešavanjima.

## 10. Uvoz

### 10.1 Strava arhiva

Korisnik je dobija ovako: Strava sajt → Settings → My Account → „Download or Delete Your Account“ → „Request Your Archive“. Stiže mejl sa ZIP fajlom.

- **Sadržaj ZIP-a:** `activities.csv` i folder `activities/` (`.gpx`, `.gpx.gz`, `.tcx.gz`, `.fit.gz`).
- **Čitanje:**
  - ZIP se čita kao tok, bez raspakivanja na disk;
  - radi u WorkManager poslu, a napredak se vidi u obaveštenju.
- **Mapiranje sportova:**
  - Run, Trail Run, Virtual Run → trčanje;
  - Ride, Mountain Bike Ride, Gravel Ride, E-Bike Ride, Virtual Ride → bicikl;
  - Hike → planinarenje;
  - ostalo se preskače i navodi u izveštaju (šetnja je otvoreno pitanje, §16).
- **Podaci:** naslov i opis dolaze iz CSV-a, a vreme i ruta iz samog fajla. Aktivnost bez fajla ulazi samo kao zbir iz CSV-a, bez mape.
- **Duplikati:** preskače se aktivnost sa istim sportom, početkom ±2 min i distancom ±5 %. Strava ID se čuva u `source_id`, pa ponovni uvoz iste arhive ne pravi duplikate.
- **Izveštaj na kraju:** „Uvezeno 412 · duplikati 38 · preskočeno 9 (plivanje 6, teretana 3)“.

### 10.2 Pojedinačni fajlovi

GPX, TCX i FIT (i `.gz`):
- iz menija „Uvezi fajl“;
- preko „Otvori pomoću“ ili „Podeli“ u RCH iz drugih aplikacija (intent filter).

Sport se uzima iz fajla, a ako ga nema, aplikacija pita.

### 10.3 Nike Run Club

Direktnog uvoza nema (NRC nema javni API ni izvoz fajlova). Put: NRC → Strava (alatka treće strane) → Strava arhiva → RCH.

### 10.4 Izvoz

Nije u prvoj verziji, jer su podaci i na telefonu i na serveru. Kasnije: GPX jedne aktivnosti.

## 11. Model podataka, sinhronizacija i bezbednost

| Tabela | Sadržaj | Ko čita | Ko piše |
|---|---|---|---|
| `profiles` | ime, težina (opciono, za kalorije), podešavanja koja prate nalog | vlasnik | vlasnik |
| `activities` | `id` (UUID sa telefona), sport, početak i vremenska zona, ukupno vreme i vreme u pokretu, distanca, uspon i spust, najmanja i najveća visina, prosečna i najveća brzina, koraci, kalorije, naslov, beleška, mesto, pojednostavljena ruta (encoded polyline), splitovi (`jsonb`), izvor (`recorded`, `strava`, `file`), `source_id`, `updated_at`, `deleted_at` | vlasnik | vlasnik |

- **Storage:** privatni bucket `tracks`, putanja `<userId>/<activityId>.bin.gz`. Pun trag je u kompaktnom binarnom formatu sa gzip-om (oko 30 KB za sat vremena).
- **Room (lokalno):** iste aktivnosti, tačke traga, keš izračunatih rekorda i medalja, oznaka `dirty` za sinhronizaciju.

**Sinhronizacija:**
- Svaka lokalna promena dobija `updated_at` i oznaku `dirty`.
- WorkManager, kada ima mreže:
  1. šalje promenjene aktivnosti (`upsert`) i tragove (Storage);
  2. povlači promene sa servera novije od poslednje sinhronizacije.
- Konflikt rešava novija izmena (last write wins).
- Brisanje je meko (`deleted_at`), da bi se prenelo na druge uređaje. Trag se briše odmah.
- Na novom telefonu prvo stižu aktivnosti bez tragova. Trag se skida kada se otvore detalji, ili u pozadini preko Wi-Fi-ja.

**Bezbednost:**
- RLS je uključen na svim tabelama: `user_id = auth.uid()` za čitanje i pisanje. `anon` nema nikakav pristup.
- Storage politike dozvoljavaju samo folder `<userId>/`.
- Brisanje naloga (kao u AdRate-u) briše tragove iz Storage-a, redove i korisnika.

## 12. Izgled

Predlog izgleda ekrana je u posebnom artifact-u (link u ROADMAP-u, Faza 0).
- Tamna tema je podrazumevana; postoji i svetla.
- Velike brojke (Oswald), mirna pozadina, malo boje.
- Svaki sport ima svoju boju, i ona se koristi svuda (ikonice, mape, grafikoni, medalje):
  - trčanje: zelena `#3BE08A`;
  - bicikl: plava `#3BA7FF`;
  - planinarenje: žuta `#FFB020`.
- Donja navigacija: Početna · Aktivnosti · **Start** (sredina) · Statistika · Medalje. Profil i podešavanja su preko avatara na Početnoj, a pretraga je na ekranu Aktivnosti.

## 13. Jezici

Engleski (`values/`), srpski ćirilica (`values-sr/`) i srpski latinica (`values-b+sr+Latn/`), sa izborom u Podešavanjima.
- Android 13+ koristi sistemski jezik po aplikaciji, a starije verzije umotan `Context` (kao AdRate).
- Pri prvom pokretanju:
  - telefon na `sr` dobija ćirilicu;
  - `sr-Latn`, hrvatski i bosanski dobijaju latinicu;
  - sve ostalo dobija engleski.
- Latinica se piše ručno. Ćirilicu (`values-sr/`) pravi Gradle zadatak `CyrillicStrings` iz `app/build.gradle.kts` pri svakom build-u (latinica → ćirilica, sa listom izuzetaka kao „injekcija“; imena kao Google i skraćenice kao GPS ostaju latinicom). Fajl se ne čuva u git-u, pa ćirilica nikad ne kasni. Test proverava da engleski i latinica imaju iste ključeve i iste `%` oznake.
- Množina preko `plurals` (srpski ima tri oblika). Decimalni zarez u srpskom (5,2 km), tačka u engleskom (5.2 km).

## 14. Privatnost i Play pravila

- **Lokacija:** samo tokom snimanja. Foreground servis tipa `location` traži deklaraciju u Play Console-u (sa video snimkom funkcije).
- **Fitnes:** deklaracija za zdravstvene i fitnes aplikacije u Play Console-u.
- **Data safety:**
  - podaci: precizna lokacija, fitnes aktivnosti, e-mail i ime (Google prijava);
  - ništa se ne deli i ne prodaje, šifrovano je u prenosu, briše se na zahtev.
- **Nalog:** brisanje u aplikaciji i preko web stranice.
- **Deljenje:** početak i kraj rute su po podrazumevanju sakriveni (§9).
- **Backup:** Android backup je isključen, jer su podaci na serveru.

## 15. Van opsega (za sada)

Sat i puls, glasovne informacije, traka bez GPS-a, planovi treninga, vođene aktivnosti, društveni sloj, javni link za deljenje (opcija B), izvoz, Health Connect, offline mape, iOS, web, donacije.

## 16. Rizici i otvorena pitanja

1. Agresivna štednja baterije (Xiaomi, Huawei, Samsung) može da prekine snimanje. Zato postoji uputstvo u aplikaciji i test na više telefona.
2. Format Strava arhive nije javno dokumentovan i može da se promeni. Parser mora da preživi nepoznate kolone, a vreme i ruta se uzimaju iz samih fajlova.
3. OpenFreeMap je besplatan servis bez garancije. Ako prestane da radi, menja se samo adresa stila (`map.styleUrl`).
4. Besplatni Supabase ima oko 500 MB baze i 1 GB fajlova, i pauzira se posle 7 dana bez aktivnosti (proveriti aktuelne limite). Za javnu objavu treba računati na Pro (25 $ mesečno) iz donacija.
5. SHA-1 ključa iz Play App Signing-a mora biti u Google OAuth-u, inače prijava ne radi u verziji sa Play-a.
6. **Otvoreno:** šetnju (Walk) iz Strave preskočiti, uvesti kao planinarenje, ili dodati kao četvrti sport?
7. **Otvoreno:** ime i paket `app.rch`. Provereno 12. 12. 2026: na Play-u nema aplikacije sa paketom `app.rch` niti fitnes aplikacije „RCH“. Pretraga „RCH“ pokazuje aplikacije bolnice Royal Children's Hospital (Melburn), pa se RCH teško nalazi samo po imenu. Konačno potvrditi pri pravljenju aplikacije u Play Console-u.

## 17. Dnevnik odluka

| Datum | Odluka |
|---|---|
| 11. 12. 2026 | Radni naziv **RCH** (Run, Cycle, Hike). Samo Android. Besplatno, donacije kasnije. |
| 11. 12. 2026 | Sportovi: trčanje, bicikl, planinarenje. Samo telefon, bez sata i pulsa. Samo kilometri. |
| 11. 12. 2026 | Kotlin i Compose po šablonu AdRate-a. Supabase umesto Firebase-a: osnovni Firebase servisi se ne gase, ali Supabase već koristimo, a SQL je bolji za statistiku. Mape: MapLibre i OpenFreeMap. |
| 11. 12. 2026 | Individualna aplikacija: pretraga samo sopstvenih aktivnosti, deljenje samo slikom (opcija A). |
| 11. 12. 2026 | Medalje: sve kategorije (rekordi, prvi put, nizovi, ukupno, mesečni izazovi). |
| 11. 12. 2026 | Jezici: engleski, srpski ćirilica, srpski latinica. |
| 12. 12. 2026 | Izgled odobren: tamna tema, 7 ekrana (artifact „RCH: predlog izgleda“). |
| 11. 12. 2026 | Uvoz: NRC → Strava (alatka treće strane) → Strava arhiva → RCH. Bez izvoza u prvoj verziji, jer su podaci na telefonu i na serveru. |
| 12. 12. 2026 | Ćirilica se generiše pri build-u (Gradle zadatak), ne skriptom u `tools/`. Oswald je u aplikaciji kao jedan promenljivi font (OFL licenca ide uz aplikaciju). |
