package ani.dantotsu.media.manga

import ani.dantotsu.settings.saving.PrefName
import ani.dantotsu.settings.saving.PrefManager
import eu.kanade.tachiyomi.source.online.HttpSource
import ani.dantotsu.parsers.DynamicMangaParser
import ani.dantotsu.media.anime.ChapterThumbnailCard
import ani.dantotsu.glideUrl
import ani.dantotsu.FileUrl
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import androidx.lifecycle.coroutineScope
import androidx.recyclerview.widget.RecyclerView
import ani.dantotsu.media.DownloadSelectionTint
import ani.dantotsu.media.anime.ChapterListCard
import ani.dantotsu.media.anime.DownloadUi
import ani.dantotsu.media.anime.EpisodeCardState
import ani.dantotsu.media.anime.EpisodeCompactCard
import ani.dantotsu.ui.components.ComposeItemHolder
import ani.dantotsu.R
import ani.dantotsu.connections.updateProgress
import ani.dantotsu.currContext
import ani.dantotsu.media.Media
import ani.dantotsu.media.MediaNameAdapter
import ani.dantotsu.setAnimation
import ani.dantotsu.util.SizeFormatter
import ani.dantotsu.util.customAlertDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MangaChapterAdapter(
    private var type: Int,
    private val media: Media,
    private val fragment: MangaReadFragment,
    var arr: ArrayList<MangaChapter> = arrayListOf(),
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
        ComposeItemHolder.create(parent, matchWidth = true)

    override fun getItemViewType(position: Int): Int = type

    override fun getItemCount(): Int = arr.size

    private val activeDownloads = mutableSetOf<String>()
    private val downloadedChapters = mutableSetOf<String>()

    // ---- bulk selection ----------------------------------------------------------------
    // Keyed by uniqueNumber() so a selection survives the list being re-sorted or re-filtered.
    private val selectedKeys = linkedSetOf<String>()
    var selectionMode = false
        private set

    /** Fired whenever the ticked count changes, so the contextual toolbar can retitle itself. */
    var onSelectionChanged: (() -> Unit)? = null

    val selectedCount: Int get() = selectedKeys.size

    fun selectedChapters(): List<MangaChapter> = arr.filter { it.uniqueNumber() in selectedKeys }

    fun beginSelection(chapter: MangaChapter? = null) {
        selectionMode = true
        chapter?.let { selectedKeys.add(it.uniqueNumber()) }
        notifyItemRangeChanged(0, arr.size)
        onSelectionChanged?.invoke()
    }

    fun endSelection() {
        if (!selectionMode && selectedKeys.isEmpty()) return
        selectionMode = false
        selectedKeys.clear()
        notifyItemRangeChanged(0, arr.size)
    }

    fun toggleSelection(position: Int) {
        val chapter = arr.getOrNull(position) ?: return
        val key = chapter.uniqueNumber()
        if (!selectedKeys.remove(key)) selectedKeys.add(key)
        notifyItemChanged(position)
        onSelectionChanged?.invoke()
    }

    fun selectAll() {
        selectedKeys.clear()
        arr.forEach { selectedKeys.add(it.uniqueNumber()) }
        notifyItemRangeChanged(0, arr.size)
        onSelectionChanged?.invoke()
    }

    /** Ticks every chapter whose parsed number falls inside [from]..[to]. */
    fun selectNumberRange(from: Float, to: Float): Int {
        var ticked = 0
        arr.forEach { chapter ->
            val number = chapterNumberOf(chapter) ?: return@forEach
            if (number in from..to && selectedKeys.add(chapter.uniqueNumber())) ticked++
        }
        notifyItemRangeChanged(0, arr.size)
        onSelectionChanged?.invoke()
        return ticked
    }

    fun selectDownloaded(): Int {
        var ticked = 0
        arr.forEach { chapter ->
            if (isDownloaded(chapter) && selectedKeys.add(chapter.uniqueNumber())) ticked++
        }
        notifyItemRangeChanged(0, arr.size)
        onSelectionChanged?.invoke()
        return ticked
    }

    /** Lowest and highest parsed chapter numbers, for seeding the range dialog. */
    fun numberBounds(): Pair<Float, Float>? {
        val numbers = arr.mapNotNull { chapterNumberOf(it) }
        if (numbers.isEmpty()) return null
        return numbers.min() to numbers.max()
    }

    private fun chapterNumberOf(chapter: MangaChapter): Float? =
        MediaNameAdapter.findChapterNumber(chapter.number) ?: chapter.number.trim().toFloatOrNull()

    private fun isSelected(chapter: MangaChapter) = chapter.uniqueNumber() in selectedKeys

    private fun startSelectionFrom(chapter: MangaChapter) {
        if (selectionMode) {
            toggleSelection(arr.indexOf(chapter))
        } else fragment.startChapterSelection(chapter)
    }

    fun isDownloading(chapterNumber: String): Boolean = activeDownloads.contains(chapterNumber)
    fun isDownloaded(chapterNumber: String): Boolean = downloadedChapters.contains(chapterNumber)

    fun isDownloaded(chapter: MangaChapter): Boolean {
        val unique = chapter.uniqueNumber()
        val num = chapter.number
        val title = chapter.title
        val titleUnique = title?.let { "$it-${chapter.scanlator ?: "Unknown"}" }
        return downloadedChapters.contains(unique) ||
                downloadedChapters.contains(num) ||
                (title != null && downloadedChapters.contains(title)) ||
                (titleUnique != null && downloadedChapters.contains(titleUnique))
    }

    fun startDownload(chapterNumber: String) {
        activeDownloads.add(chapterNumber)
        val position = arr.indexOfFirst { it.uniqueNumber() == chapterNumber || it.number == chapterNumber }
        if (position != -1) {
            val chapter = arr[position]
            activeDownloads.add(chapter.uniqueNumber())
            activeDownloads.add(chapter.number)
            notifyItemChanged(position)
        }
    }

    fun stopDownload(chapterNumber: String) {
        activeDownloads.remove(chapterNumber)
        downloadedChapters.add(chapterNumber)
        val position = arr.indexOfFirst { it.uniqueNumber() == chapterNumber || it.number == chapterNumber }
        if (position != -1) {
            val chapter = arr[position]
            activeDownloads.remove(chapter.uniqueNumber())
            activeDownloads.remove(chapter.number)
            downloadedChapters.add(chapter.uniqueNumber())
            downloadedChapters.add(chapter.number)
            chapter.progress = "Downloaded"
            notifyItemChanged(position)
        }
    }

    fun deleteDownload(chapterNumber: MangaChapter) {
        downloadedChapters.remove(chapterNumber.uniqueNumber())
        downloadedChapters.remove(chapterNumber.number)
        activeDownloads.remove(chapterNumber.uniqueNumber())
        activeDownloads.remove(chapterNumber.number)
        chapterNumber.title?.let { downloadedChapters.remove(it) }
        val position = arr.indexOfFirst { it.uniqueNumber() == chapterNumber.uniqueNumber() }
        if (position != -1) {
            arr[position].progress = ""
            notifyItemChanged(position)
        }
    }

    fun purgeDownload(chapterNumber: String) {
        activeDownloads.remove(chapterNumber)
        downloadedChapters.remove(chapterNumber)
        val position = arr.indexOfFirst { it.uniqueNumber() == chapterNumber || it.number == chapterNumber }
        if (position != -1) {
            val chapter = arr[position]
            activeDownloads.remove(chapter.uniqueNumber())
            activeDownloads.remove(chapter.number)
            downloadedChapters.remove(chapter.uniqueNumber())
            downloadedChapters.remove(chapter.number)
            chapter.progress = ""
            notifyItemChanged(position)
        }
    }

    fun updateDownloadProgress(chapterNumber: String, progress: Int) {
        updateDownloadProgress(chapterNumber, progress, -1L, -1L)
    }

    fun updateDownloadProgress(
        chapterNumber: String,
        progress: Int,
        downloadedBytes: Long,
        estimatedTotalBytes: Long
    ) {
        // Find the position of the chapter and notify only that item
        val position = arr.indexOfFirst { it.uniqueNumber() == chapterNumber }
        if (position != -1) {
            arr[position].progress = buildDownloadProgressText(
                progress,
                downloadedBytes,
                estimatedTotalBytes
            )

            notifyItemChanged(position)
        }
    }

    private fun buildDownloadProgressText(
        progress: Int,
        downloadedBytes: Long,
        estimatedTotalBytes: Long
    ): String {
        val hasDownloaded = downloadedBytes > 0L
        val hasEstimatedTotal = estimatedTotalBytes > 0L
        return if (hasDownloaded && hasEstimatedTotal) {
            "Downloading: $progress% (${SizeFormatter.formatBytes(downloadedBytes)} / ${SizeFormatter.formatBytes(estimatedTotalBytes)} est.)"
        } else if (hasEstimatedTotal) {
            "Downloading: $progress% (~${SizeFormatter.formatBytes(estimatedTotalBytes)} est.)"
        } else {
            "Downloading: $progress%"
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        setAnimation(holder.itemView.context, holder.itemView)
        val ep = arr[position]
        val holderCompose = holder as ComposeItemHolder
        val chapterNumber = MediaNameAdapter.findChapterNumber(ep.number)
        val viewed = media.userProgress != null && (chapterNumber ?: 9999f) <= media.userProgress!!.toFloat()
        // Long-press starts selection on every row; a tap toggles once selection is open.
        val long: (() -> Unit)? = if (media.format == "LOCAL") null else { { startSelectionFrom(ep) } }
        val open = { if (selectionMode) toggleSelection(holderCompose.bindingAdapterPosition) else fragment.onMangaChapterClick(ep) }
        val selected = isSelected(ep)
        val unique = ep.uniqueNumber()
        val downloading = activeDownloads.contains(unique) || activeDownloads.contains(ep.number)
        val download = when {
            media.format == "LOCAL" -> DownloadUi.HIDDEN
            downloading -> DownloadUi.RUNNING
            isDownloaded(ep) -> DownloadUi.DONE
            else -> DownloadUi.IDLE
        }
        val thumbnail: Any? = ep.sChapter.thumbnail?.url?.takeIf { it.isNotBlank() }
            ?.let { glideUrl(FileUrl(it, imageHeaders())) }
            ?: coverFallback()
        holderCompose.show {
            DownloadSelectionTint(selected) {
            if (type != 1 && thumbnail != null) {
                ChapterThumbnailCard(
                    state = EpisodeCardState(
                        number = chapterNumber?.toInt()?.toString() ?: "",
                        title = ep.title?.takeIf { it.isNotBlank() } ?: ep.number,
                        thumbnail = thumbnail,
                        date = formatDate(ep.date),
                        viewed = viewed,
                        downloadStatus = ep.progress,
                        download = download,
                    ),
                    scanlator = ep.scanlator?.takeIf { it != "Unknown" }
                        ?.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() },
                    thumbnailWidth = thumbnailWidth,
                    onClick = open, onLongClick = long,
                    onDownloadClick = { if (selectionMode) toggleSelection(holderCompose.bindingAdapterPosition) else onDownloadClick(ep) },
                    onDownloadLongClick = { long?.invoke() },
                )
            } else if (type == 1) {
                EpisodeCompactCard(
                    EpisodeCardState(
                        number = chapterNumber?.toInt()?.toString() ?: ep.number, title = "", thumbnail = null,
                        viewed = viewed,
                    ),
                    onClick = open, onLongClick = long,
                )
            } else {
                ChapterListCard(
                    number = ep.number, status = ep.progress, date = formatDate(ep.date),
                    scanlator = ep.scanlator?.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() },
                    viewed = viewed, download = download,
                    onClick = open, onLongClick = long,
                    onDownloadClick = { if (selectionMode) toggleSelection(holderCompose.bindingAdapterPosition) else onDownloadClick(ep) },
                    onDownloadLongClick = { long?.invoke() },
                    index = position, count = arr.size,
                )
            }
            }
        }
    }

    /** Sources often refuse images requested without their own headers (referer, user agent). */
    private fun imageHeaders(): Map<String, String> {
        val index = media.selected?.sourceIndex ?: return emptyMap()
        val parser = fragment.model.mangaReadSources?.get(index) as? DynamicMangaParser ?: return emptyMap()
        val source = parser.extension.sources.getOrNull(parser.sourceLanguage)
            ?: parser.extension.sources.firstOrNull()
        return runCatching { (source as? HttpSource)?.headers?.toMultimap()?.mapValues { it.value.first() } }
            .getOrNull().orEmpty()
    }

    /** The series cover, standing in for chapters without a thumbnail when that setting is on. */
    private fun coverFallback(): Any? {
        if (!PrefManager.getVal<Boolean>(PrefName.ChapterCoverThumbnails)) return null
        val cover = media.cover?.takeIf { it.isNotBlank() } ?: return null
        return if (cover.startsWith("http")) glideUrl(FileUrl(cover)) else cover
    }

    private val thumbnailRatio: Double? by lazy {
        val ratios = arr.mapNotNull { it.sChapter.thumbnail?.aspectRatio }.filter { it > 0 }.sorted()
        ratios.getOrNull(ratios.size / 2)
    }

    // One width for the whole list, from the median shape of its thumbnails, so the titles line up.
    // With none, the cover's portrait shape or a square.
    private val thumbnailWidth: Int
        get() {
            val fallback = if (PrefManager.getVal<Boolean>(PrefName.ChapterCoverThumbnails)) 0.7 else 1.0
            return (109 * (thumbnailRatio ?: fallback).coerceIn(0.7, 1.5)).toInt()
        }

    private fun onDownloadClick(chapter: MangaChapter) {
        val chapterNumber = chapter.uniqueNumber()
        if (activeDownloads.contains(chapterNumber) || activeDownloads.contains(chapter.number)) {
            fragment.onMangaChapterStopDownloadClick(chapter)
        } else if (isDownloaded(chapter)) {
            fragment.requireContext().customAlertDialog().apply {
                setTitle("Delete Chapter")
                setMessage("Are you sure you want to delete ${chapter.number}?")
                setPosButton(R.string.delete) { fragment.onMangaChapterRemoveDownloadClick(chapter) }
                setNegButton(R.string.cancel)
                show()
            }
        } else {
            fragment.onMangaChapterDownloadClick(chapter)
        }
    }

    fun updateType(t: Int) {
        type = t
    }

    private fun formatDate(timestamp: Long?): String {
        timestamp ?: return "" // Return empty string if timestamp is null

        val targetDate = Date(timestamp)

        if (targetDate < Date(946684800000L)) { // January 1, 2000 (who want dates before that?)
            return ""
        }

        val currentDate = Date()
        val difference = currentDate.time - targetDate.time

        return when (val daysDifference = difference / (1000 * 60 * 60 * 24)) {
            0L -> {
                val hoursDifference = difference / (1000 * 60 * 60)
                val minutesDifference = difference / (1000 * 60) % 60

                when {
                    hoursDifference > 0 -> "$hoursDifference hour${if (hoursDifference > 1) "s" else ""} ago"
                    minutesDifference > 0 -> "$minutesDifference minute${if (minutesDifference > 1) "s" else ""} ago"
                    else -> "Just now"
                }
            }

            1L -> "1 day ago"
            in 2..6 -> "$daysDifference days ago"
            else -> SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(targetDate)
        }
    }

}
