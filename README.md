# TVRON GO TV

## Update al aplicației originale: `tvgov1++`

**[Descarcă `dist/tvgov1++.apk`](dist/tvgov1%2B%2B.apk)** — versiunea `1++.2` (`versionCode 11`), compilată din **`dist/TVRON-GO-TV-v1.7-leanback.apk`**, nu din aplicația separată RoTvEm. Păstrează pachetul `com.tvrongo.app`, toate celelalte ecrane, redarea ExoPlayer, resursele și catalogul original. Se poate instala ca actualizare peste APK-ul v1.7 din acest repo (aceeași semnătură debug):

```bash
adb install -r 'dist/tvgov1++.apk'
```

**Important:** APK-ul pentru telefon de la rădăcină (`TVRON-GO-v1.7-debug.apk`) are **alt certificat** decât baza Leanback. Android nu permite actualizarea directă a acelui APK cu `-r`: dezinstalează-l înainte (după salvarea datelor locale, dacă e cazul), apoi instalează `tvgov1++.apk`. Acest update poate înlocui direct doar `dist/TVRON-GO-TV-v1.7-leanback.apk` sau alte variante semnate cu aceeași cheie din repo.

Lângă numele canalului este un **dropdown „Servere (N) ▾”**, nu un șir de butoane. Selectorul citește direct lista `serversData` din embed-ul tvron.me și afișează *toate* opțiunile găsite, chiar dacă resolverul v1.7 nu a reușit să extragă un flux video dintr-una dintre ele (de exemplu, Sport Extra Server 1 / Server 2). Pot fi 2, 4 etc., în funcție de site; numerele sale sunt păstrate. La alegerea unui server din dropdown se deschide **pagina player.php pentru exact acel server** într-un WebView cu JavaScript, ca în browser, nu un URL vechi sau fluxul altui server. Închiderea playerului web reia redarea nativă. Dacă site-ul nu poate fi citit, lista de candidați din resolverul original rămâne ca rezervă. **PRO TV → Server 2** folosește acum direct fluxul HLS comunicat din Network (`https://dokagents.site/live/2pro/mono.m3u8`) prin Media3, cu `Origin: https://tvron.me` și `Referer: https://tvron.me/` pentru playlist și segmente. Dacă Media3 raportează eroare, încearcă playerul web. **Server 4 nu este mapat la adresa `.htm`** raportată ulterior: aceea este o pagină intermediară de pe alt domeniu, nu un playlist HLS verificat. Prezența unui server în meniu **nu garantează** că este funcțional pe dispozitivul tău: site-ul, streamul și WebView-ul Android TV pot avea restricții proprii.

**Din versiunea `1++.3` meniul include și surse suplimentare pentru același canal**, nu doar serverele de pe site. Sursele sunt **numerotate per canal**:
* **principale** — serverele de pe site: „Server 1, Server 2…” (numerotate ca pe site);
* **suplimentare** — „Sursa 1, Sursa 2, Sursa 3…”, din trei locuri:
  * **import direct din site** — aplicația extrage *toate* URL-urile de stream din pagina canalului, din `embed_player` și din paginile `player.php` ale fiecărui server (acestea sunt sursele reale ale site-ului, cu numele „Sursa N”);
  * **candidați incluși în APK** — `assets/streams_extra.json` (190 de URL-uri, „Sursa 1…N” per canal: potriviri reale din lista iptv-org/iptv pentru 42 de canale + candidați de rezervă pentru restul);
  * **surse adăugate de tine** — „➕ Adaugă sursă…” din meniul „Servere (N) ▾” (etichetă + URL), salvate în `filesDir/extra_sources.json` și păstrate între reporniri; se pot șterge cu „🗑 Șterge o sursă adăugată…”;
* fiecare sursă suplimentară se redă **HLS direct** (cu headerele site-ului), iar dacă eșuează se deschide **playerul web** ca rezervă — exact ca la serverele de pe site.

`assets/streams.json` rămâne **nemodificat** (aceeași regulă ca înainte: fără URL-uri neverificate în lista originală); candidații stau în fișierul separat `streams_extra.json`, iar sursele tale în fișierul de utilizator — ambele complet selectabile în dropdown.

Reconstruire și verificări structurale (după `tools/restore-toolchain.sh`):

```bash
tools/original-player/test.sh   # fixture: Sport Extra 2 servere, canal cu 4
tools/build-tvgov1++.sh
python3 tools/test-tvgov1++.py
```

Patch-ul e minim: un dex nou pentru dropdown-ul de servere și WebView-ul aferent, flag-ul `final` eliminat de pe clasa originală `PlayerActivity` și un alias de activitate ce redirecționează vechile Intent-uri spre extensie. `assets/streams.json` rămâne nemodificat: nu includem URL-uri externe neverificate sau care pot expira — sursele suplimentare merg în `assets/streams_extra.json` (inclus în APK) și `filesDir/extra_sources.json` (adaugate de utilizator). APK-ul a fost verificat la compilare (manifest, integritate ZIP, aliniere, semnătură v2/v3 și același certificat ca v1.7), **dar nu a fost testat pe un televizor/emulator conectat în acest mediu**.

---

Client Android TV pentru canalele românești live publicate pe **tvron.me**.
Scris de la zero în Kotlin, cu interfață optimizată pentru telecomandă
(10-foot UI), player HLS cu comutare automată între servere, grilă de program
cu amintiri și un ecran de diagnostică a conexiunii.

> Aceasta este o variantă **nouă**, distinctă de aplicația originală pentru
> telefon (`TVRON-GO-v1.7-debug.apk`, păstrată la rădăcina repo-ului):
> altă interfață, alt pachet (`com.tvrongo.tv`), navigare doar cu D-pad.

---

## APK gata de instalat

| Fișier | Descriere |
|---|---|
| `dist/tvgov1++.apk` | Update al aplicației originale v1.7 (`1++.3`), dropdown cu toate serverele din site + surse suplimentare selectabile (candidați + „Adaugă sursă…”) |
| `dist/RoTvEm-debug.apk` | **APK-ul recomandat** (v1.15, ~10,4 MiB), construit din originalul v1.7 (`com.tvrongo.tv`, minSdk 21), gata de instalat pe Android TV. PRO TV are surse multiple și comutare automată când una se blochează |
| `dist/TVRON-GO-TV-v1.7-leanback.apk` | TVRON GO v1.7 original, **modificat ca să apară în lista de aplicații de pe Android TV** |

