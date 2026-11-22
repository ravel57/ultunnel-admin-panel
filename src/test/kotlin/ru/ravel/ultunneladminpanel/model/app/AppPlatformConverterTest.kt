package ru.ravel.ultunneladminpanel.model.app

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AppPlatformConverterTest {

	private val converter = AppPlatformConverter()

	@Test
	fun `every platform survives a round trip`() {
		AppPlatform.entries.forEach { platform ->
			val stored = converter.convertToDatabaseColumn(platform)
			assertEquals(platform, converter.convertToEntityAttribute(stored), "round trip of $platform")
		}
	}

	@Test
	fun `stores the enum name, the same text the old enum column held`() {
		// Rows written before the column was converted must keep reading back.
		assertEquals("MACOS", converter.convertToDatabaseColumn(AppPlatform.MACOS))
		assertEquals("MACOS_X64", converter.convertToDatabaseColumn(AppPlatform.MACOS_X64))
		assertEquals(AppPlatform.MACOS, converter.convertToEntityAttribute("MACOS"))
		assertEquals(AppPlatform.MACOS_X64, converter.convertToEntityAttribute("MACOS_X64"))
	}

	@Test
	fun `a row stored under another spelling still resolves`() {
		assertEquals(AppPlatform.MACOS_X64, converter.convertToEntityAttribute("macos-x64"))
		assertEquals(AppPlatform.WINDOWS, converter.convertToEntityAttribute("windows"))
	}

	@Test
	fun `nothing in, nothing out`() {
		assertNull(converter.convertToDatabaseColumn(null))
		assertNull(converter.convertToEntityAttribute(null))
		assertNull(converter.convertToEntityAttribute("   "))
	}

	@Test
	fun `an unknown stored value fails loudly rather than as a null`() {
		val error = assertFailsWith<IllegalStateException> { converter.convertToEntityAttribute("SOLARIS") }
		assertEquals(true, error.message?.contains("SOLARIS"), "the message should name the value: ${error.message}")
	}
}
