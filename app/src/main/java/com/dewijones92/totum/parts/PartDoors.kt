package com.dewijones92.totum.parts

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.dewijones92.totum.R
import com.dewijones92.totum.ShareArrival
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.treat.TreatRequests
import com.dewijones92.totum.ui.ask.AskRequests
import com.dewijones92.totum.ui.library.LibraryPage

sealed interface PartAnswer {
    data class Opens(val part: TotumPart) : PartAnswer

    data object Unknown : PartAnswer

    data class NotHere(val part: TotumPart) : PartAnswer

    data class Shut(val part: TotumPart) : PartAnswer
}

internal fun answerTo(key: String?, isHere: (TotumPart) -> Boolean, kidLocked: Boolean): PartAnswer {
    val part = TotumPart.of(key) ?: return PartAnswer.Unknown
    return when {
        kidLocked && part.underKidLock == UnderKidLock.SHUT -> PartAnswer.Shut(part)
        !isHere(part) -> PartAnswer.NotHere(part)
        else -> PartAnswer.Opens(part)
    }
}

internal fun AppContainer.has(part: TotumPart): Boolean = when (part) {
    TotumPart.KARAOKE -> karaoke.settings.value.isOn
    TotumPart.JELLYFIN -> jellyfin != null
    TotumPart.TRIP -> tripMode != null
    TotumPart.LONG_ONES -> longOnes != null
    TotumPart.NEW_FROM_PHONES -> phoneInbox != null
    TotumPart.KID_TV -> kidTv != null
    TotumPart.TREAT -> treat != null
    TotumPart.WHATS_NEW -> whatsNew != null
    TotumPart.BROWSER -> browser != null
    else -> true
}

internal fun AppContainer.leavesTotumsPage(part: TotumPart): Boolean = when (part.opens) {
    is PartOpens.Screen -> true
    PartOpens.Browser -> browser?.isInstalled == true
    else -> false
}

class PartDoors(private val container: AppContainer) {

    fun open(context: Context, part: TotumPart, way: PartWay): Boolean = open(context, part.key, way)

    fun open(context: Context, key: String?, way: PartWay, lockAsItOpens: Boolean = false): Boolean {
        val answer = answerTo(key, container::has, container.kidLock.locked.value)
        Diag.log(TAG, "dewidebug part \"${key?.take(LONGEST_KEY)}\" asked for by ${way.words}: ${answer.words()}")
        val part = (answer as? PartAnswer.Opens)?.part
        if (part == null) container.teller.failed(context.whyNot(answer), TAG) else go(context, part, way)
        if (part == TotumPart.KIDS_CORNER && lockAsItOpens && way == PartWay.OWN_ICON) startTheGames()
        return part != null
    }

    internal fun follow(
        activity: Activity,
        intent: Intent,
        via: String,
        arrival: () -> ShareArrival,
        taken: () -> Unit,
    ): Boolean {
        if (!isLink(intent.data)) return false
        val key = keyIn(intent.data)
        val arrived = arrival()
        taken()
        if (arrived == ShareArrival.FRESH) {
            if (open(activity, key, PartWay.LINK)) makeWay(activity, key)
        } else {
            Diag.log(TAG, "ignored a replayed link to a part [${arrived.why}; via=$via]")
        }
        return true
    }

    private fun makeWay(activity: Activity, key: String?) {
        val part = TotumPart.of(key) ?: return
        if (!container.leavesTotumsPage(part) || container.kidLock.locked.value) return
        activity.stepAside("$key has its own screen, so Totum's page goes back to where the link was")
    }

    private fun go(context: Context, part: TotumPart, way: PartWay) {
        PartRequests.visit(part, way)
        when (val opens = part.opens) {
            is PartOpens.Page -> PartRequests.open(opens.page)
            is PartOpens.Screen -> context.startActivity(
                opens.intent(context, way).apply { if (way == PartWay.LINK) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) },
            )
            PartOpens.Ask -> AskRequests.open(way.words)
            PartOpens.Treat ->
                if (way == PartWay.OWN_ICON) {
                    TreatRequests.give(context, container.treat, way.words)
                } else {
                    PartRequests.open(LibraryPage.HOME)
                }
            PartOpens.Browser -> openTheBrowser(context, way)
        }
    }

    private fun openTheBrowser(context: Context, way: PartWay) {
        if (container.browser?.open(context, way.words) == true) return
        PartRequests.open(LibraryPage.HOME)
        container.teller.wentWell(context.getString(R.string.part_browser_get), TAG)
    }

    private fun startTheGames() {
        if (container.kidLock.locked.value) {
            return Diag.log(TAG, "dewidebug the kid lock is on already; the games are not started over it")
        }
        container.kidsCorner.start("its own icon, locked as it opens")
    }

    companion object {
        const val TAG = "parts"
        private const val LONGEST_KEY = 40
        private const val SCHEME = "totum"
        private const val HOST = "part"

        fun link(part: TotumPart): Uri = Uri.Builder().scheme(SCHEME).authority(HOST).appendPath(part.key).build()

        fun isLink(uri: Uri?): Boolean = uri?.scheme == SCHEME && uri.host == HOST

        fun keyIn(uri: Uri?): String? = uri?.takeIf(::isLink)?.pathSegments?.singleOrNull()
    }
}

private fun PartAnswer.words(): String = when (this) {
    is PartAnswer.Opens -> "opens"
    PartAnswer.Unknown -> "refused, no part has this key"
    is PartAnswer.NotHere -> "refused, it is not set up here"
    is PartAnswer.Shut -> "refused, the kid lock is on"
}

private fun Context.whyNot(answer: PartAnswer): String = when (answer) {
    is PartAnswer.Opens -> ""
    PartAnswer.Unknown -> getString(R.string.part_unknown)
    is PartAnswer.NotHere -> getString(R.string.part_not_here, resources.nameOf(answer.part))
    is PartAnswer.Shut -> getString(R.string.part_shut, resources.nameOf(answer.part))
}