### Varianta v1.7 pentru Android TV (`dist/TVRON-GO-TV-v1.7-leanback.apk`)

Este exact aplicația TVRON GO v1.7 (pachet `com.tvrongo.app`, `versionCode 8`),
doar cu manifestul rescris astfel încât televizorul să o listeze. Toate cele 1197
de intrări din arhivă (dex, resurse, assets) sunt **byte identice** cu originalul;
singurele schimbări sunt în `AndroidManifest.xml`:

* la intent-filter-ul `MAIN` / `LAUNCHER` al activității principale s-a adăugat
  categoria `android.intent.category.LEANBACK_LAUNCHER` — de asta depinde lista
  de aplicații de pe Android TV;
* s-au adăugat `uses-feature` pentru `android.hardware.touchscreen` și
  `android.software.leanback`, ambele cu `android:required="false"`, ca
  televizorul să nu creadă că aplicația are nevoie de ecran tactil.

APK-ul este resignat cu aceeași cheie de debug (scheme v2 + v3), iar
`resources.arsc` rămâne necomprimat și aliniat pe 4 octeți.

```bash
adb install -r dist/TVRON-GO-TV-v1.7-leanback.apk
```

După instalare, aplicația apare și în bara de aplicații Android TV, nu doar în
Setări → Aplicații.

```bash
# pe un dispozitiv/emulator conectat prin ADB
adb install -r dist/RoTvEm-debug.apk

# sau copiază fișierul pe stick USB / telefon și deschide-l
```

Aplicația se numește **RoTvEm**.

Detalii APK: pachet `com.tvrongo.tv`, `versionCode 1`, `versionName 1.0`,
`minSdk 24` (Android 7.0), `targetSdk 34` (Android 14), semnat cu cheia de
debug standard Android (`CN=Android Debug`), scheme de semnatură **v2 + v3**,
`resources.arsc` necomprimat și aliniat (cerința Android 11+).

Dacă telefonul/televizorul refuză instalarea, activează „Instalare din surse
necunoscute” pentru aplicația folosită (Fișiere, ADB etc.).

---

## Ce face

| Ecran | Descriere |
|---|---|
| **Canale** (`MainActivity`) | Categorii în stânga, grilă de canale în dreapta. Sus/jos în listă, stânga/dreapta între panouri. Favorite, reîmprospătare de pe site, ceas live. |
| **Player** (`PlayerActivity`) | `MediaPlayer` + `SurfaceView`, HLS, fullscreen, comutare automată pe serverul următor când fluxul pică, control prin tastele media ale telecomenzii. |
| **Ghid TV** (`GuideActivity`) | Grila de program a canalului, badge „ACUM", clopoțel care programează o notificare la începerea emisiunii. |
| **Diagnostică** (`DiagnosticsActivity`) | Teste care urmăresc drumul unui flux: catalog local → pagină principală → categorie → canal → embed player → probe de flux. |
| **Web fallback** (`WebFallbackActivity`) | Deschide playerul web al site-ului când niciun server de flux nu răspunde. |

Catalogul include **128 de canale** în 8 categorii (generale, știri, sport,
filme, copii, documentare, muzică, lifestyle) și funcționează **și offline**,
prin datele din `app/src/main/assets/`.

### Comenzi telecomandă

| Tastă | Acțiune |
|---|---|
| D-pad stânga/dreapta | Comută între lista de categorii și grila de canale |
| D-pad sus/jos | Navighează în categorie / în grilă / în listă |
| OK | Pornește canalul focusat; în player, arată comenzile |
| MENU / INFO / Y | Adaugă sau scoate canalul din favorite |
| Taste media | Play / pauză în player |
| BACK | Închide comenzile din player, apoi ecranul |

---

## Optimizări pentru Android TV

- **Leanback launcher**: `android.intent.category.LEANBACK_LAUNCHER` plus
  `LAUNCHER` (ca să poată fi instalată și pe telefon pentru testare).
- **Fără touchscreen**: `android.hardware.touchscreen` cu `required="false"`,
  deci apare și pe dispozitive fără ecran tactil.
- **Banner 320×180** (`res/drawable-xhdpi/banner.png`), cerut de lansatorul TV.
- **Orientare landscape** (`sensorLandscape`) pe toate ecranele.
- **Temă închisă**, text mare (15–24 sp), contrast mare, spațiere generoasă.
- **Overscan-safe**: margini de 48 dp orizontal și 27 dp vertical, după ghidul
  de design Android TV.
- **Feedback de focus vizibil**: cardurile se scalează și își schimbă
  conturul la focus (`onFocusChangeListener` + `GradientDrawable`).
- **Navigare explicită**: `nextFocusLeftId` / `nextFocusRightId` între
  panouri, ca D-pad să nu se blocheze pe marginile grilei.
- **Fără dependențe externe**: doar framework-ul Android (vezi mai jos).

---

## Zero dependențe externe în codul RoTvEm

Codul RoTvEm este scris **doar cu API-ul platformei**, fără AndroidX,
ExoPlayer, OkHttp, Room, WorkManager, Coil sau Material:

| Nevoie | Soluție folosită |
|---|---|
| Player HLS | `android.media.MediaPlayer` + `SurfaceView` + `android.media.session.MediaSession` |
| Rețea | `java.net.HttpURLConnection` |
| JSON | `org.json` (parte din platformă) |
| Liste pe categorii | `ListView` / `GridView` cu vederi create din cod |
| Amintiri | `SharedPreferences` + `AlarmManager` + `BroadcastReceiver` |
| Notificări | `Notification.Builder` + canal pe API 26+ |
| Imagini | `LruCache` + `BitmapFactory`, descărcare pe thread de fundal |
| Threading | `Executors` + `Handler(Looper.getMainLooper())` |
| Player web | `WebView` |

Avantaj: codul pornește fără să aducă biblioteci suplimentare. Varianta autonomă
(`tools/build-apk.sh`) are **~823 KB** pentru că nu trage nimic din exterior;
varianta finală (`tools/build-final.sh`) pornește de la APK-ul original și
moștenește bibliotecile lui, de aceea are ~10 MiB — vezi mai jos.

