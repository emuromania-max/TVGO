# TVRON GO TV

Client Android TV pentru canalele românești live publicate pe **tvron.me**.
Scris de la zero în Kotlin, cu interfață optimizată pentru telecomandă
(10-foot UI), player HLS cu comutare automată între servere, grilă de program
cu amintiri și un ecran de diagnostică a conexiunii.

> Aceasta este o variantă **nouă**, distinctă de aplicația originală pentru
> telefon (`TVRON-GO-v1.7-debug.apk`, păstrată la rădăcina repo-ului):
> altă interfață, alt pachet (`com.tvrongo.tv`), navigare doar cu D-pad.

---

## Ce face

| Ecran | Descriere |
|---|---|
| **Canale** (`MainActivity`) | Canale grupate pe categorii, cu rânduri orizontale. Sus/jos între categorii, stânga/dreapta între canale. Căutare, reîmprospătare, ceas live. |
| **Player** (`PlayerActivity`) | ExoPlayer/Media3, HLS, fullscreen, comutare automată pe serverul următor când fluxul pică, Picture-in-Picture, control prin tastele media ale telecomenzii. |
| **Ghid TV** (`GuideActivity`) | Grila de program a canalului, badge „ACUM", clopoțel care programează o notificare la începerea emisiunii. |
| **Diagnostică** (`DiagnosticsActivity`) | 7 teste care urmăresc drumul unui flux: rețea → pagină principală → categorie → canal → embed player → servere → date reale. |
| **Web fallback** (`WebFallbackActivity`) | Deschide playerul web al site-ului când niciun server de flux nu răspunde. |

Catalogul include **128 de canale** în 9 categorii (generale, știri, sport,
filme, copii, documentare, muzică, lifestyle) și funcționează **și offline**,
prin datele din `app/src/main/assets/`.

---

## Optimizări pentru Android TV

* Manifest: `android.software.leanback` + `LEANBACK_LAUNCHER`, banner 320×180,
  `touchscreen` declarat ca nefiind necesar.
* Interfață 10-foot: text ≥ 15sp, carduri mari (132×168dp), margini sigure de
  48dp/27dp pentru overscan-ul televizoarelor, contrast pe fundal închis.
* Navigare completă cu telecomanda: sus/jos între categorii, stânga/dreapta
  între canale, focus vizibil (cardul crește la focus), `itemAnimator` dezactivat
  ca focusul să nu sară.
* Taste speciale: `MENU`/`SEARCH` → căutare, `GUIDE`/`BOOKMARK` → grila canalului
  focusat, `BACK` în player → ascunde controalele înainte să iasă.
* Player cu `MediaSession` (tastele play/pauză/forward de pe telecomandă),
  ecran ținut aprins, PiP la apăsarea Home.
* `targetSdk 34`, `minSdk 24` (rulează și pe TV box-uri mai vechi).

---

## Cum se rezolvă un flux

1. `AssetsCatalog` dă lista de canale și fluxurile HLS cunoscute.
2. `ChannelRepository.loadCatalog()` încearcă să reîmprospăteze lista de pe
   paginile `https://tvron.me/category/<categorie>` și adaugă ce e nou.
3. La redare, `StreamResolver`:
   * descarcă pagina canalului și extrage `embed_player.php?id=…`,
   * descarcă pagina de embed și extrage array-ul JS `serversData`,
   * adaugă ca rezervă fluxurile din `assets/streams.json`,
   * testează rapid fiecare link (primele 4 KB) și îl pune primul pe cel care
     chiar răspunde.
4. `PlayerActivity` redă primul candidat; la eroare trece automat la următorul
   (`tryNextServer`), iar dacă toate pică oferă playerul web.

Headerele `Referer`, `User-Agent` și `X-Device-Referer` sunt trimise pentru că
serverele de flux verifică originea cererii.

---

## Structura codului

```
app/src/main/java/com/tvrongo/tv/
├── TvroApplication.kt      Application + service locator (AppGraph)
├── data/
│   ├── Models.kt           Channel, Category, ServerOption, StreamCandidate, ProgramItem…
│   ├── AssetsCatalog.kt    catalogul din assets (funcționează offline)
│   ├── TvroApi.kt          OkHttp: pagini + testare rapidă a fluxurilor
│   ├── TvronParser.kt      embed id, serversData, grilă, canale din HTML
│   ├── StreamResolver.kt   lista ordonată de candidați de redare
│   └── ChannelRepository.kt catalog + detalii canal
├── db/                     Room: amintirile programate
├── notify/                 NotificationHelper, ReminderWorker, ReminderManager
└── ui/
    ├── MainActivity.kt     rânduri de canale pe categorii
    ├── RowsAdapter.kt / ChannelCardAdapter.kt
    ├── PlayerActivity.kt   ExoPlayer + fallback servere + PiP
    ├── GuideActivity.kt / GuideAdapter.kt
    ├── DiagnosticsActivity.kt / DiagnosticsAdapter.kt
    └── WebFallbackActivity.kt
```

---

## Build

**Ce ai nevoie:** Android Studio (Ladybug sau mai nou), JDK 17, Android SDK 34.

```bash
# 1. clonează repo-ul și deschide folderul în Android Studio
#    (Studio generează singur gradle/wrapper/gradle-wrapper.jar la prima sincronizare)

# 2. sau, din linia de comandă, dacă ai Gradle instalat:
gradle wrapper --gradle-version 8.7
./gradlew assembleDebug        # APK debug
./gradlew installDebug         # instalează pe TV/telefon conectat
```

APK-ul rezultat se află în `app/build/outputs/apk/debug/`.

**Pentru distribuție** (`release`): adaugă în `app/build.gradle.kts` un
`signingConfig` cu cheia ta și rulează `./gradlew assembleRelease`.
Build-ul de release are deja R8 + shrinkResources activate.

> Notă: `gradle/wrapper/gradle-wrapper.jar` nu este inclus în repo (fișier
> binar); Android Studio îl creează la prima sincronizare, sau rulează
> `gradle wrapper --gradle-version 8.7`.

> Notă 2: player-ul folosește API-uri marcate `@UnstableApi` în Media3
> (ExoPlayer, `PlayerView`, `HlsMediaSource`), anotate cu
> `@androidx.annotation.OptIn(UnstableApi::class)`. Dacă toolchain-ul tău cere
> varianta Kotlin, înlocuiește-o cu `@kotlin.OptIn(UnstableApi::class)` în
> `ui/PlayerActivity.kt`.

---

## Tehnologii

Kotlin · Coroutines · OkHttp · Media3/ExoPlayer (HLS) · Room · WorkManager ·
Coil · Material Components · ViewBinding · RecyclerView

---

## Notă legală

Aplicația este un **client independent** care redă fluxuri publice de pe
tvron.me. Conținutul aparține site-ului și surselor lui. Folosește-o pe propria
răspundere, pentru uz personal.
