package ru.ravel.ultunneladminpanel.repository.app

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import ru.ravel.ultunneladminpanel.model.app.AppPlatform
import ru.ravel.ultunneladminpanel.model.app.AppRelease

interface AppReleaseRepository : JpaRepository<AppRelease, Long> {

	fun findAllByOrderByPlatformAscUploadedAtDesc(): List<AppRelease>

	fun findAllByPlatformOrderByUploadedAtDesc(platform: AppPlatform): List<AppRelease>

	fun findByPlatformAndIsLatestTrue(platform: AppPlatform): AppRelease?

	fun findByPlatformAndVersion(platform: AppPlatform, version: String): AppRelease?

	fun findAllByIsLatestTrue(): List<AppRelease>

	@Modifying
	@Query("update AppRelease r set r.isLatest = false where r.platform = :platform and r.id <> :keepId")
	fun clearLatestExcept(@Param("platform") platform: AppPlatform, @Param("keepId") keepId: Long): Int

	@Modifying
	@Query("update AppRelease r set r.downloads = r.downloads + 1 where r.id = :id")
	fun countDownload(@Param("id") id: Long): Int
}