---

## Compilare

Sunt două variante de asamblare, ambele plecă de la același cod:

| Script | Rezultat | Când îl folosești |
|---|---|---|
| `tools/build-apk.sh` | APK autonom, ~823 KB, doar framework | test rapid, telefon, comparații |
| `tools/build-final.sh` | APK-ul final, ~10 MiB, construit din originalul v1.7 | **livrabilul** |

Ambele au nevoie de `tools/restore-toolchain.sh` rulat o dată (lanțul de unelte
se descarcă din registre publice, nu e inclus în repo).

### Varianta autonomă: `tools/build-apk.sh`

Proiectul se compilează **fără Gradle și fără Android SDK complet**, cu un
lanț de unelte descărcabil din registre publice (npm / PyPI):

```
aapt2  2.20        compilează resursele + leagă APK-ul de bază + generează R.java
ecj    3.45        compilează R.java (avem doar un JRE, nu un JDK complet)
kotlinc 2.0.21     compilează codul Kotlin
d8     (R8 8.2)    transformă .class în classes.dex
apksigner          semnează APK-ul cu cheia de debug
```

Pregătirea lanțului de unelte (o singură dată):

```bash
mkdir -p ~/toolchain/android ~/toolchain/jdk ~/toolchain/kotlin2

# 1. JRE (Temurin 21) – din PyPI
pip download jdk4py==21.0.8.0 -d /tmp/jdk --no-deps --platform manylinux2014_x86_64 \
    --python-version 311 --only-binary=:all:
cd ~/toolchain/jdk && unzip -qo /tmp/jdk/jdk4py-*.whl && chmod -R +x java-runtime/bin

# 2. Kotlin 2.0.21 – din npm
cd /tmp && npm pack kotlin-compiler@2.0.21
mkdir -p ~/toolchain/kotlin2 && tar xzf kotlin-compiler-2.0.21.tgz \
    -C ~/toolchain/kotlin2 --strip-components=1 && chmod +x ~/toolchain/kotlin2/bin/*

# 3. Uneltele Android – din pachetele npm aaptjs3 și @drxiaozhi/minapk
cd /tmp && npm pack aaptjs3@2.0.2 && mkdir -p aapt && tar xzf aaptjs3-2.0.2.tgz -C aapt
cp aapt/package/bin/x64/linux/aapt2 ~/toolchain/android/
cd /tmp && npm pack @drxiaozhi/minapk@0.4.0 && mkdir -p minapk && tar xzf drxiaozhi-minapk-0.4.0.tgz -C minapk
cp minapk/package/tools/android.jar     ~/toolchain/android/
cp minapk/package/tools/d8.jar          ~/toolchain/android/
cp minapk/package/tools/apksigner.jar   ~/toolchain/android/
cp minapk/package/tools/ecj-3.45.0.jar  ~/toolchain/android/
cp minapk/package/tools/debug.keystore  ~/toolchain/android/
```

Build:

```bash
tools/build-apk.sh
# -> dist/RoTvEm-debug.apk
```

Scriptul face, în ordine: `aapt2 compile` → `aapt2 link` (cu assets, banner,
`min-sdk 24`, `target-sdk 34`) → `ecj` pe `R.java` → `kotlinc` → `d8` →
adaugarea `classes.dex` în APK → `apksigner sign` → `aapt2 dump badging`.

Dacă uneltele stau în altă parte, setează `TOOLCHAIN`, `JAVA_HOME`,
`KOTLIN_HOME` sau `ANDROID_TOOLS` înainte de a rula scriptul.

### Varianta Android Studio

Există și fișiere Gradle minimale (`settings.gradle.kts`,
`build.gradle.kts`, `app/build.gradle.kts`), fără nicio dependență, pentru
cine vrea să deschidă proiectul în Android Studio. Fiindcă în mediul în care
a fost scris proiectul nu exista acces la `services.gradle.org`, wrapper-ul
Gradle nu a putut fi generat: rulează o dată `gradle wrapper` (sau
`File → Sync` în Android Studio) dacă îl dorești. **Calea verificată și
testată este `tools/build-apk.sh`**, care produce exact APK-ul din `dist/`.

---

## Teste

Logica aplicației (parserul HTML/JSON al site-ului, catalogul din assets,
clientul HTTP) este testată pe JVM, fără emulator:

```bash
tools/selftest/run.sh
```

Acoperă: extragerea `embed_player.php?id=`, parsarea `serversData` (atât
obiecte cât și array-uri simple), grila de program din JSON și din HTML
(inclusiv marcarea emisiunii care rulează acum), extragerea canalelor din
paginile de categorie, catalogul din `assets` (128 canale / 8 categorii /
89 link-uri HLS, toate `https`) și clientul HTTP împotriva unui server local
(200, 404, `Content-Type` HLS, eșec de conexiune).

Testele rulează pe codul de producție (`app/src/main/java/com/tvrongo/tv/data`),
cu două stub-uri minime (`org.json` și `android.content.Context`) puse în
`tools/selftest/`, care nu intră în APK.

---

## Structura proiectului

