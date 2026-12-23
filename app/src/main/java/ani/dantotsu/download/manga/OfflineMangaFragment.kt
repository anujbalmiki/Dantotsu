package ani.dantotsu.download.manga

import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.AutoCompleteTextView
import android.widget.GridView
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.cardview.widget.CardView
import androidx.core.view.isVisible
import androidx.core.view.marginBottom
import androidx.fragment.app.Fragment
import ani.dantotsu.R
import ani.dantotsu.offline.OfflineLabel
import ani.dantotsu.offline.OfflinePageHost
import ani.dantotsu.offline.showWithFade
import ani.dantotsu.bottomBarOrNull
import ani.dantotsu.connections.crashlytics.CrashlyticsInterface
import ani.dantotsu.currActivity
import ani.dantotsu.currContext
import ani.dantotsu.download.DownloadCompat
import ani.dantotsu.download.DownloadCompat.Companion.loadOfflineMangaModelCompat
import ani.dantotsu.download.DownloadedType
import ani.dantotsu.download.DownloadsManager
import ani.dantotsu.download.DownloadsManager.Companion.compareName
import ani.dantotsu.download.DownloadsManager.Companion.getSubDirectory
import ani.dantotsu.download.findValidName
import ani.dantotsu.download.loadDownloadedMedia
import ani.dantotsu.download.openDownload
import ani.dantotsu.getThemeColor
import ani.dantotsu.initActivity
import ani.dantotsu.media.MediaType
import ani.dantotsu.navBarHeight
import ani.dantotsu.setSafeOnClickListener
import ani.dantotsu.settings.SettingsDialogFragment
import ani.dantotsu.settings.saving.PrefManager
import ani.dantotsu.settings.saving.PrefName
import ani.dantotsu.snackString
import ani.dantotsu.util.Logger
import ani.dantotsu.util.customAlertDialog
import com.google.android.material.card.MaterialCardView
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class OfflineMangaFragment : Fragment(), OfflineMangaSearchListener {

    private val downloadManager = Injekt.get<DownloadsManager>()
    private var downloads: List<OfflineMangaModel> = listOf()
    private lateinit var gridView: GridView
    private lateinit var adapter: OfflineMangaAdapter
    private lateinit var total: OfflineLabel
    private lateinit var host: OfflinePageHost
    private var downloadsJob: Job = Job()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        host = OfflinePageHost(requireContext(), "Manga")
        val page = host
        total = page.total
        
        if (!(PrefManager.getVal(PrefName.ImmersiveMode) as Boolean)) {
            page.fitsSystemWindows = true
        }
        page.onAvatar = {
            SettingsDialogFragment.newInstance(SettingsDialogFragment.Companion.PageType.OfflineMANGA)
                .show(requireActivity().supportFragmentManager, "dialog")
        }
        gridView = page.bindGrid(
            onSearch = { onSearchQuery(it) },
            onGridChanged = {
                gridView = it
                adapter.notifyNewGrid()
                grid()
            },
            onRefresh = {
                getDownloads()
            },
        )

        grid()
        return page.view
    }

    private fun grid() {
        gridView.showWithFade()
        adapter = OfflineMangaAdapter(requireContext(), downloads, this)
        getDownloads()
        gridView.adapter = adapter
        gridView.scheduleLayoutAnimation()
        total.text =
            if (gridView.count > 0) "Manga and Novels (${gridView.count})" else "Empty List"
        gridView.setOnItemClickListener { _, _, position, _ ->
            // Get the OfflineMangaModel that was clicked
            val item = adapter.getItem(position) as OfflineMangaModel
            val media =
                downloadManager.mangaDownloadedTypes.firstOrNull { it.titleName.compareName(item.title) }
                    ?: downloadManager.novelDownloadedTypes.firstOrNull {
                        it.titleName.compareName(
                            item.title
                        )
                    }
            media?.let {
                openDownload(it)
            } ?: run {
                snackString("no media found")
            }
        }

        gridView.setOnItemLongClickListener { _, _, position, _ ->
            // Get the OfflineMangaModel that was clicked
            val item = adapter.getItem(position) as OfflineMangaModel
            val type: MediaType =
                if (downloadManager.mangaDownloadedTypes.any { it.titleName == item.title }) {
                    MediaType.MANGA
                } else {
                    MediaType.NOVEL
                }
            // Alert dialog to confirm deletion
            requireContext().customAlertDialog().apply {
                setTitle("Delete ${item.title}?")
                setMessage("Are you sure you want to delete ${item.title}?")
                setPosButton(R.string.yes) {
                    downloadManager.removeMedia(item.title, type)
                    getDownloads()
                }
                setNegButton(R.string.no)
            }.show()
            true
        }
    }

    override fun onSearchQuery(query: String) {
        adapter.onSearchQuery(query)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initActivity(requireActivity())

        val scrollTop = host
        scrollTop.onScrollTop = {
            gridView.smoothScrollToPositionFromTop(0, 0)
        }


        gridView.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: AbsListView, scrollState: Int) {
            }

            override fun onScroll(
                view: AbsListView,
                firstVisibleItem: Int,
                visibleItemCount: Int,
                totalItemCount: Int
            ) {
                val first = view.getChildAt(0)
                val visibility = first != null && first.top < 0
                scrollTop.scrollTopShown = visibility
                scrollTop.scrollTopOffset =
                    -(navBarHeight + (bottomBarOrNull?.height ?: 0) + (bottomBarOrNull?.marginBottom ?: 0)).toFloat()
            }
        })


    }

    override fun onResume() {
        super.onResume()
        getDownloads()
    }

    override fun onPause() {
        super.onPause()
        downloads = listOf()
    }

    override fun onDestroy() {
        super.onDestroy()
        downloads = listOf()
    }

    override fun onStop() {
        super.onStop()
        downloads = listOf()
    }

    private fun getDownloads() {
        downloads = listOf()
        if (downloadsJob.isActive) {
            downloadsJob.cancel()
        }
        downloads = listOf()
        downloadsJob = Job()
        CoroutineScope(Dispatchers.IO + downloadsJob).launch {
            val mangaTitles =
                downloadManager.mangaDownloadedTypes.map { it.titleName.findValidName() }.distinct()
            val newMangaDownloads = mutableListOf<OfflineMangaModel>()
            for (title in mangaTitles) {
                val tDownloads =
                    downloadManager.mangaDownloadedTypes.filter { it.titleName.findValidName() == title }
                val download = tDownloads.firstOrNull() ?: continue
                val offlineMangaModel = loadOfflineMangaModel(download)
                newMangaDownloads += offlineMangaModel
            }
            downloads = newMangaDownloads
            val novelTitles = downloadManager.novelDownloadedTypes.map { it.titleName }.distinct()
            val newNovelDownloads = mutableListOf<OfflineMangaModel>()
            for (title in novelTitles) {
                val tDownloads =
                    downloadManager.novelDownloadedTypes.filter { it.titleName.findValidName() == title }
                val download = tDownloads.firstOrNull() ?: continue
                val offlineMangaModel = loadOfflineMangaModel(download)
                newNovelDownloads += offlineMangaModel
            }
            downloads += newNovelDownloads
            withContext(Dispatchers.Main) {
                adapter.setItems(downloads)
                total.text =
                    if (gridView.count > 0) "Manga and Novels (${gridView.count})" else "Empty List"
                adapter.notifyDataSetChanged()
            }
        }

    }

    private suspend fun loadOfflineMangaModel(downloadedType: DownloadedType): OfflineMangaModel {
        val type = downloadedType.type.asText()
        try {
            val directory = getSubDirectory(
                context ?: currContext()!!, downloadedType.type,
                false, downloadedType.titleName
            )
            val mediaModel = loadDownloadedMedia(context ?: currContext()!!, downloadedType)!!
            val cover = directory?.findFile("cover.jpg")
            val coverUri: Uri? = if (cover?.exists() == true) {
                cover.uri
            } else null
            val banner = directory?.findFile("banner.jpg")
            val bannerUri: Uri? = if (banner?.exists() == true) {
                banner.uri
            } else null
            if (coverUri == null && bannerUri == null) throw Exception("No cover or banner found, probably compat")
            val title = mediaModel.mainName()
            val score = ((if (mediaModel.userScore == 0) mediaModel.meanScore
                ?: 0 else mediaModel.userScore) / 10.0).toString()
            val isOngoing =
                mediaModel.status == currActivity()!!.getString(R.string.status_releasing)
            val isUserScored = mediaModel.userScore != 0
            val readChapter = (mediaModel.userProgress ?: "~").toString()
            val totalChapter = "${mediaModel.manga?.totalChapters ?: "??"}"
            val chapters = " Chapters"
            return OfflineMangaModel(
                title,
                score,
                totalChapter,
                readChapter,
                type,
                chapters,
                isOngoing,
                isUserScored,
                coverUri,
                bannerUri
            )
        } catch (e: Exception) {
            Logger.log(e)
            return try {
                loadOfflineMangaModelCompat(downloadedType)
            } catch (e: Exception) {
                Logger.log("Error loading media.json: ${e.message}")
                Logger.log(e)
                Injekt.get<CrashlyticsInterface>().logException(e)
                return OfflineMangaModel(
                    downloadedType.titleName,
                    "0",
                    "??",
                    "??",
                    "movie",
                    "hmm",
                    isOngoing = false,
                    isUserScored = false,
                    null,
                    null
                )
            }
        }
    }
}

interface OfflineMangaSearchListener {
    fun onSearchQuery(query: String)
}
