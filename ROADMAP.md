# RCH: roadmap

> Šta i kako je opisano u [SPEC.md](SPEC.md). Ovde stoji **redosled**.
> Faze idu redom, a svaka se završava aplikacijom koja radi.
> **Trenutno:** kod za Fazu 1 je gotov, na Firebase-u. Čeka se Firebase projekat ([SETUP.md](SETUP.md)), pa test prijave na telefonu.

| Faza | Cilj | Status |
|---|---|---|
| 0 | Osnova projekta | ✅ 12. 12. 2026 |
| 1 | Nalog i prijava | 🔄 kod gotov; čeka Firebase podešavanje |
| 2 | Snimanje aktivnosti | ⏳ |
| 3 | Aktivnosti, detalji, pretraga i sinhronizacija | ⏳ |
| 4 | Uvoz (Strava arhiva, GPX/TCX/FIT) | ⏳ |
| 5 | Statistika | ⏳ |
| 6 | Rekordi i medalje | ⏳ |
| 7 | Deljenje slikom | ⏳ |
| 8 | Objava | ⏳ |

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
- [ ] **Ti:** Firebase projekat, Firestore baza (Frankfurt), Google prijava, Android aplikacija sa debug SHA-1 ([SETUP.md](SETUP.md) §1–3)
- [ ] **Ti:** u `local.properties` upisati `firebase.projectId`, `firebase.appId`, `firebase.apiKey`, `google.webClientId` (SETUP.md §4)
- [ ] Objaviti Firestore pravila (`npm run deploy` u `firebase/`, SETUP.md §5)
- [ ] Test na telefonu: prijava, težina, privatna zona, odjava, brisanje naloga

**Gotovo kad:** prijava, odjava i brisanje naloga rade na telefonu (debug i release).

## Faza 2: Snimanje aktivnosti

- [ ] Dozvole (lokacija, obaveštenja, fizička aktivnost) sa objašnjenjem pre sistemskog prozora
- [ ] `TrackingService` (foreground, tip `location`), obaveštenje sa vremenom i distancom
- [ ] Filtriranje tačaka, auto-pauza po sportu, vreme u pokretu, koraci i kadenca, barometar
- [ ] Upis u Room na svakih 10 s i oporavak posle gašenja aplikacije
- [ ] Ekrani: izbor sporta i GPS status, snimanje (velike brojke, mapa, pauza, dugo držanje za kraj), sažetak i čuvanje
- [ ] Uputstvo za štednju baterije (Xiaomi, Samsung, Huawei)
- [ ] JVM testovi: distanca, splitovi, uspon sa pragom, auto-pauza (snimljeni tragovi kao test podaci)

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

- [ ] Firestore: `users/{uid}/activities` i `tracks`, pravila i testovi, brisanje uz nalog
- [ ] Sinhronizacija: upis u Room i Firestore, povlačenje novih pri pokretanju, meko brisanje, trag na zahtev
- [ ] Upozorenje pri odjavi ako nešto nije poslato na server
- [ ] Lista po mesecima sa zbirovima i mini mapama
- [ ] Detalji: mapa, brojke, splitovi, grafikoni visine i tempa ili brzine, izmena i brisanje
- [ ] Naziv mesta početka (Geocoder u pozadini)
- [ ] Pretraga i filteri: tekst, sport, period, distanca

**Gotovo kad:** posle reinstalacije i nove prijave sve aktivnosti se vrate sa servera.

## Faza 4: Uvoz

- [ ] Parseri: GPX, TCX, FIT (Garmin FIT SDK), `.gz`
- [ ] Strava ZIP: `activities.csv`, mapiranje sportova, aktivnosti bez fajla, duplikati, izveštaj
- [ ] Uvoz u WorkManager poslu sa napretkom u obaveštenju
- [ ] „Otvori pomoću“ i „Podeli“ u RCH za pojedinačne fajlove
- [ ] JVM testovi parsera na pravim fajlovima
- [ ] **Ti:** prebaciti sve iz NRC-a u Stravu, pa zatražiti Strava arhivu

**Gotovo kad:** tvoja cela Strava arhiva je uvezena, a ponovni uvoz ne pravi nijedan duplikat.

## Faza 5: Statistika

- [ ] Periodi (nedelja, mesec, godina, sve) i filter po sportu
- [ ] Zbirovi, poređenje sa prethodnim periodom
- [ ] Grafikoni: distanca po periodima, udeo sportova, kalendar aktivnih dana

**Gotovo kad:** brojke za tvoju uvezenu istoriju se slažu sa Stravom (±1 %).

## Faza 6: Rekordi i medalje

- [ ] Najbolji segmenti (klizni prozor) i lični rekordi po sportu
- [ ] Medalje: rekordi, prvi put, nizovi, ukupno, mesečni izazovi
- [ ] Ekran medalja: otključane i zaključane sa napretkom
- [ ] Animacija otključavanja posle aktivnosti
- [ ] JVM testovi: rekordi, nizovi preko granice meseca i godine, vremenske zone

**Gotovo kad:** posle uvoza istorije medalje i rekordi imaju prave datume.

## Faza 7: Deljenje slikom

- [ ] Šabloni: mapa + brojke, samo ruta (providna), samo brojke, statistika, medalja ili rekord
- [ ] Formati 1080 × 1920 i 1080 × 1080, `MapSnapshotter` za mapu
- [ ] Privatna zona (200 m na početku i kraju)
- [ ] Android meni za deljenje preko `FileProvider`-a

**Gotovo kad:** slika se šalje na WhatsApp i Instagram story i izgleda dobro na oba.

## Faza 8: Objava

- [ ] Play listing (EN i SR), snimci ekrana, ikonica, feature grafika
- [ ] Pravne stranice: privatnost, uslovi, brisanje naloga (GitHub Pages)
- [ ] Data safety, deklaracija za lokaciju u foreground servisu (video), deklaracija za fitnes
- [ ] Firebase: SHA-1 upload ključa i Play potpisa za `app.rch`, App Check (Play Integrity)
- [ ] CI: svaki push na `main` šalje build na zatvoreno testiranje (kao ostali projekti)
- [ ] Zatvoreno testiranje (ako Play nalog to traži: 12 testera tokom 14 dana), pa produkcija

## Kasnije (TODO)

- Javni link za deljenje sa web stranicom (opcija B)
- Izvoz GPX jedne aktivnosti i cele istorije
- Health Connect (uvoz i izvoz)
- Offline mape za planinarenje
- Godišnji pregled („tvoja 2027.“)
- Donacije
- Šetnja kao četvrti sport (ako tako odlučimo, SPEC §16)
