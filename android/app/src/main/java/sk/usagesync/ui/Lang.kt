package sk.usagesync.ui

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import sk.usagesync.core.data.AppCategory
import sk.usagesync.core.data.Category
import java.util.Locale

/**
 * The app speaks English and Slovak. Each text is written once in both, right where it is used:
 * `tr("Try again", "Skúsiť znova")`. The language is the process default locale, which Android
 * sets from the per-app language (Settings > Language, or the system's own per-app page) or else
 * from the phone's language; anything other than Slovak gets English.
 */
internal fun slovak(): Boolean = Locale.getDefault().language == "sk"

/** [en] or [sk], whichever language the app is in. */
internal fun tr(en: String, sk: String): String = if (slovak()) sk else en

/**
 * The word for [n] things, with English and Slovak plural forms: "1 app", "3 apps";
 * "1 aplikácia", "3 aplikácie", "5 aplikácií". Only the word; the caller writes the number.
 */
internal fun plural(n: Long, en1: String, enMany: String, sk1: String, sk2to4: String, skMany: String): String = when {
    !slovak() -> if (n == 1L) en1 else enMany
    n == 1L -> sk1
    n in 2L..4L -> sk2to4
    else -> skMany
}

internal fun plural(n: Int, en1: String, enMany: String, sk1: String, sk2to4: String, skMany: String): String =
    plural(n.toLong(), en1, enMany, sk1, sk2to4, skMany)

/** The language picked in Settings. [SYSTEM] follows the phone. */
enum class AppLanguage(val tag: String?) {
    SYSTEM(null),
    ENGLISH("en"),
    SLOVAK("sk"),
}

/**
 * Per-app language through Android's own setting (Android 13 and later), so it is the same
 * choice as in the system's per-app language page and survives updates. Older Android has no
 * per-app language: the app follows the phone and Settings doesn't offer the choice.
 */
internal object AppLanguages {
    val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun current(context: Context): AppLanguage {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return AppLanguage.SYSTEM
        // Read from Android's own setting; if that fails, the phone's language is what shows anyway.
        val locales = runCatching { context.getSystemService(LocaleManager::class.java)?.applicationLocales }.getOrNull()
            ?: return AppLanguage.SYSTEM
        if (locales.isEmpty) return AppLanguage.SYSTEM
        return when (locales[0].language) {
            "sk" -> AppLanguage.SLOVAK
            "en" -> AppLanguage.ENGLISH
            else -> AppLanguage.SYSTEM
        }
    }

    /** Android restarts the open screens in the new language. */
    fun set(context: Context, language: AppLanguage) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val manager = context.getSystemService(LocaleManager::class.java) ?: return
        manager.applicationLocales = language.tag?.let { LocaleList.forLanguageTags(it) } ?: LocaleList.getEmptyLocaleList()
    }
}

/** "12 launches", "12 spustení". */
internal fun launches(n: Int): String = "$n " + plural(n, "launch", "launches", "spustenie", "spustenia", "spustení")

/** A built-in category in the app's language; the user's own keep the name they typed. */
internal val Category.shownLabel: String
    get() = when (builtIn) {
        null -> label
        AppCategory.SOCIAL -> tr("Social", "Sociálne siete")
        AppCategory.COMMUNICATION -> tr("Communication", "Komunikácia")
        AppCategory.VIDEO -> tr("Video", "Video")
        AppCategory.MUSIC_AUDIO -> tr("Music & audio", "Hudba a zvuk")
        AppCategory.GAMES -> tr("Games", "Hry")
        AppCategory.PHOTOS -> tr("Photos", "Fotky")
        AppCategory.NEWS -> tr("News & reading", "Správy a čítanie")
        AppCategory.MAPS -> tr("Maps & travel", "Mapy a cestovanie")
        AppCategory.PRODUCTIVITY -> tr("Productivity", "Produktivita")
        AppCategory.BROWSING -> tr("Browsing", "Prehliadanie")
        AppCategory.OTHER -> tr("Other", "Ostatné")
    }
