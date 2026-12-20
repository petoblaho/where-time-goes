package sk.usagesync.core.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/**
 * What an app is for, like Digital Wellbeing's categories. Close to Android's own
 * `ApplicationInfo.CATEGORY_*`, plus Communication and Browsing, which Android doesn't have
 * but which hold a large part of most people's screen time.
 */
enum class AppCategory(val label: String) {
    SOCIAL("Social"),
    COMMUNICATION("Communication"),
    VIDEO("Video"),
    MUSIC_AUDIO("Music & audio"),
    GAMES("Games"),
    PHOTOS("Photos"),
    NEWS("News & reading"),
    MAPS("Maps & travel"),
    PRODUCTIVITY("Productivity"),
    BROWSING("Browsing"),
    OTHER("Other"),
    ;

    companion object {
        /** The category an app declares in its manifest (`android:appCategory`), else [OTHER]. */
        fun fromDeclared(category: Int): AppCategory = when (category) {
            ApplicationInfo.CATEGORY_GAME -> GAMES
            ApplicationInfo.CATEGORY_AUDIO -> MUSIC_AUDIO
            ApplicationInfo.CATEGORY_IMAGE -> PHOTOS
            ApplicationInfo.CATEGORY_SOCIAL -> SOCIAL
            ApplicationInfo.CATEGORY_NEWS -> NEWS
            ApplicationInfo.CATEGORY_MAPS -> MAPS
            ApplicationInfo.CATEGORY_PRODUCTIVITY -> PRODUCTIVITY
            ApplicationInfo.CATEGORY_VIDEO -> VIDEO
            else -> OTHER // undefined, accessibility, and categories added after this was written
        }

        /**
         * The user's own choice first, then [KNOWN_APPS] (messengers and browsers mostly declare
         * nothing, or Social), then what the app declares.
         */
        fun resolve(pkg: String, declared: Int?, chosen: AppCategory?): AppCategory =
            chosen ?: KNOWN_APPS[pkg] ?: declared?.let(::fromDeclared) ?: OTHER

        /** Well-known apps whose declared category is missing or misleading. */
        val KNOWN_APPS: Map<String, AppCategory> = buildMap {
            listOf(
                "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.thoughtcrime.securesms",
                "com.facebook.orca", "com.viber.voip", "com.discord", "com.Slack", "com.microsoft.teams",
                "com.google.android.apps.messaging", "com.samsung.android.messaging", "com.google.android.gm",
                "com.samsung.android.email.provider", "com.microsoft.office.outlook", "com.google.android.dialer",
                "com.samsung.android.dialer", "com.google.android.apps.tachyon", "us.zoom.videomeetings",
                "com.skype.raider", "com.snapchat.android",
            ).forEach { put(it, COMMUNICATION) }
            listOf(
                "com.facebook.katana", "com.instagram.android", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
                "com.twitter.android", "com.reddit.frontpage", "com.linkedin.android", "com.pinterest",
                "com.instagram.barcelona", "xyz.blueskyweb.app", "org.joinmastodon.android", "com.tumblr",
            ).forEach { put(it, SOCIAL) }
            listOf(
                "com.google.android.youtube", "com.netflix.mediaclient", "com.disney.disneyplus", "com.amazon.avod.thirdpartyclient",
                "com.hbo.hbonow", "com.google.android.apps.youtube.kids", "tv.twitch.android.app", "com.max.android",
            ).forEach { put(it, VIDEO) }
            listOf(
                "com.spotify.music", "com.google.android.apps.youtube.music", "com.apple.android.music",
                "com.amazon.mp3", "deezer.android.app", "com.google.android.apps.podcasts", "com.audible.application",
            ).forEach { put(it, MUSIC_AUDIO) }
            listOf(
                "com.android.chrome", "com.sec.android.app.sbrowser", "org.mozilla.firefox", "com.brave.browser",
                "com.microsoft.emmx", "com.opera.browser", "com.duckduckgo.mobile.android", "com.vivaldi.browser",
                "com.google.android.googlequicksearchbox",
            ).forEach { put(it, BROWSING) }
            listOf("com.google.android.apps.maps", "com.waze").forEach { put(it, MAPS) }
            listOf("com.google.android.apps.photos", "com.sec.android.gallery3d").forEach { put(it, PHOTOS) }
            listOf(
                "com.google.android.calendar", "com.google.android.keep", "com.google.android.apps.docs",
                "com.google.android.apps.docs.editors.docs", "com.google.android.apps.docs.editors.sheets",
                "com.notion.id", "com.anthropic.claude", "com.openai.chatgpt", "com.todoist",
                "com.microsoft.office.word", "com.microsoft.office.excel", "com.samsung.android.app.notes",
            ).forEach { put(it, PRODUCTIVITY) }
        }
    }
}

/**
 * Each app's [AppCategory]: the user's own choice, kept in plain preferences, or what the app
 * declares on this phone. Nothing is stored in the usage database, so a change applies to all
 * of history at once.
 */
class AppCategories(context: Context) {

    private val pm = context.applicationContext.packageManager
    private val prefs = context.applicationContext.getSharedPreferences("categories", Context.MODE_PRIVATE)

    fun categoryOf(pkg: String): AppCategory = AppCategory.resolve(pkg, declared(pkg), chosen(pkg))

    /** What the app would be without the user's choice. */
    fun automatic(pkg: String): AppCategory = AppCategory.resolve(pkg, declared(pkg), chosen = null)

    /** The user's own choice, or null to go by the app. */
    fun chosen(pkg: String): AppCategory? =
        prefs.getString(pkg, null)?.let { name -> AppCategory.entries.find { it.name == name } }

    /** Saves the user's choice; null goes back to automatic. Throws if it can't be written. */
    fun choose(pkg: String, category: AppCategory?) {
        val edit = prefs.edit()
        if (category == null) edit.remove(pkg) else edit.putString(pkg, category.name)
        check(edit.commit()) { "Couldn't save the category" }
    }

    /** Null for an app that is no longer installed. */
    private fun declared(pkg: String): Int? = try {
        pm.getApplicationInfo(pkg, 0).category
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}
