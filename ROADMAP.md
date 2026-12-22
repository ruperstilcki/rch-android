# RCH: roadmap

> Šta i kako je opisano u [SPEC.md](SPEC.md). Ovde stoji **redosled**.
> Faze idu redom, a svaka se završava aplikacijom koja radi.
> **Trenutno:** Faze 5 (statistika) i 6 (rekordi i medalje) su napisane i proverene na emulatoru sa demo podacima; Faza 7 (deljenje slikom) je napisana i proverena na emulatoru; Faza 8 (objava) je pripremljena koliko može bez tebe: tekstovi i slike za prodavnicu, pravne stranice, App Check, workflow za Play i uputstvo `play/README.md` sa tvojim koracima. Za kraj faza 4, 5 i 6 treba tvoja Strava arhiva (uvoz, pa provera brojki i medalja). Iz Faze 2 ostaje test napolju (tabela u Fazi 2).
> **Stanje 23. 12. 2026 (usklađeno sa kodom i GitHub-om):** GitHub Pages radi, upload ključ postoji, CI ima tajne za potpis i Firebase, `PLAY_TRACK=alpha` i `PLAY_RELEASE_STATUS=draft`; fali `PLAY_SERVICE_ACCOUNT_JSON`, pa CI pravi AAB, ali ga ne šalje na Play. Play API (23. 12.): na Closed testing – Alpha je ručno izdanje 12 (0.1.0) sa statusom „completed“. Koraci u Play Console-u, Firebase-u i Google Cloud-u se ne vide iz koda: stavke ispod sa „proveriti“ treba potvrditi.

| Faza | Cilj | Status |
|---|---|---|
| 0 | Osnova projekta | ✅ 12. 12. 2026 |
| 1 | Nalog i prijava | ✅ 16. 12. 2026 |
| 2 | Snimanje aktivnosti | 🔄 napisano, čeka test napolju |
| 3 | Aktivnosti, detalji, pretraga i sinhronizacija | ✅ 16. 12. 2026 |
| 4 | Uvoz (Strava arhiva, GPX/TCX/FIT) | 🔄 napisano, čeka proveru sa celom istorijom |
| 5 | Statistika | 🔄 napisano, čeka tvoju istoriju |
| 6 | Rekordi i medalje | 🔄 napisano, čeka tvoju istoriju |
| 7 | Deljenje slikom | 🔄 napisano, čeka test na telefonu |
| 8 | Objava | 🔄 u toku (`play/README.md`) |

---

## Faza 0: Osnova projekta

