package com.dewijones92.totum.update

import android.content.Context
import androidx.core.content.edit
import com.dewijones92.totum.browser.BrowserApp
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.UpdateStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface CompanionAsset {
    val id: String
    val title: String
    val emoji: String
    val status: StateFlow<UpdateStatus>
    val install: StateFlow<UpdateInstall>
    fun installedVersion(): String?
    suspend fun checkForOffer()
    fun startGet(from: Context, release: Release)
}

class BrowserCompanionAsset(private val browser: BrowserApp) : CompanionAsset {
    override val id: String = ASSET_ID
    override val title: String = "Totum Browser"
    override val emoji: String = "🌐"
    override val status: StateFlow<UpdateStatus> get() = browser.check.status
    override val install: StateFlow<UpdateInstall> get() = browser.installer.state
    override fun installedVersion(): String? = browser.installedVersion
    override suspend fun checkForOffer() = browser.look()
    override fun startGet(from: Context, release: Release) = browser.get(from, release)

    companion object {
        const val ASSET_ID = "totum-browser"
    }
}

data class CompanionAssetSnapshot(
    val assetId: String,
    val title: String,
    val emoji: String,
    val status: UpdateStatus,
    val install: UpdateInstall,
    val installedVersion: String?,
)

data class CompanionAssetOffer(
    val assetId: String,
    val title: String,
    val emoji: String,
    val release: Release,
    val installedVersion: String?,
    val readyToInstall: Boolean,
) {
    val isUpdate: Boolean get() = installedVersion != null
    val versionKey: String get() = "${release.tag}:${release.version}"
}

sealed interface CompanionAssetDecision {
    data class Prompt(val offer: CompanionAssetOffer) : CompanionAssetDecision
    data class Quiet(val reason: String) : CompanionAssetDecision
}

fun CompanionAssetDecision.describe(): String = when (this) {
    is CompanionAssetDecision.Prompt ->
        "prompt ${offer.assetId} ${offer.versionKey} " +
            "[installed=${offer.installedVersion ?: "none"} ready=${offer.readyToInstall}]"
    is CompanionAssetDecision.Quiet -> "quiet: $reason"
}

interface CompanionAssetPromptStore {
    fun dismissedVersion(assetId: String): String?
    fun rememberDismissed(assetId: String, versionKey: String)
}

class InMemoryCompanionAssetPromptStore : CompanionAssetPromptStore {
    private val dismissed = mutableMapOf<String, String>()

    override fun dismissedVersion(assetId: String): String? = dismissed[assetId]

    override fun rememberDismissed(assetId: String, versionKey: String) {
        dismissed[assetId] = versionKey
    }
}

class PrefsCompanionAssetPromptStore(context: Context) : CompanionAssetPromptStore {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun dismissedVersion(assetId: String): String? = prefs.getString("$KEY_PREFIX$assetId", null)

    override fun rememberDismissed(assetId: String, versionKey: String) {
        prefs.edit { putString("$KEY_PREFIX$assetId", versionKey) }
    }

    private companion object {
        const val PREFS_NAME = "companion_asset_prompts"
        const val KEY_PREFIX = "dismissed_"
    }
}

fun judgeCompanionAssets(
    assets: List<CompanionAssetSnapshot>,
    dismissedVersion: (String) -> String?,
    actedInSession: Set<String> = emptySet(),
    kidLocked: Boolean = false,
    mainUpdateShowing: Boolean = false,
): CompanionAssetDecision {
    if (kidLocked) return CompanionAssetDecision.Quiet("kid lock is on")
    if (mainUpdateShowing) return CompanionAssetDecision.Quiet("main Totum update prompt is showing")
    if (assets.isEmpty()) return CompanionAssetDecision.Quiet("no separate companion assets on this device")
    val quietReasons = mutableListOf<String>()
    for (asset in assets) {
        when (val single = evaluateAsset(asset, dismissedVersion(asset.assetId), actedInSession)) {
            is CompanionAssetDecision.Prompt -> return single
            is CompanionAssetDecision.Quiet -> quietReasons += "${asset.assetId}: ${single.reason}"
        }
    }
    return CompanionAssetDecision.Quiet(quietReasons.joinToString("; "))
}

