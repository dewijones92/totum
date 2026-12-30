package com.dewijones92.totum.data.update

public enum class VersionIsIn { TAG, NAME }

public data class ReleasedApp(
    val title: String,
    val apkName: String,
    val versionIsIn: VersionIsIn,
    val key: String,
) {
    public val isReplacedInPlace: Boolean get() = versionIsIn == VersionIsIn.NAME

    internal fun fileOf(version: AppVersion): String = "${apkName.removeSuffix(APK)}-$version$APK"

    public companion object {
        private const val APK = ".apk"

        public val TOTUM: ReleasedApp = ReleasedApp("Totum", "totum.apk", VersionIsIn.TAG, "app-update")

        public const val BROWSER_TAG: String = "browser"

        public fun browserFor(chips: List<String>): ReleasedApp? {
            val kind = chips.firstNotNullOfOrNull(BROWSER_KINDS::get) ?: return null
            return ReleasedApp("Totum Browser", "totum-browser-$kind.apk", VersionIsIn.NAME, "browser-update")
        }

        private val BROWSER_KINDS = mapOf("arm64-v8a" to "arm64", "armeabi-v7a" to "arm32")
    }
}
