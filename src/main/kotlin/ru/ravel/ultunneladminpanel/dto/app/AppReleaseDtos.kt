package ru.ravel.ultunneladminpanel.dto.app

import java.time.Instant

/** One uploaded build, as the admin panel lists it. */
data class AppReleaseView(
	val id: Long,
	val platform: String,
	val platformTitle: String,
	val version: String,
	val versionCode: Long?,
	val fileName: String,
	val contentType: String,
	val sizeBytes: Long,
	val sha256: String,
	val releaseNotes: String?,
	val mandatory: Boolean,
	val isLatest: Boolean,
	val uploadedAt: Instant,
	val uploadedBy: String?,
	val downloads: Long,
	/** Where this exact build can be fetched from, e.g. https://win.ultunnel.ru/1.4.2 */
	val downloadUrl: String,
)

/** A platform with its current build and its history, for the admin panel's list. */
data class AppPlatformView(
	val platform: String,
	val platformTitle: String,
	/** The address the published build is handed out at, e.g. https://win.ultunnel.ru */
	val downloadUrl: String,
	val suggestedExtensions: List<String>,
	val latest: AppReleaseView?,
	val releases: List<AppReleaseView>,
)

/**
 * The answer to the update check.
 *
 * [updateAvailable] is false when the caller sent no version at all — without one
 * there is nothing to compare, and a client that only wants to know what the
 * current build is reads [version] and [downloadUrl].
 */
data class AppUpdateCheckResponse(
	val platform: String,
	val version: String?,
	val versionCode: Long?,
	val fileName: String?,
	val sizeBytes: Long?,
	val sha256: String?,
	val releaseNotes: String?,
	val mandatory: Boolean,
	val publishedAt: Instant?,
	val downloadUrl: String?,
	val currentVersion: String?,
	val updateAvailable: Boolean,
)
