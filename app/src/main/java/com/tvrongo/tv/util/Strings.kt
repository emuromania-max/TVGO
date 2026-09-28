package com.tvrongo.tv.util

/**
 * Textele afișate în interfață.
 *
 * Aplicația finală pornește de la APK-ul original TVRON GO v1.7 și folosește
 * tabela lui de resurse (`resources.arsc`), ca să aibă aceleași resurse și
 * aceeași biblioteci. Ca să nu depindem de resurse proprii — care ar fi
 * trebuit adăugate în arsc-ul originalului — textele stau aici, în cod.
 */
object Strings {

    const val APP_NAME = "RoTvEm"
    const val APP_TAGLINE = "Canale românești live, pe telecomandă"

    // ------------------------------------------------------------- principal
    const val CATEGORIES = "Categorii"
    const val FAVORITES = "Favorite"
    const val REFRESH = "Reîmprospătează"
    const val GUIDE = "Ghid TV"
    const val DIAGNOSTICS = "Diagnostică"
    const val LOADING_CHANNELS = "Se încarcă canalele…"
    const val LOAD_FAILED =
        "Nu s-au putut încărca canalele.\nVerifică conexiunea la internet și încearcă din nou."
    const val NO_RESULTS = "Niciun canal în această categorie."
    const val NO_FAVORITES_YET =
        "Nu ai încă canale favorite. Ține apăsat OK pe un canal ca să-l adaugi."
    const val FAVORITE_ADDED = "Adăugat la favorite"
    const val FAVORITE_REMOVED = "Scos din favorite"
    const val SELECT_CHANNEL_FIRST = "Mai întâi alege un canal din grilă."

    // ---------------------------------------------------------------- player
    const val RESOLVING_STREAM = "Se caută fluxul live…"
    const val BUFFERING = "Se încarcă imaginea…"
    const val STREAM_FAILED_ALL =
        "Niciun server nu a răspuns. Poți încerca playerul web al site-ului."
    const val STREAM_STALLED = "Fluxul s-a blocat; încerc alt server…"
    const val RETRYING_SERVERS = "Reîmprospătez lista de servere…"
    const val OPEN_WEB_PLAYER = "Deschide playerul web"
    const val CHANGE_SERVER = "Schimbă serverul"
    const val CHANNEL_UNAVAILABLE = "Canalul nu răspunde în momentul acesta."
    const val STREAM_PROBLEM = "Problemă cu fluxul"
    const val LIVE_BADGE = "LIVE"

    // ---------------------------------------------------------- ghid/amintiri
    const val GUIDE_TITLE = "Grila de program"
    const val LOADING_PROGRAMS = "Se încarcă grila de program…"
    const val NO_SCHEDULE = "Grila de program nu este disponibilă acum."
    const val NOW_BADGE = "ACUM"
    const val REMINDER_OFF = "Activează amintirea"
    const val REMINDER_ON = "Amintire programată"
    const val REMINDER_CANCELLED = "Amintire anulată"
    const val NOTIFICATION_CHANNEL_REMINDERS = "Amintiri programe"
    const val NOTIFICATION_CHANNEL_DESCRIPTION =
        "Notificare când începe o emisiune pentru care ai programat o amintire."

    // ------------------------------------------------------------ diagnostică
    const val DIAGNOSTICS_RUNNING = "Se rulează testele…"
    const val DIAGNOSTICS_OK = "Toate testele au trecut. Fluxurile ar trebui să meargă."

    // ------------------------------------------------------------ web fallback
    const val LOADING = "Se încarcă…"

    // ----------------------------------------------------------------- altele
    const val DISCLAIMER =
        "Client independent pentru canalele live publicate pe tvron.me. " +
            "Folosește-l pe propria răspundere, pentru uz personal."

    // ------------------------------------------------------- texte cu valori
    fun categoryCount(count: Int): String = "$count canale"

    fun tryingServer(current: Int, total: Int): String =
        "Se încearcă serverul $current din $total…"

    fun programsCount(count: Int): String = "$count emisiuni"

    fun reminderSet(time: String, minutes: Int): String =
        "Amintire setată pentru ora $time (notificare cu ~$minutes min înainte)"

    fun notificationProgramStarting(title: String): String = "Începe acum: $title"

    fun diagnosticsFailures(count: Int): String =
        "$count teste au eșuat. Verifică internetul sau încearcă mai târziu."
}
