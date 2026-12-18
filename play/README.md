# RCH: objava na Google Play

Sve za objavu je u ovom folderu. Tekstovi za prodavnicu su na engleskom (`listing/en-US`) i srpskom (`listing/sr`), a
uputstvo je na srpskom. Firebase je već podešen po `SETUP.md` (Faza 1); ovde su koraci koji ostaju za objavu.

| Šta | Gde |
|---|---|
| Naziv, kratak i pun opis | `listing/<jezik>/title.txt`, `short_description.txt`, `full_description.txt` |
| Ikonica 512×512, baner 1024×500 | `listing/en-US/images/icon.png`, `listing/<jezik>/images/featureGraphic.png` |
| Snimci ekrana (1080×1920, tim redom) | `listing/en-US/images/phoneScreenshots/`, `listing/sr/images/phoneScreenshots/` |
| „Šta je novo“ za sledeće izdanje | `whatsnew/whatsnew-en-US` (najviše 500 znakova) |
| Sajt sa pravnim stranicama | `site/` (politika privatnosti, uslovi, brisanje naloga) |
| Automatsko slanje na Play | `../.github/workflows/play.yml` |
| Upload ključ (pravi se jednom) | `make-upload-key.sh` |

Ikonicu i banere pravi `java play/graphics/StoreArt.java play/listing` (iz korena projekta). Snimci ekrana su iz
debug ekrana `PreviewActivity` sa izmišljenim podacima (emulator 1080×1920, `adb shell wm size 1080x1920`):
`adb shell am start -n app.rch/.debug.PreviewActivity --es screen recording|home|stats|medals|share|celebrate`.

Redosled: **1** upload ključ → **2** sajt → **3** Firebase i Google Cloud → **4** Play Console i prvo izdanje →
**5** Firebase posle prvog izdanja (Play potpis, App Check) → **6** automatsko slanje sa GitHub-a → **7** zatvoreno
testiranje i produkcija.

---

## 1. Upload ključ

Play traži da svaki AAB bude potpisan istim upload ključem. Pravi se jednom, u korenu projekta (fajlovi nisu u
git-u). Skripta pita lozinku dva puta (ne vidi se dok kucaš), pa pravi `upload-keystore.jks` i
`keystore.properties` i ispiše SHA-1 i SHA-256:

```bash
~/Projects/AndroidStudioProjects/RCH/play/make-upload-key.sh
```

Lozinku smisli sam i odmah je sačuvaj u password manager-u. Ako neki od ta dva fajla već postoji, skripta ništa ne
menja.

**Napravi rezervnu kopiju oba fajla** (USB i password manager). Ako se izgube, upload ključ može da se resetuje preko
Play podrške, ali to traje danima.

SHA-1 i SHA-256 otisci kasnije (trebaju u koraku 3; debug je ključ ovog računara):

```bash
$JAVA_HOME/bin/keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android | grep -E "SHA1|SHA256"
$JAVA_HOME/bin/keytool -list -v -keystore upload-keystore.jks -alias upload | grep -E "SHA1|SHA256"
```

## 2. Sajt sa pravnim stranicama (GitHub Pages)

Repo `ruperstilcki/rch-android` je javan. GitHub → repo → **Settings → Pages** → Source: **Deploy from a branch**,
Branch: `main`, folder `/ (root)` → **Save**. Posle minut-dva rade adrese (`.nojekyll` u korenu repoa kaže GitHub-u
da fajlove servira kakvi jesu):

- https://ruperstilcki.github.io/rch-android/play/site/
- https://ruperstilcki.github.io/rch-android/play/site/privacy-policy.html
- https://ruperstilcki.github.io/rch-android/play/site/terms.html
- https://ruperstilcki.github.io/rch-android/play/site/account-deletion.html

Aplikacija otvara iste stranice (ekran za prijavu i Podešavanja; `legal.baseUrl`, podrazumevano
`https://ruperstilcki.github.io/rch-android/play/site`). Kad menjaš politiku ili uslove, promeni i datum „Effective“ /
„Važi od“.

## 3. Firebase i Google Cloud (pre prvog izdanja)

1. ✅ 19. 12. 2026 **SHA otisci upload ključa**: Firebase → **Project settings → General → Your apps → RCH (`app.rch`) → Add
   fingerprint**: SHA-1 upload ključa, pa još jednom za njegov SHA-256. Firebase iz SHA-1 sam pravi Android OAuth
   klijent za Google prijavu. Bez ovoga prijava ne radi u release verziji.
