# RCH: podešavanje Firebase-a i Google prijave

Ovo radiš ti, jednom (ROADMAP, Faza 1). Kada završiš, aplikacija na telefonu i emulatoru može da se prijavi.
Vrednosti idu u `local.properties` u korenu projekta, koji nije u git-u. Fajl `google-services.json` ne treba.

## 1. Firebase projekat

1. https://console.firebase.google.com → **Create a project**:
   - Name: `Run Cycle Hike` (ID projekta `run-cycle-hike`, ROADMAP Faza 1)
   - Gemini i Google Analytics: isključi, RCH ih ne koristi.
   - **Create project**, pa sačekaj da se napravi.
2. Plan ostaje **Spark** (besplatan). Ne povezuj karticu (billing): RCH ne koristi ništa što traži Blaze plan.

## 2. Baza i prijava

1. **Build → Firestore Database → Create database**:
   - Edition: **Standard**
   - Location: **europe-west3 (Frankfurt)**, najbliže Srbiji. Kasnije ne može da se promeni.
   - Rules: **Start in production mode** (sve zatvoreno; prava pravila objavljuješ u koraku 5).
   - **Create**.
2. **Build → Authentication → Get started → Sign-in method → Google**:
   - **Enable**, Project support email: tvoja Gmail adresa → **Save**.
   - Ponovo otvori Google u listi → **Web SDK configuration** → kopiraj **Web client ID**
     (`....apps.googleusercontent.com`). To je `google.webClientId` u koraku 4.

## 3. Android aplikacija

**Project settings** (zupčanik gore levo) → **General** → **Your apps** → **Add app** → Android:

- Android package name: `app.rch`
- App nickname: `RCH`
- Debug signing certificate SHA-1 (debug ključ ovog računara):
  `FB:71:16:C1:6B:60:1C:EA:4E:70:46:4D:9A:17:71:BF:40:CE:63:B2`
- **Register app**. Korake za `google-services.json` i Firebase SDK preskoči (**Next**, **Continue to console**).

Sa iste stranice (**Project settings → General**) prepiši:

- **Project ID** (gore, npr. `rch-1a2b3`)
- **Web API Key** (gore; javni ključ, nije tajna)
- U **Your apps → RCH**: **App ID** (`1:…:android:…`)

Ako se Web API Key ne vidi, preuzmi `google-services.json` sa te stranice i uzmi vrednost `api_key` → `current_key`.
Sam fajl ne stavljaj u projekat.

SHA-1 upload ključa i Play potpisa dodaju se u istu Android aplikaciju u Fazi 8 (objava, `play/README.md`). Bez njih prijava radi
samo u debug verziji.

## 4. `local.properties`

U korenu projekta, ispod postojećeg `sdk.dir` reda:

```properties
firebase.projectId=rch-1a2b3
firebase.appId=1:123456789012:android:0123456789abcdef
firebase.apiKey=AIza...
google.webClientId=123456789012-....apps.googleusercontent.com
```

## 5. Pravila pristupa za bazu

Pravila su u `firebase/firestore.rules`: svako čita i piše samo svoje podatke. Objavljuju se iz terminala:

```bash
cd ~/Projects/AndroidStudioProjects/RCH/firebase
npm install                                  # Firebase CLI i alati za testove, u firebase/node_modules
npx firebase login                           # otvara browser, izaberi Google nalog i „Allow“
npm run deploy -- --project <projectId>      # Project ID iz koraka 3
```

Provera: **Firestore Database → Rules** prikazuje ista pravila kao `firestore.rules`.

## 6. Provera

1. Emulator ili telefon mora da ima Google nalog: **Settings → Passwords, passkeys & accounts → Add account → Google**.
2. Napravi i instaliraj aplikaciju (ili mi javi, pa ću ja):
   ```bash
   export JAVA_HOME=/snap/android-studio/current/jbr
   ./gradlew installDebug
   ```
3. „Nastavi sa Google nalogom“ → izaberi nalog → otvara se Početna. U Firebase-u se pojavljuje tvoj nalog
   (**Authentication → Users**) i profil (**Firestore Database → Data → users**).

## Testovi pravila

Rade na lokalnom Firestore emulatoru (Java). Prvo pokretanje preuzima emulator.

```bash
cd ~/Projects/AndroidStudioProjects/RCH/firebase
npm install
PATH=/snap/android-studio/current/jbr/bin:$PATH npm test
```
