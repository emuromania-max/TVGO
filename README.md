# TVGO — TVRON GO (reconstrucție sursă + selecție de surse)

Acest repo conținea doar APK-ul `TVRON-GO-v1.7-debug.apk` (singurul commit de pe `main`),
fără cod sursă. În folderul [`android/`](android/) se găsește **proiectul Android reconstruit**
(Kotlin, ExoPlayer/Media3), cu funcționalitate nouă:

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
126 de URL-uri probabile pentru canalele care nu aveau surse (generate după modelele
furnizorilor deja cunoscuți: `dokagents.site`, `akamed.site` etc.). Sunt marcate în
interfață ca **„candidat"** — testează-le cu butonul „Testează" și șterge-le pe cele moarte.
Cu acestea, **87 din 128 canale au acum cel puțin 2 surse posibile** (înainte: 5).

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
