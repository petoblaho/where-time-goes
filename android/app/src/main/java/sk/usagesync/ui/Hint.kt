package sk.usagesync.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * A title with a small info icon. Tapping either shows [hint], one or two plain sentences on what
 * the number or section means, right below; tapping again hides it. Nothing opens on its own and
 * there is nothing to dismiss, so the screen stays as calm as without it.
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
) {
    var open by rememberSaveable(hint) { mutableStateOf(false) }
    Column(modifier) {
        HintLabel(title, open, onToggle = { open = !open }, style = style, color = color, spokenTitle = spokenTitle, maxLines = maxLines)
        HintText(open, hint, color = color)
    }
}

/** The tappable title and icon of a [HintTitle], for layouts that put the text elsewhere. */
@Composable
internal fun HintLabel(
    title: String,
    open: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    color: Color = LocalContentColor.current,
    spokenTitle: String? = null,
    maxLines: Int = 1,
) {
    val shown = tr("Explanation shown", "Vysvetlenie je zobrazené")
    val hidden = tr("Explanation hidden", "Vysvetlenie je skryté")
    Row(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(
                role = Role.Button,
                onClickLabel = if (open) tr("Hide the explanation", "Skryť vysvetlenie") else tr("Show what this means", "Ukázať, čo to znamená"),
                onClick = onToggle,
            )
            .semantics(mergeDescendants = true) { stateDescription = if (open) shown else hidden }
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
        Icon(AppIcons.Info, contentDescription = null, Modifier.size(18.dp), tint = color.copy(alpha = if (open) 1f else 0.7f))
    }
}

/** The explanation of a [HintLabel], shown while [open]. */
@Composable
internal fun HintText(open: Boolean, hint: String, modifier: Modifier = Modifier, color: Color = LocalContentColor.current) {
    AnimatedVisibility(open, modifier) {
        Text(
            hint,
            Modifier.padding(top = 4.dp, bottom = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = color,
        )
    }
}

/** The texts behind the info icons: plain words, describe, never judge. */
internal object Hints {
    fun screenTime() = tr(
        "Time apps were open on the screen this day, from Android's own usage records. Today is compared with your usual by this hour: the average of the last 14 days up to the same time (with fewer than 3 earlier days, with yesterday). Launches are how many times you opened an app.",
        "Čas, keď boli aplikácie v tento deň na obrazovke, podľa záznamov o používaní priamo z Androidu. Dnešok sa porovnáva s tvojím obvyklým časom do tejto hodiny: priemer posledných 14 dní do rovnakého času (kým nie sú aspoň 3 dni, so včerajškom). Spustenia sú počet otvorení aplikácií.",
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
    fun insights() = tr(
        "Pickups: how many times you unlocked the phone. Quick checks: unlocks that ended within 2 minutes. Longest session: the longest time the phone stayed unlocked. First and last app: when you usually start and stop using the phone (the day starts at 5:00). Late night: phone time between 23:00 and 5:00. Numbers are per day on average, compared only with your own days.",
        "Zdvihnutia: počet odomknutí telefónu. Rýchle pozretia: odomknutia, ktoré skončili do 2 minút. Najdlhšie použitie: najdlhší čas, keď telefón zostal odomknutý. Prvá a posledná aplikácia: kedy telefón obvykle začneš a prestaneš používať (deň začína o 5:00). Neskorá noc: čas na telefóne medzi 23:00 a 5:00. Čísla sú priemerne za deň a porovnávajú sa len s tvojimi vlastnými dňami.",
    )
}