private fun evaluateAsset(
    asset: CompanionAssetSnapshot,
    dismissed: String?,
    actedInSession: Set<String>,
): CompanionAssetDecision {
    val outOfDate = asset.status as? UpdateStatus.OutOfDate
        ?: return CompanionAssetDecision.Quiet("status=${asset.status::class.simpleName}")
    val release = outOfDate.latest
    if (asset.installedVersion == release.version.toString()) {
        return CompanionAssetDecision.Quiet("already on ${release.version}")
    }
    if (asset.install is UpdateInstall.Checking || asset.install is UpdateInstall.Downloading) {
        return CompanionAssetDecision.Quiet("download already active")
    }
    val versionKey = "${release.tag}:${release.version}"
    if (dismissed == versionKey) {
        return CompanionAssetDecision.Quiet("dismissed Later for $versionKey")
    }
    if ("${asset.assetId}@$versionKey" in actedInSession) {
        return CompanionAssetDecision.Quiet("already accepted in this session for $versionKey")
    }
    return CompanionAssetDecision.Prompt(
        CompanionAssetOffer(
            assetId = asset.assetId,
            title = asset.title,
            emoji = asset.emoji,
            release = release,
            installedVersion = asset.installedVersion,
            readyToInstall = asset.install.isFor(release),
        ),
    )
}

class CompanionAssetPrompts(
    val assets: List<CompanionAsset>,
    private val store: CompanionAssetPromptStore,
    val checkOnLaunch: Boolean = true,
) {
    private val mutableRevision = MutableStateFlow(0)
    val revision: StateFlow<Int> = mutableRevision.asStateFlow()

    private val actedKeys = mutableSetOf<String>()

    @Volatile
    private var lastDecision: String = "not checked yet"

    suspend fun checkAll(reason: String) {
        assets.forEach { asset ->
            asset.checkForOffer()
            Diag.log(
                TAG,
                "dewidebug companion asset check ($reason): ${asset.id} " +
                    "installed=${asset.installedVersion() ?: "none"} status=${asset.status.value::class.simpleName}",
            )
        }
        mutableRevision.value++
    }

    fun judge(kidLocked: Boolean, mainUpdateShowing: Boolean): CompanionAssetDecision {
        val snapshots = assets.map { asset ->
            CompanionAssetSnapshot(
                assetId = asset.id,
                title = asset.title,
                emoji = asset.emoji,
                status = asset.status.value,
                install = asset.install.value,
                installedVersion = asset.installedVersion(),
            )
        }
        return judgeCompanionAssets(
            assets = snapshots,
            dismissedVersion = store::dismissedVersion,
            actedInSession = actedKeys,
            kidLocked = kidLocked,
            mainUpdateShowing = mainUpdateShowing,
        ).also { lastDecision = it.describe() }
    }

    fun dismissLater(offer: CompanionAssetOffer) {
        store.rememberDismissed(offer.assetId, offer.versionKey)
        mutableRevision.value++
        Diag.log(TAG, "dewidebug companion asset prompt dismissed Later: ${offer.assetId} ${offer.versionKey}")
    }

    fun accept(from: Context, offer: CompanionAssetOffer) {
        actedKeys += "${offer.assetId}@${offer.versionKey}"
        mutableRevision.value++
        Diag.log(
            TAG,
            "dewidebug companion asset prompt accepted: ${offer.assetId} ${offer.versionKey} " +
                "[update=${offer.isUpdate} ready=${offer.readyToInstall}]",
        )
        assets.firstOrNull { it.id == offer.assetId }?.startGet(from, offer.release)
    }

    fun diagnostics(): Map<String, String> = mapOf(
        "companionPrompt.assets" to (assets.joinToString(",") { it.id }.ifEmpty { "none" }),
        "companionPrompt.lastDecision" to lastDecision,
    )

    private companion object {
        const val TAG = "update"
    }
}