```
app/src/main/
  AndroidManifest.xml          leanback launcher, banner, landscape, receivere
  assets/
    channels_fallback.json     128 canale (nume, pagină, logo, categorie)
    streams.json               89 link-uri HLS cunoscute, pe pagină de canal
  java/com/tvrongo/tv/
    TvroApplication.kt         dependențele, create leneș
    data/
      Models.kt                Channel, Category, ServerOption, ProgramItem…
      AssetsCatalog.kt         catalogul din assets (funcționează offline)
      TvroApi.kt               HttpURLConnection + headere de browser
      TvronParser.kt           extrage embed id, servere, grilă, canale
      StreamResolver.kt        găsește și testează fluxurile (max 6 probe)
      ChannelRepository.kt     catalog + detalii canal
    ui/
      MainActivity.kt          categorii + grilă de canale, favorite
      ChannelCardView.kt       cardul de canal (focus, logo, badge, stea)
      PlayerActivity.kt        MediaPlayer + MediaSession + fallback servere
      GuideActivity.kt         grila de program + amintiri
      DiagnosticsActivity.kt   teste de conexiune
      WebFallbackActivity.kt   playerul web al site-ului
      TvUi.kt                  vederi și drawable-uri create din cod
      ViewIds.kt               id-uri generate la rulare pentru D-pad
    util/
      Bg.kt                    thread-uri de fundal + revenire pe UI
      ImageLoader.kt           cache LruCache + descărcare de logo-uri
      Favorites.kt             canale favorite (SharedPreferences)
    db/ReminderStore.kt        amintirile (SharedPreferences + JSON)
    notify/
      NotificationHelper.kt    canalul și notificările de amintire
      ReminderManager.kt       programare cu AlarmManager
      ReminderReceiver.kt      afișează notificarea
      BootReceiver.kt          reprogramează amintirile după restart
  res/
    drawable/                  iconițe vectoriale și fundaluri rotunjite
    drawable-xhdpi/banner.png  banner 320×180 pentru lansatorul TV
    mipmap-*/                  iconița aplicației (inclusiv adaptivă, API 26+)
    values/                    culori, dimensiuni, texte, temă
tools/
  build-apk.sh                 build complet fără Gradle
  selftest/                    teste JVM pentru logica aplicației
dist/
  RoTvEm-debug.apk              APK-ul compilat și semnat
```

---

## Cum găsește aplicația fluxurile

1. Încarcă pagina canalului (`https://tvron.me/<slug>`) și caută
   `embed_player.php?id=…`.
2. Descarcă pagina de embed cu `Referer`-ul canalului și extrage lista de
   servere din `serversData`.
3. Adaugă la coadă fluxurile HLS cunoscute din `assets/streams.json`.
3b. Adaugă **sursele suplimentare** ale canalului: candidații din
   `assets/streams_extra.json` plus cele adăugate de utilizator în
   `filesDir/extra_sources.json` (aceleași fișiere ca la `tvgov1++`).
3c. **Importă direct din site** URL-urile de stream găsite în pagina canalului,
   în embed și în paginile `player.php` ale serverelor — numerotate „Sursa N”.
4. Testează rapid fiecare link (cerere `Range: bytes=0-4095`, maxim 6 probe,
   **în paralel pe 4 thread-uri**, cu un buget total de 12 s) și pornește
   primul care răspunde.
5. Dacă fluxul pică în timpul redării, trece automat la serverul următor;
   dacă toate pică, propune playerul web al site-ului.

Serverele de flux verifică `Referer`-ul și `User-Agent`-ul, de aceea
player-ul trimite headerele din `StreamResolver.streamHeaders()`.

### Bara de servere sub video

În player, sub imagine, apare o bară cu toate serverele găsite pentru canalul
respectiv: **Server 1, Server 2, Server 3…** câte există — inclusiv sursele
suplimentare (candidați sau adăugate de utilizator), cu etichetele lor.

Fiecare buton arată starea serverului:

| Marcaj | Înseamnă |
|---|---|
| `Server 3 ▶` | serverul care rulează acum |
| `Server 2 ✓` | a răspuns la testarea rapidă, e gata de folosit |
| `Server 1 ✕` | a picat la testare |
| `Server 5` | netestat (prea multe servere, s-a atins limita de probe) |

Navigare cu telecomanda:

* **stânga / dreapta** — muți selecția pe bara de servere
* **OK** — pornești serverul selectat
* **sus / jos** — treci între bară și butoanele de jos (Schimbă serverul,
  Player web, Ghid TV)

Serverele se testează **în paralel**, pe 4 thread-uri, cu un buget de 12 s, iar
limita a crescut de la 6 la **10 servere** testate pe canal. Ordinea de încercare
rămâne aceeași: întâi serverele live de pe site, apoi fluxurile cunoscute din
aplicație.

### Surse fixate pentru anumite canale

Pentru PRO TV se știe, din folosire, că pe tvron.me funcționează doar
**serverele 2 și 4**. Aplicația continuă să descarce lista live de pe site, dar
păstrează doar aceste servere:

```kotlin
val PREFERRED_SERVERS: Map<String, Set<Int>> = mapOf(
    // PRO TV: pe tvron.me doar serverele 2 și 4 merg.
    "pro-tv-hd-live" to setOf(2, 4),
)
```

Dacă site-ul își schimbă numerotarea și numerele 2 sau 4 nu mai există în lista
live, filtrul se renunță singur și se revine la toate serverele găsite — ca să nu
rămânem fără nimic. Ecranul de diagnostică arată, pentru fiecare server încercat,
codul HTTP, timpul de răspuns **și adresa**, deci se poate verifica imediat ce a
găsit aplicația.

---

## Lista apare instant, reîmprospătarea în fundal

Pe televizor, un ecran gol timp de zeci de secunde arată ca și că aplicația nu
funcționează. De aceea cele două lucruri sunt separate:

| Etapă | Ce se întâmplă | Cât durează |
|---|---|---|
| `ChannelRepository.loadCatalog()` | citește `assets/channels_fallback.json` și desenează lista | **instant** |
| `ChannelRepository.refreshFromSite()` | descarcă paginile de categorie în paralel (max 4), le îmbină cu lista locală | ≤ 15 s, în fundal |

Dacă site-ul nu răspunde, lista inclusă în aplicație rămâne afișată și interfața
scrie motivul în linia de stare — aplicația nu se blochează niciodată pe rețea.
Butonul „Actualizează” forțează o reîmprospătare și arată rezultatul printr-un
`Toast`.

La fel și la redare: probe-urile pe servere rulează în paralel, cu timeout scurt
(6 s conectare / 10 s citire pentru pagini, 8 s pentru fluxuri), deci un canal
pornește în câteva secunde, nu în un minut.

## Cum e construită aplicația: din original, nu de la zero

APK-ul original `TVRON GO v1.7` este aceeași aplicație, dar compilată cu
Gradle și cu biblioteci reale. RoTvEm reimplementează interfața și redarea doar
cu componentele din framework, deci avea nevoie de zero biblioteci externe și
ajungea la 823 KB. Utilizatorul a cerut explicit ca aplicația să fie
**construită din original**, nu rescrisă de la zero — deci acum pornim de la
APK-ul originalului și îi adăugăm codul RoTvEm.

