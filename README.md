# TVRomania

Aplicație Android pentru televizoare și telefoane, construită pornind de la aplicația originală TVRON-GO, cu interfața TV confirmată de utilizator, pictogramă în tricolor și banner pentru Android TV.

## Instalare

APK-ul de instalat este **[dist/TVRomania.apk](dist/TVRomania.apk)**. Necesită Android 7.0 (API 24) sau mai nou. Pachetul rămâne `com.tvrongo.tvgotv`; versiunea 1.1 are codul 2 și aceeași semnătură ca aplicația TVGO TV 1.0, pentru a permite actualizarea peste aceasta fără dezinstalare. Actualizarea depinde și de politica dispozitivului și de semnătura aplicației instalate.

Interfața păstrează sursele S1, S2 etc. în bara playerului, comutarea automată și afișarea pe tot ecranul. În ecran complet, Enter deschide lista de canale, Sus selectează sursele, iar Înapoi revine la programe. Sursele și programele sunt actualizate/verificate la pornire, când serviciile sunt disponibile; verificarea unei surse nu garantează că un flux va continua să funcționeze.

## Ce conține proiectul

- `dist/TVRomania.apk` — singurul APK final de instalat.
- `vendor/tvron-original.zip` — arhiva APK originală nemodificată, păstrată **doar ca intrare pentru build**. Conține codul și resursele moștenite, inclusiv părți ale playerului. Nu este un alt produs final.
- `tools/tv-variant/` — sursele Java editabile ale interfeței, playerului TV, programului și actualizării surselor; `branding.py` este sursa editabilă pentru pictogramele tricolore și banner.
- `tools/original-player/` — extensiile editabile pentru redare, proxy și verificarea serverelor, plus testele lor.
- `assets/` — catalogul local de canale și surse; poate fi editat.
- `tools/build-tv-variant.sh`, `tools/original_patch.py`, `tools/axml.py` și celelalte utilitare Python — construiesc APK-ul prin modificarea controlată a bazei și introducerea extensiilor compilate.

**Limitare importantă:** acesta nu este un proiect Android Studio complet, cu tot codul original editabil. O parte din aplicația originală există numai compilată în arhiva din `vendor/`. Interfața și extensiile enumerate mai sus pot fi modificate, dar modificarea codului moștenit necesită o abordare suplimentară. Fișierele vechi eliminate din versiunea curentă rămân în istoricul Git; istoricul nu a fost rescris.

## Reconstruire (Linux x86_64)

Sunt necesare Bash, Python 3, `curl`, `tar` și `sha256sum`. Pentru a instala JDK, compilatorul Java, Android SDK, D8, aapt2, apksigner, Kotlin (folosit la teste) și cheia de debug în `~/toolchain`:

```bash
bash tools/restore-toolchain.sh
bash tools/build-tv-variant.sh
```

Rezultatul este `dist/TVRomania.apk`. Variabila `TOOLCHAIN` poate schimba directorul uneltelor. Scriptul verifică SHA-256 al bazei și refuză un APK cu alt certificat, pentru a proteja compatibilitatea actualizării. Build-ul folosește cheia de debug furnizată de pachetul public de unelte, **nu o cheie privată de producție**. Oricine are aceeași cheie poate semna aplicații cu această identitate; pentru o distribuție sigură este necesară o cheie proprie, dar schimbarea ei va împiedica actualizarea directă a instalărilor existente.

Identitatea certificatului de debug a versiunii publicate (SHA-256):
`483f475dbcbac2caf73cfe0bf639a73cbceb16c4f39245babc048daec3c0fbf1`.

## Teste offline

După instalarea uneltelor și reconstruire:

```bash
bash tools/original-player/test.sh
bash tools/tv-variant/test.sh
source tools/env.sh
python3 tools/tv-variant/test-apk.py
"$JAVA_HOME/bin/java" -jar "$APKSIGNER" verify --verbose --print-certs dist/TVRomania.apk
```

Testele acoperă parsing, proxy, eșecuri de redare, resursele și structura APK-ului. Ele nu înlocuiesc testarea efectivă pe telefon/televizor și nu confirmă disponibilitatea în timp real a fluxurilor. La modificarea interfeței sau a comportamentului playerului, verifică aplicația și pe dispozitive reale.
