package ru.ravel.ultunneladminpanel.controller.app

import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import org.springframework.web.multipart.MultipartFile
import ru.ravel.ultunneladminpanel.dto.app.AppPlatformView
import ru.ravel.ultunneladminpanel.dto.app.AppReleaseView
import ru.ravel.ultunneladminpanel.model.app.AppPlatform
import ru.ravel.ultunneladminpanel.service.app.AppReleaseService
import java.security.Principal

/**
 * Uploading and managing the client application's builds. Behind the admin
 * session, like the rest of /api/v1 — the public side lives in
 * [AppDownloadController].
 */
@RestController
@RequestMapping("/api/v1/apps")
class AppReleaseAdminController(
	private val appReleaseService: AppReleaseService,
) {

	/** Every platform with its published build and its history. */
	@GetMapping
	fun overview(): ResponseEntity<List<AppPlatformView>> = ResponseEntity.ok(appReleaseService.overview())

	/**
	 * Adds a build. `publish=true` (the default) makes it the one the download
	 * hosts hand out straight away; false uploads it quietly, to be published with
	 * [publish] later.
	 */
	@PostMapping("/upload", consumes = ["multipart/form-data"])
	fun upload(
		@RequestParam("platform") platform: String,
		@RequestParam("version") version: String,
		@RequestParam("versionCode", required = false) versionCode: Long?,
		@RequestParam("releaseNotes", required = false) releaseNotes: String?,
		@RequestParam("mandatory", required = false, defaultValue = "false") mandatory: Boolean,
		@RequestParam("publish", required = false, defaultValue = "true") publish: Boolean,
		@RequestParam("file") file: MultipartFile,
		principal: Principal?,
	): ResponseEntity<AppReleaseView> = ResponseEntity.ok(
		appReleaseService.upload(
			platform = AppPlatform.require(platform),
			version = version,
			versionCode = versionCode,
			releaseNotes = releaseNotes,
			mandatory = mandatory,
			publish = publish,
			uploadedBy = principal?.name,
			file = file,
		)
	)

	/** Makes an already uploaded build the current one; this is also the rollback. */
	@PostMapping("/{releaseId}/publish")
	fun publish(@PathVariable releaseId: Long): ResponseEntity<AppReleaseView> =
		ResponseEntity.ok(appReleaseService.publish(releaseId))

	/** Edits what the update check shows about a build, without re-uploading it. */
	@PostMapping("/{releaseId}")
	fun edit(
		@PathVariable releaseId: Long,
		@RequestBody request: AppReleaseEditRequest,
	): ResponseEntity<AppReleaseView> =
		ResponseEntity.ok(appReleaseService.update(releaseId, request.releaseNotes, request.mandatory))

	@DeleteMapping("/{releaseId}")
	fun delete(@PathVariable releaseId: Long): ResponseEntity<Void> {
		appReleaseService.delete(releaseId)
		return ResponseEntity.noContent().build()
	}

}

data class AppReleaseEditRequest(
	val releaseNotes: String? = null,
	val mandatory: Boolean? = null,
)
