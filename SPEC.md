# RCH: specifikacija

> Verzija 0.1 · 11. 12. 2026 · usklađeno sa kodom 23. 12. 2026 · status: kod za faze 0–7 napisan (0.1.0), faza 8 (objava na Play-u) u toku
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
2. **Bez društvenog sloja.** Nema javnih profila, pretrage drugih korisnika ni rang lista. Svako vidi samo svoje podatke (Firestore pravila).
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
        │  Firebase Auth · Firestore SDK (sam čuva i šalje izmene napravljene bez interneta)
        ▼
Firebase: Auth (Google) · Cloud Firestore (profil, aktivnosti, GPS tragovi) · pravila pristupa
```

### 4.1 Tehnologije

- AGP 9.5.3, Kotlin 2.4.21, Compose BOM 2026.09.00, Material 3, minSdk 26, targetSdk 37 (kao ostali projekti).
- Ručni DI: `AppContainer` u `RchApp`.
- Navigation Compose 2.10 sa `@Serializable` rutama.
- Room 2.8: lokalna baza i glavni izvor podataka.
- Firebase BoM 35.3 (Auth, Firestore), bez `google-services.json` i Google Services plugina: `FirebaseApp` se pravi iz vrednosti u `local.properties` (§4.3).
- Credential Manager i `googleid` za Google prijavu (isto kao AdRate).
- `play-services-location` (Fused Location) za GPS.
- MapLibre Native Android sa OpenFreeMap stilom (bez API ključa). `MapSnapshotter` pravi mapu za sliku za deljenje.
- WorkManager 2.12 za uvoz.
- FIT, GPX i TCX čitamo sami: FIT sopstvenim čitačem binarnog formata, GPX i TCX SAX parserom (`javax.xml.parsers`), pa isti kod radi i u JVM testovima.
- Grafikoni: sopstveni Compose `Canvas`, bez biblioteke.
- Fontovi: Oswald za brojeve i naslove (ima ćirilicu), sistemski Roboto za tekst.

### 4.2 Struktura

```
firebase/      firestore.rules, indeksi, testovi pravila (Firestore emulator), `npm run deploy`
app/src/main/java/app/rch/
  data/       Room baza i DAO, Firebase (Auth, Firestore), repozitorijumi, sinhronizacija
  tracking/   TrackingService (foreground), izvor lokacije, filtriranje tačaka, auto-pauza, koraci, barometar
  domain/     računanje: distanca, splitovi, uspon, najbolji segmenti, rekordi, medalje, statistika
  importer/   Strava ZIP, GPX, TCX, FIT, mapiranje sportova, duplikati
  share/      pravljenje slike za deljenje
  ui/         navigation, auth, home, record, history (lista, detalji, pretraga), stats, medals, settings, importer, share, common, theme
  util/       formatiranje (tempo, brzina, trajanje), pretraga teksta
