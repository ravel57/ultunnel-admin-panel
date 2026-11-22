package ru.ravel.ultunneladminpanel.model.app

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppPlatformTest {

	@Test
	fun `the bare mac names stay on the Apple Silicon build`() {
		listOf("mac", "macos", "osx", "darwin", "dmg", "MacOS", " mac ").forEach {
			assertEquals(AppPlatform.MACOS, AppPlatform.parse(it), "parse($it)")
		}
	}

	@Test
	fun `every spelling of the Intel build resolves to it`() {
		listOf("mac_x64", "mac-x64", "macx64", "macos-x64", "macos_x64", "MAC_X64", "mac-intel").forEach {
			assertEquals(AppPlatform.MACOS_X64, AppPlatform.parse(it), "parse($it)")
		}
	}

	@Test
	fun `the two mac platforms never collide`() {
		val shared = AppPlatform.MACOS.names() intersect AppPlatform.MACOS_X64.names()
		assertEquals(emptySet(), shared, "a name claimed by both would resolve by declaration order")
	}

	@Test
	fun `no name is claimed by two platforms at all`() {
		val seen = mutableMapOf<String, AppPlatform>()
		AppPlatform.entries.forEach { platform ->
			platform.names().forEach { name ->
				val owner = seen.put(name, platform)
				assertNull(owner, "\"$name\" is claimed by both $owner and $platform")
			}
		}
	}

	@Test
	fun `host names are accepted as they arrive from nginx`() {
		assertEquals(AppPlatform.MACOS_X64, AppPlatform.parse("mac-x64.ultunnel.ru"))
		assertEquals(AppPlatform.MACOS, AppPlatform.parse("mac.ultunnel.ru"))
		assertEquals(AppPlatform.WINDOWS, AppPlatform.parse("win.ultunnel.ru"))
	}

	@Test
	fun `x64 alone is not a platform, since Windows is x64 too`() {
		assertNull(AppPlatform.parse("x64"))
		assertNull(AppPlatform.parse("amd64"))
		assertNull(AppPlatform.parse(""))
		assertNull(AppPlatform.parse(null))
		assertNull(AppPlatform.parse("linux"))
	}
}
