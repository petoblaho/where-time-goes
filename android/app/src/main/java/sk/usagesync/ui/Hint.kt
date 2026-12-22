package sk.usagesync.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/** What a small info icon explains: a short name and one or two plain sentences. */
data class Hint(val title: String, val text: String)

/**
 * A title with a small info icon after it. A tap on either opens [hint] in a small card next to
 * them; a tap anywhere, Back, or on the card closes it. Nothing opens on its own.
 */
@Composable
internal fun HintTitle(
    title: String,
    hint: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    color: Color = LocalContentColor.current,
    spokenTitle: String? = null,
    maxLines: Int = 1,
    // Names the popup when [title] is a whole sentence.
    popupTitle: String = title,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClickLabel = tr("What this means", "Čo to znamená")) { open = true }
                .semantics(mergeDescendants = true) {}
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                Modifier
                    .weight(1f, fill = false)
                    .semantics { if (spokenTitle != null) contentDescription = spokenTitle },
                style = style,
                color = color,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
            // Said by the click label; the icon itself is only a visual cue.
            Icon(AppIcons.Info, contentDescription = null, Modifier.size(18.dp), tint = color.copy(alpha = 0.7f))
        }
        if (open) HintPopup(Hint(popupTitle, hint), onDismiss = { open = false })
    }
}

/**
 * Only the small info icon, for a card whose number explains itself to most people; put it in
 * the card's top corner. The touch area is larger than the icon.
 */
@Composable
internal fun InfoButton(hint: Hint, modifier: Modifier = Modifier, color: Color = LocalContentColor.current) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClickLabel = tr("What this means", "Čo to znamená")) { open = true }
                .semantics { contentDescription = tr("About ${hint.title}", "O položke ${hint.title}") },
            contentAlignment = Alignment.Center,
        ) {
            Icon(AppIcons.Info, contentDescription = null, Modifier.size(18.dp), tint = color.copy(alpha = 0.7f))
        }
        if (open) HintPopup(hint, onDismiss = { open = false })
    }
}

