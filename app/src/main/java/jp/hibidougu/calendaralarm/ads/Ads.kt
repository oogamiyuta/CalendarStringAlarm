package jp.hibidougu.calendaralarm.ads

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import jp.hibidougu.calendaralarm.data.Prefs
import java.time.LocalDate

/**
 * AdMob TEST ad unit IDs (Google official). Real IDs are injected at build time
 * for store builds and must never be committed. See docs/ADS_AND_RELEASE.md.
 */
object AdIds {
    const val BANNER = "ca-app-pub-3940256099942544/6300978111"
    const val INTERSTITIAL = "ca-app-pub-3940256099942544/1033173712"
}

@Composable
fun BannerAd(modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier.fillMaxWidth().height(50.dp),
        factory = { context ->
            AdView(context).apply {
                setAdSize(AdSize.BANNER)
                adUnitId = AdIds.BANNER
                loadAd(AdRequest.Builder().build())
            }
        }
    )
}

/**
 * Interstitial policy: only at a natural break (rule saved), max 2 per day,
 * never on the first day, never for Pro users.
 */
object InterstitialManager {
    private var ad: InterstitialAd? = null
    private const val MAX_PER_DAY = 2

    fun preload(context: Context) {
        if (Prefs(context).isPro || ad != null) return
        InterstitialAd.load(
            context, AdIds.INTERSTITIAL, AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(loaded: InterstitialAd) { ad = loaded }
                override fun onAdFailedToLoad(error: LoadAdError) { ad = null }
            }
        )
    }

    fun maybeShowOnRuleSaved(activity: Activity) {
        val prefs = Prefs(activity)
        if (prefs.isPro) return
        val today = LocalDate.now().toEpochDay()
        if (prefs.firstLaunchDay == 0L) prefs.firstLaunchDay = today
        if (today == prefs.firstLaunchDay) return // no interstitial on day one
        if (prefs.interstitialDay != today) {
            prefs.interstitialDay = today
            prefs.interstitialCountToday = 0
        }
        if (prefs.interstitialCountToday >= MAX_PER_DAY) return
        val current = ad ?: return
        ad = null
        prefs.interstitialCountToday += 1
        current.show(activity)
        preload(activity)
    }
}
