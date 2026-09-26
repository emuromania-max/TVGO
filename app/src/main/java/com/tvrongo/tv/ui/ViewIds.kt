package com.tvrongo.tv.ui

import android.view.View

/**
 * Id-uri generate la rulare pentru vederile create din cod.
 *
 * Navigarea cu D-pad are nevoie de id-uri stabile pentru
 * `nextFocusLeftId` / `nextFocusRightId`, iar în aplicație nu există
 * fișiere de layout — deci id-urile se alocă o singură dată, aici.
 */
object ViewIds {
    val categoryList: Int = View.generateViewId()
    val channelGrid: Int = View.generateViewId()
    val chipFavorites: Int = View.generateViewId()
    val chipRefresh: Int = View.generateViewId()
    val chipGuide: Int = View.generateViewId()
    val chipDiagnostics: Int = View.generateViewId()
    val playerControls: Int = View.generateViewId()
    val playerServerButton: Int = View.generateViewId()
    val playerWebButton: Int = View.generateViewId()
    val guideReminderButton: Int = View.generateViewId()
    val playerServerBar: Int = View.generateViewId()
}