/** The small card: the name in bold and the explanation, beside the icon, inside the screen. */
@Composable
private fun HintPopup(hint: Hint, onDismiss: () -> Unit) {
    val density = LocalDensity.current
    val position = remember(density) { with(density) { NextToAnchor(margin = 16.dp.roundToPx(), gap = 6.dp.roundToPx()) } }
    Popup(popupPositionProvider = position, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        Surface(
            Modifier
                .widthIn(max = 300.dp)
                .clickable(onClickLabel = tr("Close", "Zavrieť"), onClick = onDismiss),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shadowElevation = 6.dp,
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(hint.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(hint.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/**
 * Below the anchor, or above it when there is no room below; lined up with the anchor's left
 * edge, or its right edge when the anchor is on the right half, and kept [margin] inside the window.
 */
private class NextToAnchor(private val margin: Int, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val onRight = anchorBounds.center.x > windowSize.width / 2
        val x = (if (onRight) anchorBounds.right - popupContentSize.width else anchorBounds.left)
            .coerceIn(margin, (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin))
        val below = anchorBounds.bottom + gap
        val y = if (below + popupContentSize.height <= windowSize.height - margin) below
        else (anchorBounds.top - gap - popupContentSize.height).coerceAtLeast(margin)
        return IntOffset(x, y)
    }
}

/** The texts behind the info icons: plain words, describe, never judge. */
internal object Hints {
    fun screenTime() = tr(
        "Time apps were on the screen this day, from Android's own records. Today is compared with your usual by this hour (the last 14 days). Launches: how many times you opened an app.",
        "Čas, keď boli aplikácie v tento deň na obrazovke, podľa záznamov Androidu. Dnešok sa porovnáva s obvyklým časom do tejto hodiny (posledných 14 dní). Spustenia: počet otvorení aplikácií.",
    )
    fun timeBack() = tr(
        "Each time you choose Not now on a pause card, the time you usually spend in that app is added here. It only grows.",
        "Vždy keď na karte pauzy zvolíš Teraz nie, pripočíta sa sem čas, ktorý v tej aplikácii obvykle stráviš. Iba pribúda.",
    )
    fun byHour() = tr(
        "Screen time in each hour of the day, from midnight on the left to midnight on the right.",
        "Čas na obrazovke v každej hodine dňa, od polnoci vľavo po polnoc vpravo.",
    )
    fun topApps() = tr(
        "Time each app was on the screen. The percentage is its part of the whole screen time. Tap an app to see its history.",
        "Ako dlho bola každá aplikácia na obrazovke. Percento je jej podiel z celého času na obrazovke. Ťukni na aplikáciu a uvidíš jej históriu.",
    )
    fun categories() = tr(
        "The same time, grouped by kind of app. To change an app's category, tap the app and pick another one.",
        "Ten istý čas, zoskupený podľa druhu aplikácie. Kategóriu zmeníš tak, že ťukneš na aplikáciu a vyberieš inú.",
    )
    fun trendDay() = tr(
        "Screen time today so far, by hour.",
        "Čas na obrazovke dnes zatiaľ, po hodinách.",
    )
    fun trendPastDay() = tr(
        "Screen time on this day, by hour where hours are stored.",
        "Čas na obrazovke v tento deň, po hodinách, ak sú uložené.",
    )
    fun trendAverage() = tr(
        "Screen time per day in this period, on average. The sentence below compares it with the same number of days just before. Each bar is one day.",
        "Priemerný čas na obrazovke za deň v tomto období. Veta pod ním ho porovnáva s rovnakým počtom dní tesne pred ním. Každý stĺpec je jeden deň.",
    )
    fun trendTopApps() = tr(
        "Apps with the most screen time in this period, all days added up.",
        "Aplikácie s najviac časom na obrazovke v tomto období, všetky dni spolu.",
    )
    fun openHabit() = tr(
        "From the last 7 whole days: how often you open this app in a day, and how long you usually stay each time.",
        "Z posledných 7 celých dní: koľkokrát za deň túto aplikáciu otvoríš a ako dlho v nej obvykle zostaneš.",
    )
    fun weekStats() = tr(
        "Average: time in this app per day. Total: all 7 days together. Of screen time: this app's part of all your screen time in those days.",
        "Priemer: čas v tejto aplikácii za deň. Spolu: všetkých 7 dní dokopy. Z času na obrazovke: podiel tejto aplikácie na celom tvojom čase na obrazovke v tých dňoch.",
    )
    fun weeks() = tr(
        "Time in this app in each week. A week with days the app has no data for looks lighter.",
        "Čas v tejto aplikácii v každom týždni. Týždeň s dňami bez údajov o aplikácii vyzerá slabší.",
    )
    fun pickups() = Hint(
        tr("Pickups", "Zdvihnutia"),
        tr(
            "How many times a day you unlock the phone. Each column is one day: today is the amber one, the circled one had the most.",
            "Koľkokrát za deň odomkneš telefón. Každý stĺpec je jeden deň: dnešok je jantárový, zakrúžkovaný mal najviac.",
        ),
    )
    fun quickChecks() = Hint(
        tr("Quick checks", "Rýchle pozretia"),
        tr(
            "Unlocks that end within 2 minutes. The coloured phones show how many of every 10 pickups are that short.",
            "Odomknutia, ktoré skončia do 2 minút. Vyfarbené telefóny ukazujú, koľko z každých 10 zdvihnutí je takých krátkych.",
        ),
    )
    fun longest() = Hint(
        tr("Longest session", "Najdlhšie použitie"),
        tr(
            "The longest time the phone stayed unlocked in one go in the last 7 days, and on which day.",
            "Najdlhší čas, keď bol telefón v kuse odomknutý za posledných 7 dní, a v ktorý deň.",
        ),
    )
    fun longestSplit() = Hint(
        tr("Longest sessions", "Najdlhšie použitia"),
        tr(
            "The longest time in apps between unlocking and the screen going off, in the last 7 days. " +
                "Watching is a session spent mostly in video apps; an app's category can be changed on its page.",
            "Najdlhší čas v aplikáciách medzi odomknutím a zhasnutím obrazovky za posledných 7 dní. " +
                "Pozeranie je použitie strávené väčšinou vo video aplikáciách; kategóriu aplikácie zmeníš na jej stránke.",
        ),
    )
    fun phoneDay() = Hint(
        tr("Your phone's day", "Tvoj deň s telefónom"),
        tr(
            "When you usually open the first app (counted from 5:00) and the last one. The purple part is after 23:00.",
            "Kedy obvykle otvoríš prvú aplikáciu (počíta sa od 5:00) a poslednú. Fialová časť je po 23:00.",
        ),
    )
    fun lateNight() = Hint(
        tr("Late night", "Neskorá noc"),
        tr(
            "Phone time between 23:00 and 5:00, a day on average. Each moon is one day; the more of it is lit, the more time.",
            "Čas na telefóne medzi 23:00 a 5:00, priemerne za deň. Každý mesiac je jeden deň; čím viac svieti, tým viac času.",
        ),
    )
    fun opened() = Hint(
        tr("Opened most", "Najčastejšie otvárané"),
        tr(
            "The apps you open most often, and how many times a day on average. Tap one to see its history.",
            "Aplikácie, ktoré otváraš najčastejšie, a koľkokrát za deň priemerne. Ťukni na jednu a uvidíš jej históriu.",
        ),
    )
}
