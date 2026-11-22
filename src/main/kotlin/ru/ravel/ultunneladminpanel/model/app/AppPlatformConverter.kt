package ru.ravel.ultunneladminpanel.model.app

import jakarta.persistence.AttributeConverter
import jakarta.persistence.Converter

/**
 * Stores [AppPlatform] as its own name, the same text an @Enumerated(STRING)
 * column would hold — but without the check constraint Hibernate attaches to an
 * enum column.
 *
 * That constraint is the reason this converter exists. Hibernate writes the
 * values known when the table is created, and `ddl-auto: update` never revisits
 * it: adding a platform then makes every upload of it fail in the database with
 * "violates check constraint app_release_platform_check", while the application
 * itself is perfectly happy. A converted column carries no such list, so the set
 * of platforms can grow without touching the schema.
 */
@Converter(autoApply = false)
class AppPlatformConverter : AttributeConverter<AppPlatform, String> {

	override fun convertToDatabaseColumn(attribute: AppPlatform?): String? = attribute?.name

	override fun convertToEntityAttribute(dbData: String?): AppPlatform? {
		val stored = dbData?.trim() ?: return null
		if (stored.isEmpty()) return null
		// Matched by enum name first, the way it was written; parse() then covers
		// a row stored under one of the platform's other spellings.
		return AppPlatform.entries.firstOrNull { it.name == stored }
			?: AppPlatform.parse(stored)
			?: throw IllegalStateException(
				"Stored platform \"$stored\" is not a known platform. " +
					"Known: " + AppPlatform.entries.joinToString(", ") { it.name }
			)
	}
}