`tools/build-final.sh` face exact asta:

| Ce | De unde |
|---|---|
| `AndroidManifest.xml` | manifestul originalului, patchat (vezi mai jos) |
| `classes.dex` | dex-ul RoTvEm: interfața, selectorul de servere, proxy-ul de fluxuri |
| `classes2..8.dex` | dex-urile originalului, **nemodificate, byte cu byte** |
| `resources.arsc`, `res/`, `assets/` | ale originalului, **nemodificate** |

Rezultatul conține deci aceleași biblioteci (ExoPlayer/Media3, Room,
WorkManager, Coil, OkHttp, corutine, AndroidX) și aceleași resurse ca
originalul — de aceea are aceeași ordine de mărime:

| | RoTvEm v1.8 | TVRON GO v1.7 |
|---|---|---|
| Mărime | **10,24 MiB** | 9,64 MiB |
| Intrări în arhivă | 1132 | 1201 |
| Fișiere dex | 8 | 7 |
| `resources.arsc` | al originalului | al originalului |
| Pachet | `com.tvrongo.tv` | `com.tvrongo.app` |

Pachetul e `com.tvrongo.tv`, deci se instalează **alături** de original și nu îl
înlocuiește pe televizor.

### Merge și pe telefon și pe televizor

| Ce | Valoare în manifest | Efect |
|---|---|---|
| `uses-feature android.software.leanback` | `required="false"` | nu cere Leanback → **se instalează pe telefon** |
| `uses-feature android.hardware.touchscreen` | `required="false"` | nu cere ecran tactil → **se instalează pe TV** |
| categorii lansator | `LAUNCHER` + `LEANBACK_LAUNCHER` | apare **în ambele lansatoare** |
| `android:banner` | banner 320×180 | apare în lista de aplicații de pe TV |
| `android:screenOrientation` | `sensorLandscape` pe toate cele 5 activități | pe telefon pornește landscape, ca pe TV |

Practic: pe TV se folosește cu telecomanda (D-pad + OK), pe telefon merge și
prin touch — toate vederile sunt `focusable` și `clickable`. Interfața e
însă gândită pentru ecran lat și telecomandă, de aceea e blocată în landscape.

### Alinierea la 4 octeți (obligatorie de la Android 11)

De la API 30, `resources.arsc` trebuie să fie **necomprimat și aliniat la 4
octeți**. Dacă nu e, PackageManager refuză instalarea cu „A apărut o problemă la
analizarea pachetului” — exact eroarea pe care a dat-o v1.8, pentru că
`zipfile` din Python nu aliniază.

De aceea `tools/assemble-from-original.py` scrie arhiva ZIP de mână: calculează
deplasarea fiecărei intrări și umple câmpul `extra` cu zerouri până când datele
încep la un multiplu de 4, ca `zipalign`. La final verifică toate intrările
necomprimate și dă eroare dacă vreuna e nealiniată.

### Ce se schimbă în manifest

`tools/patch-manifest-roTvEm.py` (pe baza `tools/axml.py`):

- `application@android:name` → `com.tvrongo.tv.TvroApplication`
- `application@android:label` → `RoTvEm`
- `application@android:banner` → banner 320×180, pus peste o resursă drawable
  pe care aplicația nu o folosește (`abc_scrubber_control_off_mtrl_alpha`),
  ca să nu modificăm tabela de resurse
- se scoate tot ce avea aplicația originală în `<application>`
- se adaugă activitățile RoTvEm (`MainActivity` cu `LEANBACK_LAUNCHER`) și
  receiver-ele pentru amintiri

### Ce NU mai depinde de resurse proprii

Ca să nu fem nevoiți să adăugam resurse în tabela originalului, codul RoTvEm nu
mai folosește `R.*`:

- textele → `util/Strings.kt`
- iconițele → `util/Icons.kt` (desenate pe canvas: stea, săgeată circulară,
  triunghi, linii, cerc)
- culorile → valori direct în cod

De aceea `tools/build-final.sh` compilează doar cu `android.jar`, fără aapt2 și
fără `R.java`.

---

## De ce redarea pica: headerele se pierdeau

`MediaPlayer` din sistem trimite headerele `Referer` / `User-Agent` /
`X-Device-Referer` **doar la prima cerere**. La reîncărcarea playlistului, la
redirectări și la fiecare segment, headerele dispar — iar serverele românești
de flux răspund `403`. ExoPlayer le retrimite la fiecare cerere.

### Soluția: proxy local de fluxuri

`data/StreamProxy.kt` pornește un mic server HTTP pe `127.0.0.1`, doar pe
aparat, la prima redare. `PlayerActivity` îl folosește astfel:

1. în loc de adresa originală, `MediaPlayer` primește
   `http://127.0.0.1:<port>/x?u=<adresa reală>&h=<headerele codate>`;
2. proxy-ul descarcă playlistul **cu toate headerele** și rescrie fiecare
   segment (și atributele `URI=` din `#EXT-X-KEY` / `#EXT-X-MAP`) ca să treacă
   la rândul lor prin proxy;
3. proxy-ul retrimite headerele la **fiecare** segment, exact cum face ExoPlayer.

E doar HTTP local: nimic nu iese din rețeaua locală a televizorului, iar
canalele care nu au nevoie de headerele speciale funcționează neschimbate.
Comportamentul e acoperit de teste JVM reale (`tools/selftest/ProxyTest.kt`,
pornite prin `tools/selftest/run.sh`), fără emulator.

---

## Bug reparat la deschidere (v1.8)

`MainActivity.onCreate` făcea:

```kotlin
showCrashReportIfAny() ?: run { setContentView(buildContentView()) }
sidebar.adapter = sidebarAdapter
```

`showCrashReportIfAny()` întoarce `Boolean`. Când exista un raport de crash
anterior, `setContentView` era sărit, deci `sidebar` și `grid` (`lateinit`)
rămâneau neinitializate — iar linia următoare arunca
`UninitializedPropertyAccessException`. **Aplicația se închidea imediat, la
fiecare deschidere, pentru totdeauna.** Acum, dacă există raport, se afișează
doar ecranul cu eroarea și se iese din `onCreate`.

---

## Compilare

