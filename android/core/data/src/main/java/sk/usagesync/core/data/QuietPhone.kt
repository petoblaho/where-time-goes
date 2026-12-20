package sk.usagesync.core.data

import android.content.Context

/** A change to the phone that is made once and then keeps working on its own. */
enum class QuietStep {
    /** The screen turns grey in the evening (Bedtime mode). */
    GREY_EVENINGS,

    /** Notifications of the most-opened app are off. */
    NOTIFICATIONS_OFF,

    /** The most-opened app is no longer on the home screen. */
    OFF_HOME_SCREEN,
}

/**
 * Which [QuietStep]s the person says they made, in plain preferences: a note to themselves,
 * with no usage numbers in it. The app can't see the phone's settings, so it only knows this.
 */
class QuietPhonePreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("habits", Context.MODE_PRIVATE)

    /**
     * The steps marked as done, each with the package it was done for; empty for a step that
     * isn't about an app. A step done for another app than today's is open again.
     */
    fun done(): Map<QuietStep, String> = buildMap {
        QuietStep.entries.forEach { step -> prefs.getString(key(step), null)?.let { put(step, it) } }
    }

    /** Marks [step] as done for [pkg] ("" without an app); null opens it again. Throws if it can't be written. */
    fun mark(step: QuietStep, pkg: String?) {
        val edit = prefs.edit()
        if (pkg == null) edit.remove(key(step)) else edit.putString(key(step), pkg)
        check(edit.commit()) { "Couldn't save that" }
    }

    private fun key(step: QuietStep) = "quiet_" + step.name.lowercase()
}
