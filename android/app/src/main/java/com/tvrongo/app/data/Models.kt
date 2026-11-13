package com.tvrongo.app.data

/** Un canal TV din grilă. */
data class Channel(
    val n: String,   // nume (ex. "TVR 1")
    val l: String,   // logo (URL)
    val u: String,   // cheie canal = pagina tvron.me (ex. "https://tvron.me/ch-tvr-1-hd-live")
    val c: String    // categorie (tv-generale, stiri, sport, ...)
)

/** De unde provine o sursă de stream. */
enum class SourceOrigin {
    BUNDLED,    // din assets/streams.json (inclus în APK)
    CANDIDATE,  // din assets/streams_candidates.json (ghicit după modelele furnizorilor — netestat)
    USER,       // adăugată manual de utilizator
    EXTRACTED   // extrasă automat din pagina tvron.me
}

/** O sursă de redare pentru un canal — una dintre cele selectabile. */
data class StreamSource(
    val label: String,
    val url: String,
    val origin: SourceOrigin
)

/** Un program din grila TV. */
data class ProgramItem(
    val time: String,        // "20:00"
    val title: String,
    val startEpochMs: Long?  // începutul programului (calculat local), dacă se poate
)

/** Rezultatul testării unei surse. */
data class TestResult(
    val ok: Boolean,
    val latencyMs: Long,
    val message: String
)