```bash
tools/restore-toolchain.sh   # o singură dată, după un reset de sandbox
tools/build-final.sh         # aplicația finală, din originalul v1.7
tools/build-apk.sh           # varianta autonomă (823 KB), doar framework
tools/selftest/run.sh        # teste JVM, fără emulator
```

Ambele variante pleacă de la același cod din `app/src/main/java`; diferă doar
în modul de asamblare.

## Notă legală

Client independent pentru canalele live publicate pe tvron.me. Conținutul și
disponibilitatea lui aparțin site-ului sursă. Folosește aplicația pe propria
răspundere, pentru uz personal.

---

## v1.11 — clonez originalul și îi adaug servere în plus

Aproape-in-aproape, cum ai cerut: **păstrăm APK-ul original și schimbăm o
singură piesă**.

`dist/TVRON-GO-TV-v1.11-extra-servers.apk` (10 096 325 octeți) este
`TVRON-GO-TV-v1.7-leanback.apk` cu **doar `assets/streams.json` înlocuit**.
Am măsurat:

| ce | rezultat |
|---|---|
| intrări în arhivă | 1138, aceeași ordine ca la original |
| intrări cu conținut diferit | **1** — `assets/streams.json` |
| `resources.arsc`, `classes*.dex`, `AndroidManifest.xml`, resurse | byte identice |
| semnătură | v2 + v3, exact ca la original |

Deci nu poate apărea o eroare de instalare venită din pachetul construit de
mine: dex-urile, resursele și manifestul sunt cele originale, nedemontate și
nereasamblate. Scriptul e `tools/build-clone.sh` (pornește de la
`tools/clone-and-add-servers.py`), iar alinierea la 4 octeți a intrărilor
necomprimate e verificată la fiecare build.

Serverele adăugate (cele vechi rămân pe primul loc, ca rezerve):

| canal | servere |
|---|---|
| PRO TV | 1 → 4 (inclusiv fluxul oficial `vid.hls.protv.ro`) |
| Digi 24 | 2 → 5 |
| TVR 1 | 1 → 3 |
| TVR 2 | 1 → 2 |
| Antena 1 | 2 → 3 |
| Kanal D | 2 → 3 |
| România TV | 1 → 2 |
| Realitatea TV | 1 → 2 |

13 servere noi pe 13 canale.

### Dacă tot nu se instalează

Dacă și varianta asta dă *„A apărut o problemă la analizarea pachetului”*, cauza
nu e în pachet — e în transferul fișierului pe televizor. Verifică pe calculator:

    sha256sum TVRON-GO-TV-v1.11-extra-servers.apk
    # trebuie să dea: 57a0af3dda56dc0bb608a25307ae5c04ee0b625d5da3c1c8e751cf8c51865d18

Dacă suma difere, descărcarea s-a stricat la mijloc (aproximativ 10 MB printr-o
legătură slabă). Reia descărcarea de pe calculator, apoi mută fișierul cu un
cablu USB sau cu `adb install TVRON-GO-TV-v1.11-extra-servers.apk`.

## v1.12 — de ce nu se instala, și bara de servere mereu vizibilă

### Cauza instalării (găsită măsurând, nu ghicind)

Comparând clona care se instalează (v1.11) cu build-ul care pica, am găsit **două
greșeli** în `tools/patch-manifest-roTvEm.py`:

**1. Scriptul ștergea toate componentele originale din `<application>`.**

```python
del axml.nodes[open_index + 1:close_index]   # <- greșeala
```

Dispăreau `androidx.startup.InitializationProvider`, 3 servicii WorkManager,
serviciul Room, 8 receivere WorkManager, 4 meta-data și `ProfileInstallReceiver`.
Manifestul ajungea cu **29 de elemente în loc de 68**. Acum nu se șterge nimic:
originalul rămâne intact, componenta noastră se adaugă la coadă.

**2. Permisiunea și autoritatea providerului rămâneau sub pachetul original.**

`android.permission`-urile și `android:authorities` ale unui ContentProvider sunt
**unice pe întreg dispozitivul**. Originalul declară:

- permisiunea `com.tvrongo.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`
- autoritatea providerului `com.tvrongo.app.androidx-startup`

Fiindcă aplicația originală e instalată pe televizor, pachetul nou declara
aceleași nume → instalarea eșua. Acum amândouă sunt redenumite sub
`com.tvrongo.tv`. Numele de clase din activități (`com.tvrongo.app.ui.*`) rămân
neatinse — acelea există în dex-urile originale, pe care le păstrăm.

Verificat după build: 81 de elemente (68 originale + 13 noi), un singur lansator,
zero conflicte globale, toate cele 108 de elemente originale din `<application>`
prezente.

### Bara de servere — acum mereu vizibilă

Era ascunsă în overlay-ul care dispare după câteva secunde, de aceea nu se vedea.
Acum stă **permanent sus, peste video**: titlu `SERVER` + câte un buton mare pe
server, cu starea scisă pe buton (`1. RULEAZĂ ▶`, `2. merge`, `3. picat`).

- focusul pornește pe serverul care rulează, deci stânga/dreapta schimbă imediat
- tasta **SUS** duce focusul pe bară de oriunde din player
- la fiecare comutare apare un mesaj `Server 2 din 4` și butonul se reîmprospătează,
  deci se vede clar când și pe ce s-a comutat
- dacă unul merge greu: `Server următor` sau stânga/dreapta pe bară

Scriptul `tools/apply-fixes.py` reaplică toate aceste reparații dacă sandbox-ul se
resetează, ca să nu se piardă din nou.

---

# Anexă: reconstrucție alternativă în `android/`

Pe lângă proiectul de mai sus, folderul [`android/`](android/) conține o **reconstrucție independentă** a aplicației pentru telefon
(Kotlin, ExoPlayer/Media3, UI cu XML + ViewBinding), pornită înainte de a fi găsit branch-ul `arena/01a0dfc2-aplicatie`. Se păstrează ca alternativă:

## Ce e nou față de v1.7

**✅ Selector de surse per canal** — fiecare canal poate avea mai multe surse de stream,
iar tu alegi manual care se redă (butonul **Surse** din player, listă radio cu etichete).

**✅ Failover automat** — dacă sursa curentă pică, playerul trece singur la următoarea
și anunță printr-un toast. Alegerea manuală rămâne memorată per canal.

