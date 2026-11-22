package ru.ravel.ultunneladminpanel.model.app

/**
 * A platform the client application is published for.
 *
 * [slug] is the canonical spelling used in paths and in the API; [aliases] keep the
 * names the download hosts have always used working, so win.ultunnel.ru,
 * mac.ultunnel.ru, apk.ultunnel.ru and chrome.ultunnel.ru can be proxied straight
 * onto these endpoints without renaming anything.
 */
enum class AppPlatform(
	val slug: String,
	val title: String,
	private val aliases: Set<String>,
	/** Extensions offered first in the admin UI; an upload is not restricted to them. */
	val commonExtensions: List<String>,
) {

	WINDOWS("windows", "Windows", setOf("win", "win32", "win64", "windows", "exe", "msi"), listOf("exe", "msi", "zip")),

	/**
	 * The build mac.ultunnel.ru has always served. The bare names — mac, osx,
	 * dmg — stay on it, so nothing that already points here moves when the Intel
	 * build is added beside it.
	 */
	MACOS(
		"macos", "macOS (ARM)",
		setOf("mac", "macos", "osx", "darwin", "dmg", "pkg", "mac-arm64", "mac_arm64", "arm64", "aarch64", "silicon"),
		listOf("dmg", "pkg", "zip"),
	),

	/**
	 * Intel Macs. A separate platform rather than a second file under [MACOS]:
	 * the update check has to answer with the build for the architecture asking,
	 * and one published build per platform is what makes that answer unambiguous.
	 * Deliberately not reachable as a bare "x64" — Windows is x64 too.
	 */
	MACOS_X64(
		"macos-x64", "macOS (Intel)",
		setOf("mac_x64", "mac-x64", "macx64", "macos_x64", "macosx64", "mac-intel", "mac_intel", "macintel", "intel"),
		listOf("dmg", "pkg", "zip"),
	),

	ANDROID("android", "Android", setOf("apk", "android", "aab"), listOf("apk", "aab")),
	CHROME("chrome", "Chrome", setOf("chrome", "crx", "extension", "ext"), listOf("crx", "zip")),
	;

	/** Every spelling this platform answers to, including its own slug and enum name. */
	fun names(): Set<String> = aliases + slug + name.lowercase()

	companion object {

		fun parse(value: String?): AppPlatform? {
			val normalized = value?.trim()?.lowercase()?.removeSuffix(".ultunnel.ru") ?: return null
			if (normalized.isEmpty()) return null
			return entries.firstOrNull { normalized in it.names() }
		}

		fun require(value: String?): AppPlatform = parse(value)
			?: throw IllegalArgumentException(
				"Unknown platform: $value. Known: " + entries.joinToString(", ") { it.slug }
			)
	}
}
