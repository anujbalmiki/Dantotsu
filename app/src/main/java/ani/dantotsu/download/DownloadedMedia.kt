package ani.dantotsu.download

import android.content.Context
import android.content.Intent
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import ani.dantotsu.connections.crashlytics.CrashlyticsInterface
import ani.dantotsu.download.DownloadCompat.Companion.loadMediaCompat
import ani.dantotsu.media.Media
import ani.dantotsu.media.MediaDetailsActivity
import ani.dantotsu.media.MediaType
import ani.dantotsu.media.anime.Anime
import ani.dantotsu.media.extension.ExtensionTitles
import ani.dantotsu.media.manga.Manga
import ani.dantotsu.util.Logger
import com.anggrayudi.storage.file.openInputStream
import com.google.gson.GsonBuilder
import com.google.gson.InstanceCreator
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SAnimeImpl
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.SEpisodeImpl
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SChapterImpl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

private val gson by lazy {
    GsonBuilder()
        .registerTypeAdapter(SChapter::class.java, InstanceCreator<SChapter> { SChapterImpl() })
        .registerTypeAdapter(SAnime::class.java, InstanceCreator<SAnime> { SAnimeImpl() })
        .registerTypeAdapter(SEpisode::class.java, InstanceCreator<SEpisode> { SEpisodeImpl() })
        .create()
}

/** The details saved in the title's folder (media.json), or null when there are none. */
suspend fun loadDownloadedMedia(context: Context, download: DownloadedType): Media? = withContext(Dispatchers.IO) {
    try {
        val directory = DownloadsManager.getSubDirectory(context, download.type, false, download.titleName)
        val file = directory?.findFile("media.json")
        if (file == null) {
            Logger.log("No media.json found at ${directory?.uri?.path}")
            return@withContext loadMediaCompat(download)
        }
        val json = file.openInputStream(context)?.bufferedReader()?.use { it.readText() }
        gson.fromJson(json, Media::class.java)
    } catch (e: Exception) {
        Logger.log("Error loading media.json: ${e.message}")
        Logger.log(e)
        Injekt.get<CrashlyticsInterface>().logException(e)
        null
    }
}

/**
 * A download without saved details still opens, by its folder name. It gets a phone-only id, so its
 * resume points stay its own and its progress is never sent to a guessed AniList title.
 */
private fun mediaWithoutDetails(download: DownloadedType): Media {
    val anime = download.type == MediaType.ANIME
    val name = download.titleName
    return Media(
        id = ExtensionTitles.idFor(anime, "Downloaded ${download.type.asText()}", name),
        origin = "extension",
        name = name,
        nameRomaji = name,
        userPreferredName = name,
        isAdult = false,
        anime = if (anime) Anime() else null,
        manga = if (anime) null else Manga(),
        format = when (download.type) {
            MediaType.ANIME -> null
            MediaType.MANGA -> "MANGA"
            MediaType.NOVEL -> "NOVEL"
        },
    )
}

/** Opens a downloaded title's page on its downloaded episodes or chapters. */
fun Fragment.openDownload(download: DownloadedType) {
    lifecycleScope.launch {
        MediaDetailsActivity.mediaSingleton =
            loadDownloadedMedia(requireContext(), download) ?: mediaWithoutDetails(download)
        startActivity(Intent(requireContext(), MediaDetailsActivity::class.java).putExtra("download", true))
    }
}