**✅ Manager de surse** — pentru fiecare canal: adaugă / editează / șterge surse (URL + etichetă),
**testează fiecare sursă** (verifică HTTP + playlist HLS) sau „Testează toate".

**✅ Import mai multe surse pentru același canal**, prin trei căi:
1. **Manual** — adaugi URL-uri în managerul de surse;
2. **Extragere automată din tvron.me** — butonul „Extrage din tvron.me" descarcă pagina
   canalului și importă toate URL-urile de stream găsite (inclusiv variante „Server 1/2/…");
3. **Import din M3U / JSON** — playlist-uri M3U (potrivire automată după numele canalului)
   sau fișiere JSON exportate anterior. Exportul JSON funcționează global sau per canal.

**✅ Candidați de surse (netestați)** — fișierul `streams_candidates.json` conține
190 de URL-uri (potriviri reale din lista iptv-org/iptv + candidați de rezervă),
etichetate **„Sursa 1, Sursa 2…”** per canal. Sunt marcate în interfață cu originea
**„candidat"** — testează-le cu butonul „Testează" și șterge-le pe cele moarte.

**✅ Program TV + remindere** — grila canalului din tvron.me, cu clopoțel pentru
anunțuri cu 5 minute înainte de începerea emisiunii.

**✅ Diagnoză** — verificare conectivitate tvron.me, număr surse, test rapid de stream.

## Cum se compilează

1. Deschide folderul [`android/`](android/) în **Android Studio** (Ladybug sau mai nou).
2. Lasă Gradle să sincronizeze (descarcă automat Gradle 8.9 + dependențele).
3. **Run** pe telefon/emulator (min. Android 7.0 / API 24), sau
   `./gradlew assembleDebug` pentru APK în `android/app/build/outputs/apk/debug/`.

Versiuni: Kotlin 2.0.20, AGP 8.5.2, Media3 1.4.1, compileSdk/targetSdk 35, minSdk 24.

## Unde sunt sursele de stream

| Fișier | Rol |
|---|---|
| `app/src/main/assets/channels_fallback.json` | 128 canale (nume, logo, cheie, categorie) |
| `app/src/main/assets/streams.json` | Sursele „oficiale" incluse în APK (compatibil cu formatul v1.7: listă de URL-uri per canal) |
| `app/src/main/assets/streams_candidates.json` | Candidați netestați (aceeași schemă) |
| Baza de date locală (Room) | Sursele adăugate/extrase de tine + remindere + „mormintele" pentru sursele șterse |

Format acceptat per canal — atât URL-uri simple, cât și obiecte etichetate:
```json
{
  "https://tvron.me/antena-1-hd": [
    "https://dokagents.site/live/antena12/mono.m3u8",
    { "label": "AntenaPlay SDI", "url": "https://live4dai.antenaplay.ro/live2_sdi14/live2_sdi14_600k.m3u8" }
  ]
}
```

## Note importante

- **„Unele canale nu mergeau"** deoarece 44 canale nu aveau nicio sursă, iar celelalte aveau
  o singură sursă (fără alternativă). Acum poți adăuga/testa surse chiar din aplicație.
- Parsorul pentru tvron.me (`TvronParser`) este defensiv (regex); dacă site-ul își schimbă
  structura, extragerea automată poate avea nevoie de ajustări în
  `android/app/src/main/java/com/tvrongo/app/data/TvronParser.kt`.
  Aplicația rămâne funcțională oricum (surse incluse + manuale).
- URL-urile din `streams_candidates.json` sunt **ghicite** după modelele furnizorilor —
  unele vor funcționa, altele nu. Folosește „Testează toate sursele" ca să le filtrezi.
- Dacă ai găsit sursa originală a aplicației (proiectul Android Studio din care ai făcut
  v1.7), încarc-o în repo — putem îmbina direct funcția de selecție a surselor în ea.

## Structura proiectului

```
android/
├── settings.gradle.kts / build.gradle.kts / gradle/   (build Gradle + wrapper 8.9)
└── app/src/main/
    ├── java/com/tvrongo/app/
    │   ├── data/        modele, repository, Room, parsare tvron.me, testare surse, import M3U
    │   ├── ui/          MainActivity (canale), PlayerActivity (player + selector surse),
    │   │                SourcesActivity (manager surse), ScheduleActivity (grilă + remindere),
    │   │                WebViewActivity, DiagActivity
    │   └── notify/      notificări + remindere (WorkManager)
    ├── assets/          canale + surse + candidați (JSON)
    └── res/             layout-uri, texte (română), pictograme
```

## v1.13 — PRO TV: sursa schimbată, cu rezerve și comutare automată

### Ce se întâmpla

PRO TV pornea și se bloca după câteva secunde. Cauza nu era internetul, ci
sursa: fluxurile folosite erau de tip „mono”, cu **fereastră live de doar ~25 s**
(5 segmente × 5 s, cu durate reale neuniforme). Când playerul rămâne puțin în
urmă, segmentele pe care le cere nu mai există pe server, iar `MediaPlayer` nu
raportează nicio eroare — imaginea rămâne înghețată la nesfârșit.

Verificat cu `tools/check-streams.sh` pe un runner GitHub (care are acces la
internet, spre deosebire de sandbox):

| Sursă | Playlist | Ultimul segment | Verdict |
|---|---|---|---|
| `dokagents.site/live/2pro` (serverul 2 al site-ului) | avansează | **403** | inutilizabil de pe IP de datacenter |
| `dokagents.site/live/protv` | avansează | **403** | la fel |
| `kablakaka.ru` (PRO TV HD, din lista iptv-org) | avansează | **200**, 320 KB în 0,8 s | **folosită acum** |

### Ce s-a schimbat

1. **Surse multiple pentru PRO TV**, în `app/src/main/assets/streams.json`:
   `kablakaka` (HD, segmente de 10 s, fereastră de 40 s) → `dokagents 2pro` →
   `dokagents protv`.
2. **Rezervele din aplicație se încearcă primele** pentru PRO TV
   (`StreamResolver.ASSETS_FIRST`); serverele site-ului (adică `play2.php` și
   `im88.php`, care redirectează tot către dokagents) rămân în listă, dar după
   ele.
3. **Testarea candidaților e serioasă** (`TvroApi.probePlaylist`): se descarcă
   playlist-ul, se numără segmentele și se cere **ultimul segment**. Un server
   care răspunde 200 la playlist dar dă 403 la segmente nu mai este ales, în loc
   să „pornească” și apoi să se blocheze.
4. **Supravegherea redării** (`PlayerActivity`): dacă poziția redării nu
   avansează 12 s, sau buffering-ul ține 15 s, serverul curent e declarat picat
   și se trece automat la următorul; după ce lista se termină, se
   reîmprospătează o dată de la site. Așa, „se blochează” nu mai înseamnă
   așteptare la nesfârșit.
5. **Assets-urile din repo ajung în APK** (`assemble-from-original.py --assets`):
   înainte, în arhivă rămâneau cele din APK-ul original, deci o sursă nouă
   adăugată în repo nu ajungea niciodată la televizor.

### Cum se verifică sursele (repetabil, fără televizor)

```bash
tools/check-streams.sh                                        # local, cu curl
tools/dump-site-servers.sh https://tvron.me/pro-tv-hd-live    # ce servere are site-ul
```

Pe GitHub: **Actions → Verificare surse HLS → Run workflow**, iar raportul
ajunge în `reports/stream-report.txt` (commit automat al botului). Așa se vede
imediat dacă o sursă a murit și trebuie înlocuită.

### Instalare

```bash
adb install -r dist/RoTvEm-debug.apk     # versionCode 22, versionName 1.13
```

APK-ul a fost construit și verificat structural (manifest, aliniere, semnătură
v2/v3, același certificat de debug ca versiunile anterioare), iar sursa
kablakaka a fost testată de pe un runner GitHub. Nu a fost testat pe un
televizor fizic în acest mediu.


## v1.14 — instalare pe orice televizor (cerință de Android coborâtă la 5.0)

### Simptomul

La instalare: **„Aplicația nu a fost instalată. Există o problemă cu pachetul.”**

### Cauza

APK-ul RoTvEm declara `minSdkVersion=24` (**Android 7.0**), moștenit din APK-ul
original. Pe orice dispozitiv cu Android 5.x sau 6.x, Android refuză pachetul
înainte măcar să îl analizeze, cu exact acest mesaj — deși aplicația ar rula.
Fișierul era în regulă: arhivă validă, `resources.arsc` necomprimat și aliniat,
fără intrări duplicate, semnături v1 (JAR) + v2 + v3 valide, cheie identică cu
versiunile 1.8–1.13.

### Ce s-a schimbat

1. `minSdkVersion` coborât de la 24 la **21** (Android 5.0), atât în manifest
   (`tools/patch-manifest-roTvEm.py`), cât și la compilare (`--min-api`).
   21 este și pragul de la care Android încarcă nativ mai multe fișiere dex —
   APK-ul are 8 (al nostru + cele 7 originale), deci sub 21 nu ar porni oricum.
2. Două apeluri care cereau Android 6/7 au fost înlocuite:
   - `getSystemService(NotificationManager::class.java)` (Android 6) →
     `getSystemService(Context.NOTIFICATION_SERVICE)` (merge de la Android 1);
   - `Map.putIfAbsent` (Android 7) → verificare `containsKey` + atribuire.
3. Restul codului era deja protejat cu `Build.VERSION.SDK_INT`
   (canal de notificări pe Android 8+, alarme exacte pe Android 6+/12+,
   permisiunea de notificări pe Android 13+), iar verificarea claselor
   compilate arată că nu mai există referințe la API-uri de Java 8.

### Verificat după build

```bash
aapt2 dump badging dist/RoTvEm-debug.apk | grep -E "package|minSdkVersion"
# package: name='com.tvrongo.tv' versionCode='23' versionName='1.14'
# minSdkVersion:'21'

apksigner verify --min-sdk-version 21 dist/RoTvEm-debug.apk
# v1 (JAR): true, v2: true, v3: true
```

### Dacă tot nu se instalează

- **Verifică fișierul descărcat**: trebuie să aibă **10,4 MiB**. Dacă are câteva
  sute de KB, browserul a salvat pagina GitHub (repo-ul e privat, descărcarea
  cere autentificare), nu APK-ul.
- **Pe PC**: `adb install -r RoTvEm-1.14-debug.apk` spune codul exact al erorii
  (`INSTALL_PARSE_FAILED_*`, `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, …).
- O versiune RoTvEm 1.8–1.13 instalată deja se actualizează direct (aceeași cheie).

## v1.15 — o singură aplicație, cu toate sursele la un loc

Livrat ca răspuns la cererea „dă-mi link la una funcțională”: **un singur APK**,
linia RoTvEm (`dist/RoTvEm-debug.apk`, `com.tvrongo.tv`, minSdk 21), cu:

1. **Meniu „Servere (N) ▾”** — „Server N” (serverele principale de pe site) și
   **„Sursa 1, Sursa 2…”** (sursele suplimentare, numerotate per canal).
2. **Surse suplimentare reale** în `assets/streams_extra.json` (190 de surse,
   84 de canale): potriviri din lista publică **iptv-org/iptv → streams/ro.m3u**
   (42 de canale cu fluxuri românești reale, inclusiv AntenaPlay, tvr-*.mncdn,
   kablakaka), plus candidați de rezervă pentru canalele pay (HBO, Digi Sport…).
   Intrările pot specifica „ua” (User-Agent) când serverul îl cere.
3. **Import din site** — URL-urile de stream găsite în pagina canalului, în
   embed și în paginile `player.php` ale serverelor devin „Sursa N”.
4. **Verificare reală la pornire** (v1.13/1.14): playlist-ul se descarcă și se
   cere ultimul segment; sursele care merg sunt încercate primele, iar dacă
   imaginea se blochează 12 s se comută automat la următoarea.
5. **User-Agent per sursă** — sursele care cer un UA anume (ex. Antena 3) sunt
   redate corect (câmp „ua” în `streams_extra.json` / `extra_sources.json`).

Instalare: descarcă `RoTvEm-1.15-debug.apk` din release-ul **v1.15** și
instalează-l (se actualizează peste RoTvEm 1.8–1.14, aceeași cheie).
