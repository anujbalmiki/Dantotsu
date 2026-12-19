package ani.dantotsu.connections.anilist

import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import ani.dantotsu.logError
import ani.dantotsu.startMainActivity
import ani.dantotsu.themes.ThemeManager

class Login : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        ThemeManager(this).applyTheme()
        val data: Uri? = intent?.data
        val token = try {
            val rawQuery = data?.encodedFragment ?: data?.encodedQuery
            rawQuery
                ?.let { Uri.parse("https://localhost?$it").getQueryParameter("access_token") }
                ?.takeIf { it.isNotBlank() }
                ?: Regex("""(?<=access_token=)[^&]+""").find(data?.toString().orEmpty())?.value
        } catch (e: Exception) {
            logError(e)
            null
        }
        if (token.isNullOrBlank()) {
            startMainActivity(this)
            finish()
            return
        }
        fun save() {
            Anilist.saveToken(token)
            startMainActivity(this)
            finish()
        }
        // AniList doesn't echo `state`, so confirm before an external link replaces a live login
        // Read the stored token: Anilist.token is still null when this link cold-starts the app.
        if (!Anilist.getSavedToken()) {
            save()
        } else {
            AlertDialog.Builder(this)
                .setTitle("Replace AniList login?")
                .setMessage("A link is trying to sign you in to a different AniList account. Only continue if you started this login.")
                .setCancelable(false)
                .setPositiveButton("Replace") { _, _ -> save() }
                .setNegativeButton("Cancel") { _, _ -> startMainActivity(this); finish() }
                .show()
        }
    }
}
