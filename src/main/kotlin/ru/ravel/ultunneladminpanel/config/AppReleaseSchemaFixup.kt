package ru.ravel.ultunneladminpanel.config

import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import javax.sql.DataSource

/**
 * Drops the check constraint older databases carry on `app_release.platform`.
 *
 * The column used to be mapped with @Enumerated(STRING), and Hibernate attaches
 * to such a column a check listing the enum values known when the table was
 * created. `ddl-auto: update` never widens that list, so the day a platform was
 * added every upload of it died in the database — the application had no idea
 * anything was wrong — with:
 *
 *     new row for relation "app_release" violates check constraint
 *     "app_release_platform_check"
 *
 * The column is converted now (see AppPlatformConverter) and no new constraint
 * is created, but a database made before that still has the old one. This drops
 * it once, on startup, so no environment needs the SQL run by hand.
 *
 * It never fails startup: a panel that cannot tidy its schema is still a working
 * panel, and the warning says exactly what to run.
 */
@Component
class AppReleaseSchemaFixup(
	private val dataSource: DataSource,
) {

	private val logger = LoggerFactory.getLogger(javaClass)

	/** Catalog names only, but the value still ends up in DDL text — keep it boring. */
	private val safeName = Regex("^[A-Za-z0-9_]{1,63}$")

	@EventListener(ApplicationReadyEvent::class)
	fun dropStalePlatformCheck() {
		runCatching { dropAll(findStaleConstraints()) }
			.onFailure { logger.warn("Could not inspect app_release for a stale platform constraint", it) }
	}

	private fun findStaleConstraints(): List<String> {
		// to_regclass yields null rather than throwing when the table is not there yet.
		val sql = """
			select c.conname
			from pg_constraint c
			where c.conrelid = to_regclass('app_release')
			  and c.contype = 'c'
			  and pg_get_constraintdef(c.oid) ilike '%platform%'
		""".trimIndent()

		dataSource.connection.use { connection ->
			connection.prepareStatement(sql).use { statement ->
				statement.executeQuery().use { rows ->
					val names = mutableListOf<String>()
					while (rows.next()) {
						names.add(rows.getString(1))
					}
					return names
				}
			}
		}
	}

	private fun dropAll(names: List<String>) {
		if (names.isEmpty()) return

		dataSource.connection.use { connection ->
			names.forEach { name ->
				if (!safeName.matches(name)) {
					logger.warn("Leaving the constraint {} alone: its name is not a plain identifier", name)
					return@forEach
				}
				runCatching {
					connection.createStatement().use { it.execute("alter table app_release drop constraint \"$name\"") }
					logger.info("Dropped the stale check constraint {} on app_release.platform", name)
				}.onFailure {
					logger.warn(
						"Could not drop {}; uploads of a platform added after this database was created will fail. " +
							"Run: alter table app_release drop constraint \"{}\";", name, name, it
					)
				}
			}
		}
	}
}