2. **E-adresa za podršku** (vidi se na Google ekranu za prijavu): umesto ličnog Gmail-a javna adresa
   `ruperstilcki90@gmail.com`. Padajuća lista nudi samo članove projekta, i to adresu naloga kojim si prijavljen:
   - Firebase → ⚙ **Project settings → Users and permissions → Add member** → `ruperstilcki90@gmail.com`, uloga
     **Owner** → prihvati pozivnicu iz tog Gmail-a;
   - prijavi se u Firebase konzolu **kao `ruperstilcki90@gmail.com`** → **Project settings → General → Support
     email** → izaberi tu adresu → Save;
   - provera: **Authentication → Sign-in method → Google** i Google Cloud → **Google Auth Platform → Branding**
     pokazuju istu adresu za podršku (App name ostaje `RCH: Run, Cycle, Hike`; logo ne dodaji, traži Google-ovu
     proveru).
3. Proveri da `firebase/firestore.rules` u konzoli odgovaraju fajlu (Firestore → Rules).

Ograničenje API ključa je u koraku 5, kad su poznati svi ključevi, da se radi i proverava jednom.

## 4. Play Console i prvo izdanje

1. **Create app**: App name `RCH: Run, Cycle, Hike Tracker` (iz `listing/en-US/title.txt`), Default language
   English (United States) – en-US, **App**, **Free**, potvrde → **Create app**.
2. **Store settings**: App category **Health & Fitness**, tagovi (npr. Running, Cycling, Hiking, Fitness tracker);
   Contact details: e-mail `ruperstilcki90@gmail.com`, website `https://ruperstilcki.github.io/rch-android/play/site/`.
3. **Main store listing**: tekstovi iz `listing/en-US/`, slike iz `listing/en-US/images/` (App icon `icon.png`,
   Feature graphic `featureGraphic.png`, Phone screenshots `phoneScreenshots/1_en-US.png` … `6_en-US.png` tim
   redom). Srpski: **Add translations → Serbian (sr)**, tekstovi iz `listing/sr/`, pa u prevodu zameni baner i snimke
   onima iz `listing/sr/images/`.
