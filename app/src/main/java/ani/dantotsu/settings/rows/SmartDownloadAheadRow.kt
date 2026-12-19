package ani.dantotsu.settings.rows

import ani.dantotsu.R
import ani.dantotsu.settings.saving.PrefManager
import ani.dantotsu.settings.saving.PrefName
import ani.dantotsu.util.customAlertDialog

/** "Download ahead" (1-5): how many chapters or episodes smart download keeps queued after the current one. */
fun smartDownloadAheadRow() = actionRow(
    PrefName.SmartDownloadAhead.name, R.string.smart_download_ahead, R.string.smart_download_ahead_desc,
    R.drawable.ic_download_24, keys = listOf(PrefName.SmartDownloadAhead),
    current = { PrefManager.getVal<Int>(PrefName.SmartDownloadAhead).coerceIn(1, 5).toString() },
    onClick = { host, _ ->
        host.activity.customAlertDialog().apply {
            setTitle(R.string.smart_download_ahead)
            singleChoiceItems(
                arrayOf("1", "2", "3", "4", "5"),
                PrefManager.getVal<Int>(PrefName.SmartDownloadAhead).coerceIn(1, 5) - 1
            ) { which ->
                PrefManager.setVal(PrefName.SmartDownloadAhead, which + 1)
                host.refresh()
            }
            show()
        }
    },
)
