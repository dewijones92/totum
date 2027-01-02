package com.dewijones92.totum.ui.devices

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.data.home.DeviceFacts
import com.dewijones92.totum.data.home.DeviceMark
import com.dewijones92.totum.data.home.KnownDevice
import com.dewijones92.totum.data.home.SignedInDevice
import com.dewijones92.totum.data.home.nameOr
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.domain.formatBytes
import com.dewijones92.totum.jobs.agoText
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** What it is called on the page: the label it was given here, else the name it signed in with. */
@Composable
internal fun titleOf(device: SignedInDevice, mark: DeviceMark?): String {
    val name = mark.nameOr(sentName(device))
    val emoji = mark?.emoji.orEmpty()
    return when {
        emoji.isNotBlank() -> "$emoji $name"
        device.isTv -> stringResource(R.string.devices_tv, name)
        else -> name
    }
}

@Composable
internal fun sentName(device: SignedInDevice): String =
    device.name.ifBlank { stringResource(R.string.devices_no_name) }

/** What the row of a device says besides its name: the main facts, on three lines at most. */
@Composable
internal fun rowFacts(device: SignedInDevice, known: KnownDevice?, latest: AppVersion?, all: Collection<KnownDevice>) =
    listOfNotNull(
        lastHeardMs(device, known)?.let { heardText(it) },
        known?.facts?.let { facts ->
            listOfNotNull(
                kindText(facts.kind),
                batteryText(facts, short = true),
                networkText(facts.network),
                totumText(facts.totum, latest, all, short = true),
            ).joinToString("  ·  ").takeIf { it.isNotEmpty() }
        },
        known?.facts?.let { facts ->
            listOfNotNull(
                waitingText(facts.waiting?.takeIf { it > 0 }),
                playsOnText(facts.playsOn),
            ).joinToString("  ·  ").takeIf { it.isNotEmpty() }
        },
    )

/** Everything there is to say about a device, a line for each. */
@Composable
internal fun allFacts(
    device: SignedInDevice,
    known: KnownDevice?,
    latest: AppVersion?,
    all: Collection<KnownDevice>,
): List<String> {
    val signIn = listOfNotNull(
        lastHeardMs(device, known)?.let { heardText(it) },
        device.signedInAtMs?.let { stringResource(R.string.devices_signed_in_since, dayOf(it)) },
    )
    val facts = known?.facts ?: return signIn
    return signIn + listOfNotNull(
        kindText(facts.kind),
        facts.model.ifKnown { stringResource(R.string.devices_model, it) },
        facts.android.ifKnown { stringResource(R.string.devices_android, it) },
        totumText(facts.totum, latest, all, short = false),
        batteryText(facts, short = false),
        facts.freeBytes?.let { stringResource(R.string.devices_free, formatBytes(it)) },
        waitingText(facts.waiting),
        playsOnText(facts.playsOn),
        networkText(facts.network),
        facts.homeAddress.ifKnown { stringResource(R.string.devices_home_address, it) },
        facts.timeZone.ifKnown { stringResource(R.string.devices_time_zone, it) },
        facts.country.ifKnown { stringResource(R.string.devices_country, flagOf(it), countryName(it)) },
        stringResource(R.string.devices_told, LocalContext.current.agoText(known.toldAtMs)),
    )
}

@Composable
private fun String.ifKnown(text: @Composable (String) -> String): String? = if (isBlank()) null else text(this)

@Composable
private fun heardText(atMs: Long): String {
    val dot = Heard.of(atMs, System.currentTimeMillis()).dot
    return dot + " " + stringResource(R.string.devices_last_used, LocalContext.current.agoText(atMs))
}

@Composable
private fun kindText(kind: String): String? = when (kind) {
    DeviceFacts.PHONE -> stringResource(R.string.devices_kind_phone)
    DeviceFacts.TABLET -> stringResource(R.string.devices_kind_tablet)
    DeviceFacts.TV -> stringResource(R.string.devices_kind_tv)
    else -> null
}

@Composable
private fun networkText(network: String): String? = when (network) {
    DeviceFacts.WIFI -> stringResource(R.string.devices_on_wifi)
    DeviceFacts.MOBILE -> stringResource(R.string.devices_on_mobile)
    else -> null
}

@Composable
private fun waitingText(waiting: Int?): String? =
    waiting?.let { pluralStringResource(R.plurals.devices_waiting, it, it) }

@Composable
private fun playsOnText(device: String): String? = device.ifKnown { stringResource(R.string.devices_plays_on, it) }

@Composable
private fun batteryText(facts: DeviceFacts, short: Boolean): String? {
    val level = facts.battery ?: return null
    return when {
        facts.charging != true -> stringResource(R.string.devices_battery, level)
        short -> stringResource(R.string.devices_battery_charging_short, level)
        else -> stringResource(R.string.devices_battery_charging, level)
    }
}

@Composable
private fun totumText(totum: String, latest: AppVersion?, all: Collection<KnownDevice>, short: Boolean): String? {
    if (totum.isBlank()) return null
    val newer = newerThan(totum, latest, all)
    return when {
        newer == null -> stringResource(R.string.devices_totum, totum)
        short -> stringResource(R.string.devices_totum_old_short, totum)
        else -> stringResource(R.string.devices_totum_old, totum, newer.toString())
    }
}

@Composable
private fun countryName(country: String): String =
    Locale.Builder().setRegion(country.takeIf { flagOf(it) != "🏳️" }).build()
        .getDisplayCountry(LocalConfiguration.current.locales[0]).ifBlank { country }

@Composable
private fun dayOf(atMs: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    val days = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    return days.format(Instant.ofEpochMilli(atMs).atZone(ZoneId.systemDefault()))
}
