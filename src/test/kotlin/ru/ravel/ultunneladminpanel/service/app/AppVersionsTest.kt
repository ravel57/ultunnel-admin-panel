package ru.ravel.ultunneladminpanel.service.app

import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppVersionsTest {

	@Test
	fun `compares numeric parts as numbers, not as text`() {
		assertTrue(AppVersions.isNewer("1.10.0", "1.9.9"))
		assertFalse(AppVersions.isNewer("1.9.9", "1.10.0"))
	}

	@Test
	fun `treats a missing tail as zero`() {
		assertFalse(AppVersions.isNewer("1.4", "1.4.0"))
		assertFalse(AppVersions.isNewer("1.4.0", "1.4"))
		assertTrue(AppVersions.isNewer("1.4.1", "1.4"))
	}

	@Test
	fun `ignores a leading v and mixed separators`() {
		assertFalse(AppVersions.isNewer("v1.4.2", "1.4.2"))
		assertTrue(AppVersions.isNewer("1.4.2", "1_4_1"))
	}

	@Test
	fun `ranks a release above its own pre-release`() {
		assertTrue(AppVersions.isNewer("1.4.0", "1.4.0-rc1"))
		assertFalse(AppVersions.isNewer("1.4.0-rc1", "1.4.0"))
		assertTrue(AppVersions.isNewer("1.4.0-rc2", "1.4.0-rc1"))
	}

	@Test
	fun `an unknown current version is not newer than anything`() {
		assertTrue(AppVersions.isNewer("1.0.0", null))
		assertFalse(AppVersions.isNewer(null, "1.0.0"))
		assertFalse(AppVersions.isNewer(null, null))
	}
}