app/src/debug/  PreviewActivity i demo podaci (ekrani za snimke za Play), debug App Check
app/src/test/  JVM testovi (računanje, parseri, medalje)
play/          Play listing, pravne stranice, uputstvo za objavu
```

### 4.3 Konfiguracija

Kao u AdRate-u: vrednosti dolaze iz `local.properties` (nije u git-u), a na CI-u iz env promenljivih.

| Ključ u `local.properties` | Env (CI) | Šta |
|---|---|---|
| `firebase.projectId` | `FIREBASE_PROJECT_ID` | ID Firebase projekta |
| `firebase.appId` | `FIREBASE_APP_ID` | App ID Android aplikacije (`1:…:android:…`) |
| `firebase.apiKey` | `FIREBASE_API_KEY` | Web API key projekta (javni, nije tajna) |
| `google.webClientId` | `GOOGLE_WEB_CLIENT_ID` | Web client ID koji Firebase napravi za Google prijavu |
| `map.styleUrl` | `MAP_STYLE_URL` | opciono, podrazumevano OpenFreeMap „liberty“ (svetla) i „dark“ (tamna) |

Build bez Firebase vrednosti ne pada: aplikacija prikazuje ekran „Server nije podešen“.

### 4.4 Prijava

Samo Google nalog: Credential Manager vraća Google ID token, a Firebase Auth (`signInWithCredential`) pravi sesiju. Pri prvoj prijavi aplikacija pravi profil `users/{uid}` sa imenom sa Google naloga.
- Prijava je obavezna pri prvom pokretanju. Posle toga aplikacija radi i bez interneta.
- Pri odjavi se brišu lokalni podaci (posle provere da je sve poslato na server), kao i izveštaj poslednjeg uvoza i njegovo obaveštenje: izveštaj pripada nalogu koji je pokrenuo uvoz, pa ga drugi nalog ne vidi.
- Brisanje naloga: Google još jednom potvrdi nalog (Firebase to traži pre brisanja), aplikacija obriše sve pod `users/{uid}` u Firestore-u, pa Firebase korisnika, pa lokalni keš.
- App Check: release verzija se dokazuje Play Integrity-jem, debug verzija debug tokenom (upisuje se u Firebase konzolu). Firestore i Auth odbijaju zahteve bez njega tek kad se u konzoli uključi „Enforce“ (`play/README.md`, korak 5).
- Ekran za prijavu kaže da se nastavkom prihvataju uslovi korišćenja i politika privatnosti (linkovi). Iste stranice, i licence otvorenog koda, su u Podešavanjima.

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
- **Ponašanje:**
  - Nazad tokom snimanja šalje aplikaciju u pozadinu; snimanje teče dalje.
  - Katanac zaključava dodir (džep); otključava se dugim držanjem.
  - Obaveštenje ima dugme Pauza/Nastavi.
  - Ako je aplikacija ugašena, pri sledećem otvaranju nudi se Nastavi snimanje, Završi i sačuvaj ili Odbaci. Vreme dok je bila ugašena računa se kao pauza.
  - Aktivnosti se čuvaju u Room bazi po korisniku (`rch-<uid>.db`). Brisanje naloga je briše, a odjava takođe, posle provere da je sve poslato na server (§11).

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
  - distanca po danima (nedelja, mesec), mesecima (godina) ili godinama (sve), po sportovima;
  - poređenje sa prethodnim periodom („+12 % u odnosu na novembar“);
  - udeo sportova;
  - kalendar aktivnih dana.
- **Pravila računanja:**
  - Sve se računa na telefonu, iz lokalne baze.
  - Nedelja počinje ponedeljkom. Dan aktivnosti je lokalni datum u vremenskoj zoni u kojoj je snimljena.
  - Vreme je vreme u pokretu za trčanje i bicikl (bez auto-pauze), a aktivno vreme za planinarenje.
  - Tekući period se poredi sa istim brojem dana prethodnog perioda („isti deo prošle nedelje“), završen period sa celim prethodnim.

## 8. Rekordi i medalje

### 8.1 Lični rekordi

Rekord je **najbolji segment unutar bilo koje aktivnosti**, ne samo cela aktivnost. Najbrži 5 km može biti deo trčanja od 12 km.

| Trčanje | Bicikl | Planinarenje |
|---|---|---|
| 1 km, 5 km, 10 km, polumaraton (21,1 km), maraton (42,2 km) | 10 km, 20 km, 40 km, 100 km | najduže planinarenje |
| najduže trčanje | najduža vožnja | najveći uspon |
| najveći uspon | najveći uspon | najviša tačka |

- Računa se kliznim prozorom po kumulativnoj distanci, u linearnom vremenu. Distanca traga se svodi na distancu aktivnosti, pa se 5 km u segmentu slaže sa kilometrima u aktivnosti.
- Vreme segmenta je „vreme trke“: ručne pauze se ne računaju, a stajanje na semaforu se računa. Početak segmenta je interpolisan između tačaka.
- Segment brži od najveće dozvoljene brzine sporta (npr. trčanje brže od rekorda sveta) se odbacuje kao greška GPS-a.
- Segmenti se čuvaju samo na telefonu (tabela `efforts`, sa verzijom algoritma), ne na serveru. Na novom telefonu se ponovo računaju; tragovi koji nisu na telefonu skidaju se u pozadini, samo preko Wi-Fi-ja.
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
- Posle aktivnosti koja otključa medalju prikazuje se kratka animacija. Prikazuju se samo medalje osvojene u poslednja 3 dana, najviše 6 odjednom, da uvoz cele istorije ne otvori stotine prozora. Prvo računanje na novom telefonu samo pamti postojeće medalje.
- Mesečni izazovi su isti svakog meseca: 50 km trčanja, 200 km biciklom, 3 planinarenja, aktivan 12 dana. Ukupan broj medalja raste za 4 svakog meseca od prve aktivnosti.
- Nizovi dana i nedelja važe za bilo koji sport. Tekući niz se ne prekida dok današnji dan (ili ova nedelja) nije prošao.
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
- **Privatnost:** ruta se ne crta bliže od 200 m (po podrazumevanju) početku i kraju, ni kad kasnije prođe pored njih, da se ne vidi kuća. Linija se ne produžava do ivice kruga, jer bi krajevi na istom krugu odali njegov centar. Mapa se kadrira samo na vidljivi deo rute. Ako je cela ruta u zoni, slika ima samo brojke. Zona se menja u podešavanjima (isključeno, 200 m, 500 m, 1 km).
- **Mapa:** snimak OpenFreeMap tamnog stila (`MapSnapshotter`) sa navodom „OpenFreeMap © OpenMapTiles © OpenStreetMap“. Bez interneta ruta se crta bez mape.
- **Čuvanje:** pored deljenja, slika se može sačuvati u Slike/RCH (Android 10 i noviji, bez dozvole za skladište).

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
- **Izveštaj na kraju:** „Uvezeno 412 · duplikati 38 · preskočeno 9 (plivanje 6, teretana 3)“, i „bez mape N“ kad ih ima.
- **Kako radi:**
  - ZIP se čita dva puta: prvo samo `activities.csv` (može da bude bilo gde u arhivi), pa fajlovi koje CSV navodi;
  - kolone se traže po imenu. Strava neke ponavlja: od dve „Distance“ druga je u metrima, a jedina je u kilometrima;
  - tačke iz fajla prolaze kroz isti `RecordingEngine` kao snimanje, pa se distanca, vreme u pokretu, uspon i splitovi računaju isto. Segment u fajlu je ručna pauza, a praznina od 10 s ili više uz brzinu ispod praga kretanja je stajanje;
  - distanca i vreme u pokretu iz CSV-a imaju prednost nad izmerenim iz tačaka, da se brojevi poklapaju sa onim što je korisnik video u Stravi (retke ili šumne tačke posle izravnavanja daju kraću distancu, kod NRC trčanja i do 18 %). Uzimaju se samo ako su između polovine i dvostrukog izmerenog, a vreme u pokretu najviše do ukupnog vremena. Splitovi se razvuku na tu distancu i vreme; grafikoni i najbolji rezultati već skaliraju tačke na distancu aktivnosti;
  - duplikat se proverava dva puta: po podacima iz CSV-a, pa po početku i distanci iz samog fajla. Aktivnosti uvezene u istom uvozu se računaju, pa ista vožnja sa sata i telefona ulazi jednom;
  - pre uvoza se povuče ono što je na serveru, da se vide i aktivnosti sa drugog telefona;
  - čuva se u grupama od 25, a šalje na server na kraju. Otkazan uvoz zadržava ono što je već sačuvano;
  - ono što prelazi granice servera (10 dana, 2000 km, 1000 splitova) se skraćuje, da bi aktivnost mogla da se pošalje;
  - FIT fajl zna lokalno vreme, pa daje vremensku zonu; za GPX i TCX ostaje zona telefona.

### 10.2 Pojedinačni fajlovi

GPX, TCX i FIT (i `.gz`):
- iz menija „Uvezi fajl“;
- preko „Otvori pomoću“ ili „Podeli“ u RCH iz drugih aplikacija (intent filter).

Sport se uzima iz fajla, a ako ga nema, aplikacija pita.

- Fajl se kopira u keš aplikacije čim stigne (dok RCH sme da ga čita) i odmah pročita, da bi se znao sport. Ono što nije GPX, TCX ili FIT se navodi kao nečitljivo i ne uvozi se.
- Intent filter prima i `application/octet-stream` i XML tipove, jer FIT i GPX iz drugih aplikacija retko stižu sa svojim tipom.

### 10.3 Nike Run Club

Direktnog uvoza nema (NRC nema javni API ni izvoz fajlova). Put: NRC → Strava (alatka treće strane) → Strava arhiva → RCH.

Drugi put, isproban 19.12.2026: posle prijave na nike.com (u običnom browseru) Nike-ov nezvanični API daje sva trčanja sa tačkama (`/plus/v3/activities/before_id/v3/*`, pa `/sport/v3/me/activity/{id}?metrics=ALL`). Skripta van aplikacije od toga pravi ZIP u obliku Strava arhive (`activities.csv` sa NRC distancom, vremenom i kalorijama, plus GPX po trčanju; ručne pauze su segmenti), koji RCH uvozi kao Strava arhivu. U aplikaciju to ne ulazi: API nije javan i menja se.

### 10.4 Izvoz

Nije u prvoj verziji, jer su podaci i na telefonu i na serveru. Kasnije: GPX jedne aktivnosti.

## 11. Model podataka, sinhronizacija i bezbednost

Cloud Firestore; sve čita i piše samo vlasnik.

| Putanja | Sadržaj |
|---|---|
| `users/{uid}` | ime, težina (opciono, za kalorije), privatna zona, `createdAt`, `updatedAt` |
| `users/{uid}/activities/{id}` | `id` (UUID sa telefona), sport, početak i vremenska zona, ukupno vreme i vreme u pokretu, distanca, uspon i spust, najmanja i najveća visina, prosečna i najveća brzina, koraci, kalorije, naslov (do 80 znakova), beleška (do 1000), mesto (do 120; `null` dok se ne potraži, prazno ako ga nema), pojednostavljena ruta (encoded polyline, do 1500 tačaka), splitovi (niz), izvor (`recorded`, `strava`, `file`), `sourceId`, `editedAt` (vreme izmene na telefonu), `updatedAt` (vreme servera), `deletedAt` |
| `users/{uid}/tracks/{id}_{deo}` | pun trag u kompaktnom binarnom formatu sa gzip-om (oko 30 KB za sat vremena), polje `data` tipa `Bytes`, plus `activityId`, `part`, `parts` i `format`. Dokument može da ima najviše 1 MB, pa se trag deli na delove od 900 KB, najviše 20. |

- **Tragovi nisu u Cloud Storage-u**, jer on od februara 2026. traži plaćeni Blaze plan. U Firestore-u ceo RCH ostaje na besplatnom Spark planu.
- **Room (lokalno):** iste aktivnosti, tačke traga, keš izračunatih rekorda i medalja, oznaka `dirty` za sinhronizaciju.

**Sinhronizacija:**
- Svaka lokalna promena ide u Room (sa oznakom `dirty`) i odmah u Firestore. Firestore je čuva na telefonu i šalje kada ima mreže, i posle restarta telefona. Kad server potvrdi, oznaka se skida.
- Povlačenje: pri pokretanju, posle prijave i na povlačenje liste nadole. Prvo se šalje sve što čeka, pa stižu aktivnosti čiji je serverski `updatedAt` noviji od poslednjeg viđenog (čuva se tačno, u nanosekundama).
- Konflikt rešava novija izmena po `editedAt` (last write wins): neposlata izmena na telefonu ostaje ako je novija od one sa servera.
- Brisanje je meko (`deletedAt`), da bi se prenelo na druge uređaje. Trag se briše odmah.
- Room je izvor za ekrane i statistiku; Firestore-ov keš na telefonu služi samo za slanje i profil.
- Pri odjavi se šalje sve što čeka i proverava da li je stiglo (Firestore `waitForPendingWrites`, do 5 s). Ako nije, aplikacija kaže koliko aktivnosti nije na serveru i nudi „Ipak se odjavi“. Odjava briše lokalnu bazu tog naloga (§4.4).
- Na novom telefonu prvo stižu aktivnosti bez tragova. Trag se skida kada se otvore detalji i ostaje na telefonu. Preuzimanje u pozadini preko Wi-Fi-ja je za kasnije.

**Bezbednost:**
- Pravila u `firebase/firestore.rules`: svako čita i piše samo pod `users/{svoj uid}`, a sve ostalo je zabranjeno. Pravila proveravaju i polja i granice (težina 20–300 kg, privatna zona), a vremena dolaze sa servera.
- Testovi pravila (`firebase/tests/`) rade na lokalnom Firestore emulatoru.
- Brisanje naloga briše sve pod `users/{uid}`, pa korisnika (§4.4).
- App Check (§4.4), da tuđe aplikacije ne troše kvote projekta.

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

- **Lokacija:** samo tokom snimanja. Foreground servis tipa `location` traži deklaraciju u Play Console-u (sa video snimkom funkcije). Precizna lokacija (`ACCESS_FINE_LOCATION`) traži i posebnu deklaraciju (od decembra 2026, obavezna od 27. 1. 2027): slučaj „Live tracking“, jer snimanje treba GPS stalno, a dugme za lokaciju daje samo jedno očitavanje.
- **Fitnes:** deklaracija za zdravstvene aplikacije u Play Console-u (Activity and fitness).
- **Data safety:**
  - podaci: precizna lokacija, fitnes aktivnosti, e-mail i ime (Google prijava);
  - ništa se ne deli i ne prodaje, šifrovano je u prenosu, briše se na zahtev.
- **Nalog:** brisanje u aplikaciji i preko web stranice.
- **Pravne stranice:** `play/site/` (politika privatnosti, uslovi korišćenja, brisanje naloga, na engleskom i srpskom), na GitHub Pages: `https://ruperstilcki.github.io/rch-android/play/site/`. Aplikacija ih otvara sa `legal.baseUrl` (podrazumevano ta adresa).
- **Starost:** RCH nije za mlađe od 16 godina (politika privatnosti, Target audience u Play Console-u).
- **Uvoz:** foreground servis tipa `dataSync` (WorkManager) takođe traži deklaraciju sa video snimkom.
- **Deljenje:** početak i kraj rute su po podrazumevanju sakriveni (§9).
- **Backup:** Android backup je isključen, jer su podaci na serveru.

## 15. Van opsega (za sada)

Sat i puls, glasovne informacije, traka bez GPS-a, planovi treninga, vođene aktivnosti, društveni sloj, javni link za deljenje (opcija B), izvoz, Health Connect, offline mape, iOS, web, donacije.

## 16. Rizici i otvorena pitanja

1. Agresivna štednja baterije (Xiaomi, Huawei, Samsung) može da prekine snimanje. Zato postoji uputstvo u aplikaciji i test na više telefona.
2. Format Strava arhive nije javno dokumentovan i može da se promeni. Parser mora da preživi nepoznate kolone, a vreme i ruta se uzimaju iz samih fajlova.
3. OpenFreeMap je besplatan servis bez garancije. Ako prestane da radi, menja se samo adresa stila (`map.styleUrl`).
4. Besplatni Firebase (Spark) daje za ceo projekat 1 GB u Firestore-u, 50.000 čitanja i 20.000 upisa dnevno. Kada se kvota potroši, Firestore odbija zahteve do resetovanja, a aplikacija i dalje radi na telefonu. Pratiti potrošnju; za veći broj korisnika preći na Blaze (plaćanje po potrošnji) iz donacija.
5. SHA-1 ključeva iz Play App Signing-a mora biti u Firebase-u (Android aplikacija `app.rch`), inače prijava ne radi u verziji sa Play-a.
6. **Otvoreno:** šetnju (Walk) iz Strave preskočiti, uvesti kao planinarenje, ili dodati kao četvrti sport?
7. **Otvoreno:** ime i paket `app.rch`. Provereno 12. 12. 2026: na Play-u nema aplikacije sa paketom `app.rch` niti fitnes aplikacije „RCH“. Pretraga „RCH“ pokazuje aplikacije bolnice Royal Children's Hospital (Melburn), pa se RCH teško nalazi samo po imenu. Konačno potvrditi pri pravljenju aplikacije u Play Console-u.

## 17. Dnevnik odluka

| Datum | Odluka |
|---|---|
| 11. 12. 2026 | Radni naziv **RCH** (Run, Cycle, Hike). Samo Android. Besplatno, donacije kasnije. |
| 11. 12. 2026 | Sportovi: trčanje, bicikl, planinarenje. Samo telefon, bez sata i pulsa. Samo kilometri. |
| 11. 12. 2026 | Kotlin i Compose po šablonu AdRate-a. Supabase umesto Firebase-a: osnovni Firebase servisi se ne gase, ali Supabase već koristimo, a SQL je bolji za statistiku. Mape: MapLibre i OpenFreeMap. (Server je 12. 12. promenjen na Firebase, vidi dole.) |
| 11. 12. 2026 | Individualna aplikacija: pretraga samo sopstvenih aktivnosti, deljenje samo slikom (opcija A). |
| 11. 12. 2026 | Medalje: sve kategorije (rekordi, prvi put, nizovi, ukupno, mesečni izazovi). |
| 11. 12. 2026 | Jezici: engleski, srpski ćirilica, srpski latinica. |
| 12. 12. 2026 | Izgled odobren: tamna tema, 7 ekrana (artifact „RCH: predlog izgleda“). |
| 11. 12. 2026 | Uvoz: NRC → Strava (alatka treće strane) → Strava arhiva → RCH. Bez izvoza u prvoj verziji, jer su podaci na telefonu i na serveru. |
| 12. 12. 2026 | Server: **Firebase** (Auth i Firestore) umesto Supabase-a. Besplatni Supabase dozvoljava dva aktivna projekta po nalogu, a oba su zauzeta. RCH-u SQL ne treba, jer statistiku računa telefon. Firestore sam čuva i šalje izmene napravljene bez interneta, i ne pauzira se zbog neaktivnosti. GPS tragovi su u Firestore dokumentima, jer Cloud Storage traži Blaze plan. |
| 12. 12. 2026 | Ćirilica se generiše pri build-u (Gradle zadatak), ne skriptom u `tools/`. Oswald je u aplikaciji kao jedan promenljivi font (OFL licenca ide uz aplikaciju). |
| 16. 12. 2026 | Snimanje (Faza 2): proračun u čistom Kotlinu (`RecordingEngine`) sa JVM testovima; servis samo drži obaveštenje i wake lock. Mapa: OpenFreeMap `liberty` i `dark`. Ćirilične jedinice: км/ч, ккал. |
| 17. 12. 2026 | Uvoz (Faza 4): sopstveni FIT čitač umesto Garmin FIT SDK-a (bez nove zavisnosti; čita samo poruke record, event, session, sport i activity). Uvezene tačke idu kroz `RecordingEngine`, sa istim ublažavanjem kao snimanje (izmereno na šumnim tragovima telefona i retkim tragovima sata). Pravi fajlovi korisnika se ne stavljaju u javni repo: testovi koriste sintetičke fajlove, a pravi idu u `private-tracks/` (git ga ignoriše). |
| 18. 12. 2026 | Objava (Faza 8): isti put kao ostali projekti (GitHub Pages za pravne stranice, workflow koji svaki push na `main` šalje na zatvoreno testiranje, `versionCode` = broj commit-a). App Check sa Play Integrity-jem je u kodu od početka, a „Enforce“ se uključuje posle testiranja. Snimci ekrana za prodavnicu su iz debug ekrana sa izmišljenim podacima, da se ne vide prave rute. |
| 18. 12. 2026 | Deljenje (Faza 7): slika se crta android.graphics Canvas-om (radi van glavne niti, bez prozora), po dizajnu „Share“. Mapa je snimak MapLibre `MapSnapshotter`-a sa rutom kao slojem mape. Privatna zona briše tačke u krugu oko početka i kraja, bez interpolacije do ivice kruga. |
| 18. 12. 2026 | Statistika i medalje (Faze 5 i 6): sve se računa na telefonu. Najbolji segmenti se čuvaju samo lokalno (tabela `efforts`), jer bi novo polje u Firestore-u tražilo izmenu i objavu pravila, a segmenti se mogu ponovo izračunati iz traga. Vreme segmenta je „vreme trke“ (bez ručnih pauza, sa stajanjem). Tragovi za segmente na novom telefonu skidaju se samo preko Wi-Fi-ja. |
| 16. 12. 2026 | Sinhronizacija (Faza 3): aktivnost ima dva vremena, `editedAt` sa telefona za rešavanje konflikta i `updatedAt` sa servera za povlačenje, pa netačan sat telefona ne preskače izmene. Trag je u delovima `tracks/{id}_{deo}`. Mini mape u listi se crtaju bez pločica, iz rute. Pretraga ne razlikuje ćirilicu, latinicu ni kvačice. Odjava briše lokalnu bazu. |
