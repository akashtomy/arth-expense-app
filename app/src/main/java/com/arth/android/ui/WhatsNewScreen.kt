package com.arth.android.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arth.android.data.Repository
import com.arth.app.BuildConfig
import com.arth.core.Changelog
import com.arth.core.LedgerState
import com.arth.core.engine.LedgerOps

object ReleaseNotes {
    @Volatile private var cached: List<Changelog.Release>? = null

    fun all(context: Context): List<Changelog.Release> = cached ?: try {
        Changelog.parse(context.assets.open("CHANGELOG.md").bufferedReader().use { it.readText() })
    } catch (_: Exception) {
        emptyList()
    }.also { cached = it }

    /** Releases the person has not seen yet. Empty on a first install, so onboarding is not interrupted. */
    fun unseen(context: Context, state: LedgerState): List<Changelog.Release> =
        if (!state.settings.onboarded || state.settings.seenVersion.isEmpty()) emptyList()
        else Changelog.since(all(context), state.settings.seenVersion, BuildConfig.VERSION_NAME)
}

/** Release notes, newest first. Opening it marks the current version as seen. */
@Composable
fun WhatsNewScreen(repo: Repository, state: LedgerState, nav: Nav) {
    val context = LocalContext.current
    val releases = remember { ReleaseNotes.all(context) }
    LaunchedEffect(Unit) {
        if (state.settings.seenVersion != BuildConfig.VERSION_NAME) repo.update { LedgerOps.markSeen(it, BuildConfig.VERSION_NAME) }
    }
    ScreenColumn {
        Header("What's new", subtitle = "You have version ${BuildConfig.VERSION_NAME}", onBack = { nav.back() })
        if (releases.isEmpty()) Text("Release notes are not available in this build.", style = Body)
        releases.forEachIndexed { i, r -> ReleaseCard(r, current = i == 0) }
    }
}

@Composable
fun ReleaseCard(r: Changelog.Release, current: Boolean = false) {
    Panel(color = if (current) C.greenTint else C.card, borderColor = if (current) C.greenTint else C.border) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Version ${r.version}", style = Label)
            if (current) Pill("Installed")
        }
        if (r.date.isNotEmpty()) Text(r.date, style = Small)
        r.groups.forEach { g ->
            if (g.title.isNotEmpty()) Text(g.title.uppercase(), style = Small.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                g.items.forEach { Row { Text("•  ", style = Body); Text(it, style = Body.copy(fontSize = 13.sp)) } }
            }
        }
    }
}