- [x] SPEC.md i ROADMAP.md
- [x] Predlog izgleda ekrana: [RCH: predlog izgleda](https://claude.ai/artifact/KkBDqZtBMbsTMWzRg1PEvC) (7 ekrana, tamna tema)
- [x] Izgled odobren (12. 12. 2026)
- [x] Git repozitorijum (`main`), Gradle kostur iz AdRate-a, verzija iz `gradle.properties` (`appVersion`)
- [x] Prvi commit
- [x] `RchApp`, `AppContainer`, `AppLocale`, tema (tamna i svetla), boje sportova, ikonica
- [x] Oswald (promenljivi font, 172 KB, licenca u `assets/licenses/`)
- [x] Stringovi: engleski i srpski latinica, ćirilica generisana pri build-u i test istih ključeva
- [x] Folder za server (prvo `supabase/`; u Fazi 1 zamenjen sa `firebase/`)
- [x] Release build sa R8 prolazi (APK oko 1,2 MB)

**Gotovo kad:** prazna aplikacija sa donjom navigacijom se pokreće na telefonu u sva tri jezika.

## Faza 1: Nalog i prijava

- [x] Prelazak sa Supabase-a na Firebase (12. 12. 2026, SPEC §17)
- [x] Firestore pravila: `users/{uid}` samo za vlasnika, provera polja; testovi u `firebase/tests/`
- [x] Testovi pravila na Firestore emulatoru prolaze (`npm test` u `firebase/`, 16 testova)
- [x] Google prijava (Credential Manager + Firebase Auth), odjava, ekran „Server nije podešen“
- [x] Podešavanja: jezik, težina (opciono), privatna zona za deljenje, odjava, brisanje naloga
- [x] Firebase projekat „Run Cycle Hike“ (`run-cycle-hike`, Spark), Firestore (europe-west3), Google prijava, Android aplikacija `app.rch` sa debug SHA-1 (16. 12. 2026)
- [x] `local.properties` na ovom računaru ima sve četiri Firebase vrednosti
- [x] Firestore pravila objavljena (`npm run deploy -- --project run-cycle-hike` u `firebase/`)
- [x] Test na telefonu (Xiaomi, Android 16), 16. 12. 2026:
  - debug: prijava, težina (5 odbijeno, 72,5 sačuvano), privatna zona, odjava (lokalna kopija obrisana), ponovna prijava vraća podešavanja sa servera, brisanje naloga (posle potvrde Google naloga nestaju profil i korisnik);
  - release (R8), privremeno potpisan debug ključem: prijava i upis u bazu rade.
  Prava release provera sa upload ključem je u Fazi 8.

**Gotovo kad:** prijava, odjava i brisanje naloga rade na telefonu (debug i release).

## Faza 2: Snimanje aktivnosti

- [x] Dozvole (lokacija, obaveštenja, fizička aktivnost) sa objašnjenjem pre sistemskog prozora
- [x] `TrackingService` (foreground, tip `location`), obaveštenje sa vremenom, distancom i dugmetom za pauzu
- [x] Filtriranje tačaka, auto-pauza po sportu, vreme u pokretu, koraci i kadenca, barometar
- [x] Upis u Room na svakih 10 s (baza po korisniku, `rch-<uid>.db`) i oporavak posle gašenja aplikacije
- [x] Ekrani: izbor sporta i GPS status, snimanje (velike brojke, mapa, pauza, dugo držanje za kraj, zaključavanje dodira), sažetak i čuvanje
- [x] Uputstvo za štednju baterije (Xiaomi, Samsung, Huawei), jednom posle prve aktivnosti i u podešavanjima
- [x] JVM testovi: distanca, krivine, splitovi, uspon sa pragom, auto-pauza, skokovi, ponovno računanje, tačke bez brzine (36 testova; tragovi su simulirani sa GPS šumom, snimljeni se dodaju posle ručnog testa)
- [ ] Ručni test na telefonu

**Ručni test:**

| Slučaj | Očekivano |
|---|---|
| Trčanje 5 km, ekran zaključan celo vreme | distanca ±2 % od poznate rute, mapa bez skokova |
| Stajanje na semaforu 30 s | auto-pauza i nastavak; vreme u pokretu bez tih 30 s |
| Dolazni poziv usred aktivnosti | snimanje ne staje |
| `adb shell am kill app.rch` usred aktivnosti | posle pokretanja ponuda da se nastavi ili sačuva |
| Vožnja bicikla 20 km | brzina u km/h, splitovi na 5 km |
| Planinarenje sa usponom | uspon blizak stvarnom (barometar), najviša tačka tačna |
| Avionski režim celo vreme | snimanje radi; sinhronizacija kad se vrati mreža |

**Gotovo kad:** sve tri vrste aktivnosti se snimaju pouzdano sa zaključanim ekranom.

## Faza 3: Aktivnosti, detalji, pretraga i sinhronizacija

- [x] Firestore: `users/{uid}/activities` i `tracks`, pravila i testovi, brisanje uz nalog
- [x] Sinhronizacija: upis u Room i Firestore, povlačenje novih pri pokretanju, meko brisanje, trag na zahtev
- [x] Upozorenje pri odjavi ako nešto nije poslato na server
- [x] Lista po mesecima sa zbirovima i mini mapama
- [x] Detalji: mapa, brojke, splitovi, grafikoni visine i tempa ili brzine, izmena i brisanje
- [x] Naziv mesta početka (Geocoder u pozadini)
- [x] Pretraga i filteri: tekst, sport, period, distanca
- [x] Objaviti nova pravila na `run-cycle-hike`
- [x] Provera na telefonu: migracija baze, slanje, reinstalacija i povratak aktivnosti
- Za kasnije: preuzimanje tragova u pozadini preko Wi-Fi-ja (sada se trag skida kad se otvore detalji). Rekordi u detaljima dolaze u Fazi 6, deljenje u Fazi 7.

**Gotovo kad:** posle reinstalacije i nove prijave sve aktivnosti se vrate sa servera.

## Faza 4: Uvoz

- [x] Parseri: GPX, TCX, FIT (sopstveni čitač, bez Garmin FIT SDK-a), `.gz`
- [x] Strava ZIP: `activities.csv`, mapiranje sportova, aktivnosti bez fajla, duplikati, izveštaj
- [x] Uvoz u WorkManager poslu sa napretkom u obaveštenju
- [x] „Otvori pomoću“ i „Podeli“ u RCH za pojedinačne fajlove
- [x] Ekran „Uvoz“: ikonica na listi aktivnosti, dugme na praznoj listi i red u podešavanjima
- [x] JVM testovi na sintetičkim fajlovima (GPX, TCX, FIT, ZIP u stilu Strave). Pravi fajlovi idu u `private-tracks/`, koji git ignoriše (repo je javan); `PrivateFilesTest` ih tada čita i proverava ponovni uvoz.
- [x] Provera na telefonu bez upisa: ekran, ZIP koji nije Strava arhiva, izbor više fajlova (sport, nečitljiv fajl, pitanje za sport), „Otvori pomoću“ iz aplikacije Files
- [ ] **Ti:** prebaciti sve iz NRC-a u Stravu, pa zatražiti Strava arhivu
  - 19. 12. 2026 isproban drugi put za NRC: Nike-ov nezvanični API → ZIP u obliku Strava arhive (SPEC §10.3). Proveriti da li je cela istorija time uvezena i da li Strava arhiva još treba.
- [ ] Provera na telefonu sa tvojom arhivom: ceo uvoz, obaveštenje sa napretkom, ponovni uvoz bez duplikata

**Gotovo kad:** tvoja cela Strava arhiva je uvezena, a ponovni uvoz ne pravi nijedan duplikat.

## Faza 5: Statistika

- [x] Periodi (nedelja, mesec, godina, sve) i filter po sportu, strelice za prethodni i sledeći period
- [x] Zbirovi, poređenje sa istim delom prethodnog perioda („▲ 12 % u odnosu na isti period prošlog meseca“)
- [x] Grafikoni: distanca po danima, mesecima ili godinama (po sportovima, dodir pokazuje vrednost), udeo sportova, aktivni dani (nedelja, kalendar meseca, mapa godine)
- [x] Početna: ova nedelja, poslednja aktivnost sa mini mapom, izazov meseca, sledeća medalja
- [x] JVM testovi: granice nedelje i meseca, vremenske zone, poređenje, filter po sportu (8 testova)
- [x] Provera na emulatoru sa demo podacima: debug ekran `PreviewActivity` (samo u debug build-u) prikazuje Početnu, Statistiku i Medalje sa izmišljenom istorijom od oko 20 meseci, bez prijave. Pokretanje: `adb shell am start -S -n app.rch/.debug.PreviewActivity --es screen stats` (`home`, `stats`, `medals`, `celebrate`; opciono `--es period YEAR`, `--es light true`, `--es sport run`). Isti ekran služi za snimke za Play.
- [ ] Provera sa tvojom uvezenom istorijom

**Gotovo kad:** brojke za tvoju uvezenu istoriju se slažu sa Stravom (±1 %).

## Faza 6: Rekordi i medalje

- [x] Najbolji segmenti (klizni prozor) i lični rekordi po sportu, sa istorijom obaranja
- [x] Segmenti se računaju u pozadini i čuvaju samo na telefonu (tabela `efforts`); tragovi koji nisu na telefonu skidaju se samo preko Wi-Fi-ja
- [x] Medalje: rekordi, prvi put, nizovi, ukupno, mesečni izazovi
- [x] Ekran medalja: filteri, otključane i zaključane sa napretkom, detalji u donjem panelu
- [x] Animacija otključavanja (samo za medalje iz poslednja 3 dana, ne posle uvoza cele istorije)
- [x] JVM testovi: segmenti (7), rekordi, nizovi preko granice meseca i godine, vremenske zone (10)
- [x] Provera na emulatoru sa demo podacima
- [ ] Provera sa tvojom uvezenom istorijom i posle prve snimljene aktivnosti

**Gotovo kad:** posle uvoza istorije medalje i rekordi imaju prave datume.

## Faza 7: Deljenje slikom

- [x] Šabloni: mapa + brojke, samo ruta (providna, kao nalepnica), samo brojke, statistika perioda, medalja ili rekord
- [x] Formati 1080 × 1920 (priča) i 1080 × 1080 (objava); mapa iz `MapSnapshotter`-a (OpenFreeMap, tamni stil, sa navodom izvora), bez interneta ruta bez mape
- [x] Privatna zona iz podešavanja (podrazumevano 200 m oko početka i kraja, i gde god ruta prođe kroz njih)
- [x] Android meni za deljenje preko `FileProvider`-a, i „Sačuvaj“ u Slike/RCH (Android 10+, bez dozvole)
- [x] Ulazi: dugme „Podeli“ na detaljima aktivnosti, u Statistici, na medalji i u prozoru nove medalje
- [x] JVM testovi: privatna zona (5), ruta ekrana za deljenje (2)
- [x] Provera na emulatoru: svi šabloni i formati, mapa sa interneta, čuvanje u galeriju, sistemski meni za deljenje (debug: `--es screen share --es of activity|stats|medal`)
- [ ] Provera na telefonu: slanje na WhatsApp i Instagram story

**Gotovo kad:** slika se šalje na WhatsApp i Instagram story i izgleda dobro na oba.

## Faza 8: Objava

- [x] Play listing (EN i SR): tekstovi, ikonica, baner (`play/graphics/StoreArt.java`), 6 snimaka ekrana po jeziku
- [x] Pravne stranice: privatnost, uslovi, brisanje naloga (`play/site/`, EN i SR); linkovi na ekranu za prijavu i u Podešavanjima, uz licence otvorenog koda
- [x] GitHub Pages za `main` (README korak 2)
- [x] Upload ključ i `keystore.properties` (README korak 1)
- [ ] Data safety, deklaracije za foreground servise `location` i `dataSync` (video), deklaracija za zdravstvene aplikacije (odgovori su u README koraku 4) — proveriti u Play Console-u
- [x] App Check u aplikaciji (Play Integrity, debug token u debug verziji)
- [ ] Firebase: SHA-1/SHA-256 upload ključa i Play potpisa za `app.rch`, registracija Play Integrity-ja, pa „Enforce“ posle testiranja
  - Po `play/README.md` (korak 3.1) SHA upload ključa je dodat 19. 12. 2026; nije provereno. Play ključevi i Play Integrity: proveriti. „Enforce“ tek posle testiranja.
- [ ] Firebase: e-adresa za podršku (vidi se na Google ekranu za prijavu) prebaciti sa ličnog Gmail-a na ruperstilcki90@gmail.com: dodati taj nalog kao vlasnika projekta, pa ga izabrati u Project settings → Support email — proveriti
- [ ] Google Cloud: „Android key (auto created by Firebase)“ ograničiti na Android aplikaciju `app.rch` sa SHA-1 svih ključeva — proveriti
- [x] CI: `.github/workflows/play.yml`, svaki push na `main` šalje build na zatvoreno testiranje (kao ostali projekti)
- [ ] CI tajne i Play service account (README korak 6)
  - Tajne za potpis i Firebase, `PLAY_TRACK=alpha` i `PLAY_RELEASE_STATUS=draft` postavljeni 18. 12. 2026. Fali `PLAY_SERVICE_ACCOUNT_JSON`.
- [x] Prvo izdanje ručno na Closed testing – Alpha i slanje na Google-ov pregled (izdanje 12 (0.1.0), status „completed“ po Play API-ju 23. 12. 2026)
- [ ] Zatvoreno testiranje (ako Play nalog to traži: 12 testera tokom 14 dana), pa produkcija

## Kasnije (TODO)

- Javni link za deljenje sa web stranicom (opcija B)
- Izvoz GPX jedne aktivnosti i cele istorije
- Health Connect (uvoz i izvoz)
- Offline mape za planinarenje
- Godišnji pregled („tvoja 2027.“)
- Donacije
- Šetnja kao četvrti sport (ako tako odlučimo, SPEC §16)
