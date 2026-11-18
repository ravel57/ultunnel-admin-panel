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
	MACOS("macos", "macOS", setOf("mac", "macos", "osx", "darwin", "dmg", "pkg"), listOf("dmg", "pkg", "zip")),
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
