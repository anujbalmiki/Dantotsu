package ani.dantotsu.media.extension

import android.app.Application
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

// Minimal copy so backup compiles in the core lane. The exttitles lane owns the real file:
// on merge keep its version and add export() and merge() below.
@Serializable
data class ExtensionTitle(
    val id: Int,
    val anime: Boolean,
    val source: String,
    val name: String,
    val link: String,
    val cover: String? = null,
    val progress: Int? = null,
    val lastOpened: Long = 0,
)

object ExtensionTitles {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(ExtensionTitle.serializer())
    private val file get() = File(Injekt.get<Application>().filesDir, "extension_titles.json")

    private val _all = MutableStateFlow(load())

    private fun load(): List<ExtensionTitle> =
        runCatching { json.decodeFromString(serializer, file.readText()) }.getOrDefault(emptyList())

    @Synchronized
    private fun save(list: List<ExtensionTitle>) {
        file.writeText(json.encodeToString(serializer, list))
        _all.value = list
    }

    fun export(): String = json.encodeToString(serializer, _all.value)

    /** Backup restore: adds missing titles, and for known ones keeps the more recently opened. */
    fun merge(backup: String) {
        val incoming = json.decodeFromString(serializer, backup)
        val current = _all.value.associateBy { it.id }
        val merged = current + incoming.filter { (current[it.id]?.lastOpened ?: -1) < it.lastOpened }
            .associateBy { it.id }
        save(merged.values.sortedByDescending { it.lastOpened })
    }
}
