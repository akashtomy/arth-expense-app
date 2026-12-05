package com.arth.android.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.arth.core.LedgerState
import com.arth.core.engine.AdvisorEngine

@Composable
fun InsightsScreen(state: LedgerState, nav: Nav) {
    val now = System.currentTimeMillis()
    val insights = AdvisorEngine.insights(state, now)
    ScreenColumn {
        Header("Insights", subtitle = "From your own payments") {
            TextButton(onClick = { nav.go(Screen.Monthly(com.arth.core.engine.Time.month(now).toString())) }) {
                Text("Monthly report", color = C.green, fontWeight = FontWeight.SemiBold)
            }
        }
        if (insights.isEmpty()) {
            Panel {
                Text("Nothing to flag yet", style = Label)
                Text("Insights appear once Arth has a few weeks of your payments.", style = Body.copy(color = C.muted))
            }
        }
        insights.forEachIndexed { i, ins ->
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (i == 0 && ins.priority >= 90) "TOP PRIORITY" else ins.tag.uppercase(),
                        style = Small.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (i == 0 && ins.priority >= 90) C.red else C.muted),
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(ins.title, style = Label)
                Text(ins.body, style = Body.copy(color = C.muted, fontSize = 13.sp))
                if (ins.action != null && ins.target != AdvisorEngine.Target.NONE) {
                    TextButton(onClick = {
                        when (ins.target) {
                            AdvisorEngine.Target.BUDGET, AdvisorEngine.Target.GOALS -> nav.replaceAll(Screen.Budget)
                            AdvisorEngine.Target.TAX -> nav.go(Screen.TaxProfileEdit)
                            AdvisorEngine.Target.REVIEW -> nav.go(Screen.Review(null))
                            AdvisorEngine.Target.NONE -> {}
                        }
                    }) { Text(ins.action, color = C.green, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
        Text("Worked out on this phone from your own payments. General guidance, not investment advice.", style = Small)
    }
}
