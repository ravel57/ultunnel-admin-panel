package ru.ravel.ultunneladminpanel.config

import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml
import ru.ravel.ultunneladminpanel.model.app.AppPlatform
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The addresses in application.yaml, read the way the application reads them.
 *
 * Every platform must answer at its own address: the update check hands the
 * client the URL to download from, so two platforms sharing one address would
 * send, say, an Intel Mac to the Apple Silicon build without any error anywhere.
 */
class AppReleasePropertiesTest {

	private fun properties(): AppReleaseProperties {
		val yaml = javaClass.getResourceAsStream("/application.yaml")
			?.use { Yaml().load<Map<String, Any>>(it) }
			?: error("application.yaml is not on the test classpath")

		@Suppress("UNCHECKED_CAST")
		val configured = ((yaml["app"] as Map<String, Any>)["releases"] as Map<String, Any>)["download-urls"]
			as Map<String, String>

		return AppReleaseProperties().apply { downloadUrls = configured.toMutableMap() }
	}

	@Test
	fun `every platform has an address of its own`() {
		val properties = properties()
		val byUrl = AppPlatform.entries.groupBy { properties.baseUrl(it) }

		byUrl.forEach { (url, platforms) ->
			assertEquals(1, platforms.size, "$url is shared by ${platforms.map { it.slug }}")
		}
	}

	@Test
	fun `the two mac builds are served from different hosts`() {
		val properties = properties()
		val arm = properties.baseUrl(AppPlatform.MACOS)
		val intel = properties.baseUrl(AppPlatform.MACOS_X64)

		assertEquals("https://mac.ultunnel.ru", arm)
		assertEquals("https://mac-x64.ultunnel.ru", intel)
	}

	@Test
	fun `no platform falls back to a relative path`() {
		val properties = properties()
		AppPlatform.entries.forEach { platform ->
			val url = properties.baseUrl(platform)
			// The fallback is "/apps/download/<slug>"; it works, but it is not an
			// address a client application can be handed.
			assertTrue(url.startsWith("https://"), "${platform.slug} has no configured address: $url")
		}
	}
}