4. **App content** (**Monitor and improve → Policy and programs → App content**):
   - **Privacy policy**: `https://ruperstilcki.github.io/rch-android/play/site/privacy-policy.html`
   - **App access**: All or some functionality is restricted → **+ Add new instructions**. Nalog za recenzente
     `ruperstilcki.review@gmail.com` (isti za sve aplikacije, bez 2-Step Verification), adresa i lozinka, uz uputstvo:
     „Tap ‘Continue with Google’ and sign in with the Google account above. Tap the round play button, choose a
     sport and allow location to record an activity. Statistics, records and medals are built from the activities;
     Settings → Import accepts GPX, TCX and FIT files.“
     Pre slanja na pregled prijavi se tim nalogom na telefonu i snimi bar jednu kratku šetnju, da recenzent ne vidi
     praznu aplikaciju.
   - **Ads**: **No, my app does not contain ads**.
   - **Content rating**: kategorija „All other app types“; nasilja, kockanja i sličnog nema; korisnici ne komuniciraju
     međusobno u aplikaciji i aplikacija ne deli lokaciju sa drugim korisnicima (slike deli sam korisnik, preko druge
     aplikacije).
   - **Target audience**: **16–17** i **18 and over** (politika kaže da RCH nije za mlađe od 16).
   - **News apps**: No. **Government apps**: No. **Financial features**: None.
   - **Health apps** → Start: izaberi **Activity and Fitness** („Apps that monitor and record physical activities,
     exercise routines, and workouts“). Formular je obavezan za sve aplikacije, i na zatvorenom testiranju. RCH ne
     koristi Health Connect.
   - **Precise location** (`ACCESS_FINE_LOCATION`, nova deklaracija od decembra 2026, obavezna od 27. 1. 2027):
     - „Which user-facing features…“: **Live tracking** (Google-ov primer je baš „Tracking a runner's progress“).
     - „Explain why ACCESS_COARSE_LOCATION or LocationButton is not sufficient…“: „RCH records the route, distance,
       pace and climb of a run, ride or hike that the user starts. This needs a GPS fix every 1–3 seconds for the
       whole workout; approximate location (about 2 km) cannot measure distance or draw the route, and the one-time
       location button cannot give continuous updates. Location is used only while a recording is running, and
       never for ads or analytics.“
   - **Advertising ID**: No (nijedna biblioteka ne dodaje `AD_ID`, provereno u spojenom manifestu).
   - **Foreground service permissions**: za svaku vrstu Play traži opis funkcije, šta se desi korisniku ako se
     zadatak odloži ili prekine, link ka videu (npr. YouTube „Unlisted“ ili Google Drive „Anyone with the link“) koji
     pokazuje kako korisnik pokreće funkciju, i slučaj upotrebe sa liste (ili upisan ručno ako ga nema):
     - **Location** (`TrackingService`). Na listi nema snimanja treninga; najbliže je **Background Location Updates:
       Navigation** (Google-ov primer „ride tracking“), a može i ručno: „Workout recording started by the user“.
       Opis: korisnik sam pokreće snimanje; GPS radi dok traje snimanje, i sa ugašenim ekranom, uz obaveštenje koje
       stoji celo vreme; prestaje kad korisnik završi aktivnost. Ako se prekine, ruta i distanca imaju rupu.
       Video: Start → izbor sporta → dozvola za lokaciju → snimanje teče → zaključan ekran i obaveštenje → povratak →
       Završi.
     - **Data sync** (WorkManager, uvoz): **Local processing: Import or export**. Opis: korisnik sam bira Strava
       arhivu ili GPX/TCX/FIT fajlove; uvoz traje i po nekoliko minuta, pa radi uz obaveštenje sa napretkom i
       završava se sam. Ako se prekine, uvoz ostaje nedovršen. Video: Podešavanja → Uvezi aktivnosti → izbor fajla →
       obaveštenje sa napretkom → gotovo.
     Lokacija u pozadini (`ACCESS_BACKGROUND_LOCATION`) se ne koristi, pa posebna deklaracija za nju ne treba.
   - **Data safety** (Firebase-ova lista za Play: https://firebase.google.com/docs/android/play-data-disclosure,
     proveri za Authentication, Cloud Firestore i App Check pre slanja):
     - **Location → Precise location**: collected, App functionality (GPS trag aktivnosti).
     - **Personal info → Name, Email address, User IDs**: collected, App functionality i Account management (Google
       prijava). **Other info**: profilna slika sa Google naloga, koju Firebase čuva uz nalog.
     - **Health and fitness → Fitness info** (aktivnosti, koraci, kadenca, kalorije) i **Health info** (težina, samo
       ako je korisnik unese): collected, App functionality.
     - **App activity → Other user-generated content**: naslovi i beleške aktivnosti.
     - Ništa se ne deli sa trećim stranama (Firebase je obrađivač, to se ne računa kao deljenje). Sve je šifrovano u
       prenosu. Korisnik može da traži brisanje (u aplikaciji i na stranici za brisanje).
     - Uvezeni fajlovi i slike za deljenje se obrađuju samo na telefonu, pa se ne prijavljuju.
   - **Data deletion**: `https://ruperstilcki.github.io/rch-android/play/site/account-deletion.html`
5. **Prvi AAB ručno** (Google ne prima prvi build preko API-ja). Lokalni build ima `versionCode` 1, a GitHub posle
   šalje veće brojeve (broj commit-a). Firebase vrednosti moraju biti u `local.properties`:
   ```bash
   export JAVA_HOME=/snap/android-studio/current/jbr
   ./gradlew bundleRelease
   # app/build/outputs/bundle/release/app-release.aab
   ```
   Test and release → Testing → **Closed testing** → Closed testing – Alpha → Manage track: Countries / regions,
   Testers (e-mail lista ili Google grupa, 12+ testera), pa **Create new release** → otpremi AAB → Next → Save →
   Publishing overview → **Send changes for review**.

## 5. Firebase posle prvog izdanja

1. **Play potpis**: Play Console → **Protected with Play** → **Play Store protection** → **Manage Play app
   signing** → odeljak **App signing key**. Nove aplikacije same dobijaju „quantum-ready“ hibridni potpis, pa Google
   potpisuje sa **tri** ključa: klasični ključ hibridnog potpisa, post-kvantni (ML-DSA-65) i poseban klasični ključ za
   uređaje pre Android 17. Za **svaki** dodaj SHA-1 i SHA-256 u Firebase (**Project settings → Your apps → RCH → Add
   fingerprint**) i SHA-1 u API ključ (sledeća tačka). Bez ovoga prijava ne radi u verziji instaliranoj sa Play-a.
2. **API ključ**: Google Cloud → **APIs & Services → Credentials** → API Keys → **Android key (auto created by
   Firebase)** (to je `firebase.apiKey` iz `local.properties`) → **Application restrictions: Android apps** → **Add**
   za svaki ključ: Package name `app.rch` + SHA-1 (debug, upload i tri Play ključa) → **Save**. „API restrictions“
   ostavi kako je Firebase podesio. Posle toga proveri prijavu u debug verziji i u verziji sa Play-a.
3. **App Check** (aplikacija ga već šalje; dok nije uključeno „Enforce“, ništa se ne odbija):
   - Firebase → **App Check → Apps → RCH → Play Integrity → Register**: SHA-256 klasičnog Play ključa → Save.
   - Play Console → **App integrity** (odeljak Release) → Play Integrity API → **Link Cloud project** →
     `run-cycle-hike` (mora biti isti projekat kao u Firebase-u).
   - Debug verzije: pri pokretanju ispišu token u logcat (`DebugAppCheckProvider`); upiši ga u Firebase → App Check
     → Apps → RCH → ⋮ → **Manage debug tokens**, za svaki telefon i emulator na kome razvijaš.
   - Posle 1–2 nedelje testiranja: App Check → **APIs** → Cloud Firestore i Authentication. Kad su skoro svi zahtevi
     „Verified“, **Enforce**. Stare verzije bez App Check-a od tada ne rade.

## 6. Automatsko slanje sa GitHub-a

Svaki `git push` na `main` koji menja aplikaciju (`app/`, Gradle fajlovi, `play/whatsnew/`) pokreće
`.github/workflows/play.yml`: testovi → AAB potpisan upload ključem → **Closed testing – Alpha**. Svaka verzija ide
Google-u na pregled, pa je testeri dobijaju kao običan update sa Play-a.

- `versionCode` je broj commit-a na `main`, pa raste sam. `versionName` je `appVersion` u `gradle.properties`; menjaš
  ga ručno kad hoćeš novu oznaku.
- „Šta je novo“: `play/whatsnew/whatsnew-en-US` (najviše 500 znakova).
- Dok fale Firebase tajne, workflow ništa ne gradi (žuto upozorenje). Dok fali Play ključ, napravi AAB ali ga ne šalje.
- Publishing overview → **Managed publishing** treba da bude isključen; inače odobrena verzija čeka da je ručno objaviš.

Tajne i promenljive (`gh` iz korena projekta):

```bash
base64 -w0 upload-keystore.jks | gh secret set SIGNING_KEYSTORE_BASE64
grep storePassword keystore.properties | cut -d= -f2- | tr -d '\n' | gh secret set SIGNING_STORE_PASSWORD
grep keyPassword keystore.properties | cut -d= -f2- | tr -d '\n' | gh secret set SIGNING_KEY_PASSWORD
printf upload | gh secret set SIGNING_KEY_ALIAS
gh variable set PLAY_TRACK --body alpha
for key in firebase.projectId:FIREBASE_PROJECT_ID firebase.appId:FIREBASE_APP_ID \
           firebase.apiKey:FIREBASE_API_KEY google.webClientId:GOOGLE_WEB_CLIENT_ID; do
  grep "^${key%%:*}=" local.properties | cut -d= -f2- | tr -d '\n' | gh secret set "${key##*:}"
done
```

Play ključ: service account je isti kao za ostale aplikacije
(`github-play-upload@familytreeatlas-play.iam.gserviceaccount.com`):

1. Play Console → **Users and permissions** → service account → App permissions → **Add app** → RCH → Apply →
   **Release apps to testing tracks** → Apply → **Save changes**.
2. `gh secret set PLAY_SERVICE_ACCOUNT_JSON < ~/Downloads/familytreeatlas-play-5d8beceb6fda.json` (JSON ključ
   tog service account-a), pa ga prebaci u KeePass i obriši iz Downloads.
3. Dok aplikacija nije prošla prvi Google-ov pregled, Play prima samo nacrte („Only releases with status draft may be
   created on draft app“): `gh variable set PLAY_RELEASE_STATUS --body draft`, a posle odobrenja
   `gh variable delete PLAY_RELEASE_STATUS`.

## 7. Zatvoreno testiranje i produkcija

Lični developer nalog (napravljen posle 13. 11. 2023): pre produkcije je obavezno **zatvoreno testiranje sa najmanje
12 testera, 14 dana zaredom**. Za to vreme proveri na pravom telefonu (verzija sa Play-a):

- prijava Google nalogom (proverava Play potpis i SHA-1 u Firebase-u);
- snimanje trčanja, vožnje i šetnje sa ugašenim ekranom, auto-pauza, nastavak posle gašenja aplikacije;
- uvoz Strava arhive;
- deljenje slike u WhatsApp i Instagram (priča i objava), čuvanje u galeriju;
- odjava, ponovna prijava (aktivnosti se vraćaju sa servera) i brisanje probnog naloga.

Posle 14 dana: Play Console → **Apply for production** (upitnik o testiranju), pa produkcijsko izdanje.
