package ani.dantotsu.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ani.dantotsu.R
import ani.dantotsu.ui.theme.PoppinsFamily

private fun fmt(sec: Long): String {
    val m = sec / 60
    return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"
}

/** "This device" card shown above the AniList charts. */
@Composable
fun LocalStatsCard() {
    val c = LocalContext.current
    fun line(label: Int, anime: Boolean): String {
        val s = LocalStats.summary(anime)
        return c.getString(R.string.stats_line, c.getString(label), fmt(s.today), fmt(s.week), fmt(s.month), fmt(s.all))
    }
    val top = LocalStats.top(5)
    val body = buildString {
        appendLine(line(R.string.stats_watching, true))
        appendLine(line(R.string.stats_reading, false))
        appendLine()
        appendLine(c.getString(R.string.stats_top_titles))
        if (top.isEmpty()) append(c.getString(R.string.stats_none))
        else top.forEachIndexed { i, (n, s) ->
            if (i > 0) appendLine()
            append("${i + 1}. $n - ${fmt(s.toLong())}")
        }
    }
    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(R.string.stats_this_device), color = MaterialTheme.colorScheme.primary,
            style = TextStyle(fontFamily = PoppinsFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
        )
        Text(
            body, color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = TextStyle(fontFamily = PoppinsFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
}
