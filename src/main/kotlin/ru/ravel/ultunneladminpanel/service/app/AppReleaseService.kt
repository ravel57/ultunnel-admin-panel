package ru.ravel.ultunneladminpanel.service.app

import jakarta.annotation.PostConstruct
import org.slf4j.LoggerFactory
import org.springframework.core.io.FileSystemResource
import org.springframework.core.io.Resource
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.multipart.MultipartFile
import org.springframework.web.server.ResponseStatusException
import ru.ravel.ultunneladminpanel.config.AppReleaseProperties
import ru.ravel.ultunneladminpanel.dto.app.AppPlatformView
import ru.ravel.ultunneladminpanel.dto.app.AppReleaseView
import ru.ravel.ultunneladminpanel.dto.app.AppUpdateCheckResponse
import ru.ravel.ultunneladminpanel.model.app.AppPlatform
import ru.ravel.ultunneladminpanel.model.app.AppRelease
import ru.ravel.ultunneladminpanel.repository.app.AppReleaseRepository
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.Locale
import java.util.UUID

/**
 * Keeps the published builds of the client application: the file on disk, its
 * metadata in the database, and the answer to "is there anything newer than what
 * I am running".
 */
@Service
class AppReleaseService(
	private val repository: AppReleaseRepository,
	private val properties: AppReleaseProperties,
) {

	private val logger = LoggerFactory.getLogger(javaClass)

	private val storage: Path by lazy { Paths.get(properties.storageDir).toAbsolutePath().normalize() }

	@PostConstruct
	fun prepareStorage() {
		runCatching { Files.createDirectories(storage) }
			.onFailure { logger.error("Cannot create the app release directory {}", storage, it) }
			.onSuccess { logger.info("App releases are stored in {}", storage) }
	}

	/* ------------------------------------------------------------- reading */

	@Transactional(readOnly = true)
	fun overview(): List<AppPlatformView> {
		val byPlatform = repository.findAllByOrderByPlatformAscUploadedAtDesc().groupBy { it.platform }
		return AppPlatform.entries.map { platform ->
			val releases = byPlatform[platform].orEmpty().sortedWith(newestFirst())
			AppPlatformView(
				platform = platform.slug,
				platformTitle = platform.title,
				downloadUrl = properties.baseUrl(platform),
				suggestedExtensions = platform.commonExtensions,
				latest = releases.firstOrNull { it.isLatest }?.let { view(it) },
				releases = releases.map { view(it) },
			)
		}
	}

	@Transactional(readOnly = true)
	fun latest(platform: AppPlatform): AppRelease? = repository.findByPlatformAndIsLatestTrue(platform)

	/**
	 * The update check. [currentVersion] and [currentVersionCode] are what the
	 * caller is running; either may be absent, and then the answer only describes
	 * the published build.
	 */
	@Transactional(readOnly = true)
	fun checkUpdate(
		platform: AppPlatform,
		currentVersion: String?,
		currentVersionCode: Long?,
	): AppUpdateCheckResponse {
		val release = latest(platform)
			?: return AppUpdateCheckResponse(
				platform = platform.slug,
				version = null, versionCode = null, fileName = null, sizeBytes = null, sha256 = null,
				releaseNotes = null, mandatory = false, publishedAt = null, downloadUrl = null,
				currentVersion = currentVersion, updateAvailable = false,
			)

		val known = !currentVersion.isNullOrBlank() || currentVersionCode != null
		val newer = when {
			!known -> false
			// Where both sides carry a build number it is the authority; a version
			// string can be reformatted between builds, a build number cannot.
			currentVersionCode != null && release.versionCode != null -> release.versionCode!! > currentVersionCode
			else -> AppVersions.isNewer(release.version, currentVersion)
		}

		return AppUpdateCheckResponse(
			platform = platform.slug,
			version = release.version,
			versionCode = release.versionCode,
			fileName = release.fileName,
			sizeBytes = release.sizeBytes,
			sha256 = release.sha256,
			releaseNotes = release.releaseNotes,
			mandatory = release.mandatory && newer,
			publishedAt = release.uploadedAt,
			downloadUrl = properties.baseUrl(platform),
			currentVersion = currentVersion,
			updateAvailable = newer,
		)
	}

	/**
	 * The file to send down, with its row. [version] picks an exact build; without
	 * it the published one is served.
	 */
	@Transactional(readOnly = true)
	fun fileOf(platform: AppPlatform, version: String?): Pair<AppRelease, Resource> {
		val release = if (version.isNullOrBlank()) {
			latest(platform) ?: throw ResponseStatusException(
				HttpStatus.NOT_FOUND, "No published build for ${platform.title} yet"
			)
		} else {
			repository.findByPlatformAndVersion(platform, version.trim()) ?: throw ResponseStatusException(
				HttpStatus.NOT_FOUND, "${platform.title} ${version.trim()} was not found"
			)
		}

		val resource = FileSystemResource(pathOf(release))
		if (!resource.exists() || !resource.isReadable) {
			throw ResponseStatusException(
				HttpStatus.NOT_FOUND, "The file of ${platform.title} ${release.version} is missing on disk"
			)
		}
		return release to resource
	}

	/** Counted outside the download's own transaction so a broken pipe cannot roll it back. */
	@Transactional
	fun countDownload(releaseId: Long) {
		runCatching { repository.countDownload(releaseId) }
			.onFailure { logger.warn("Could not count a download of release {}", releaseId, it) }
	}

	/* ------------------------------------------------------------- writing */

	@Transactional
	fun upload(
		platform: AppPlatform,
		version: String,
		versionCode: Long?,
		releaseNotes: String?,
		mandatory: Boolean,
		publish: Boolean,
		uploadedBy: String?,
		file: MultipartFile,
	): AppReleaseView {
		val cleanVersion = version.trim().removePrefix("v").trim()
		require(cleanVersion.isNotEmpty()) { "Version is required" }
		require(cleanVersion.length <= 64) { "Version is too long" }
		require(!file.isEmpty) { "The uploaded file is empty" }

		repository.findByPlatformAndVersion(platform, cleanVersion)?.let {
			throw IllegalArgumentException("${platform.title} $cleanVersion is already uploaded")
		}

		val fileName = safeFileName(file.originalFilename, platform, cleanVersion)
		val storedName = "${platform.slug}-$cleanVersion-${UUID.randomUUID()}${extensionOf(fileName)}"
		val target = storage.resolve(storedName)

		Files.createDirectories(storage)
		val sha256 = file.inputStream.use { input -> writeHashed(input, target) }

		val release = AppRelease(
			platform = platform,
			version = cleanVersion,
			versionCode = versionCode,
			fileName = fileName,
			storedName = storedName,
			contentType = contentTypeOf(fileName, file.contentType),
			sizeBytes = runCatching { Files.size(target) }.getOrDefault(file.size),
			sha256 = sha256,
			releaseNotes = releaseNotes?.trim()?.take(4000)?.takeIf { it.isNotEmpty() },
			mandatory = mandatory,
			isLatest = publish,
			uploadedAt = Instant.now(),
			uploadedBy = uploadedBy,
		)

		val saved = try {
			repository.saveAndFlush(release)
		} catch (error: Exception) {
			// Nothing refers to the file once the row is gone; do not leave it behind.
			runCatching { Files.deleteIfExists(target) }
			throw error
		}

		if (publish) {
			repository.clearLatestExcept(platform, saved.id!!)
		}
		pruneOldBuilds(platform)
		return view(saved)
	}

	/** Makes an already uploaded build the one the download hosts hand out. */
	@Transactional
	fun publish(releaseId: Long): AppReleaseView {
		val release = repository.findById(releaseId).orElseThrow {
			ResponseStatusException(HttpStatus.NOT_FOUND, "Release $releaseId was not found")
		}
		release.isLatest = true
		val saved = repository.saveAndFlush(release)
		repository.clearLatestExcept(release.platform, saved.id!!)
		return view(saved)
	}

	@Transactional
	fun update(releaseId: Long, releaseNotes: String?, mandatory: Boolean?): AppReleaseView {
		val release = repository.findById(releaseId).orElseThrow {
			ResponseStatusException(HttpStatus.NOT_FOUND, "Release $releaseId was not found")
		}
		if (releaseNotes != null) {
			release.releaseNotes = releaseNotes.trim().take(4000).takeIf { it.isNotEmpty() }
		}
		if (mandatory != null) {
			release.mandatory = mandatory
		}
		return view(repository.saveAndFlush(release))
	}

	@Transactional
	fun delete(releaseId: Long) {
		val release = repository.findById(releaseId).orElse(null) ?: return
		val platform = release.platform
		val wasLatest = release.isLatest
		repository.delete(release)
		repository.flush()
		runCatching { Files.deleteIfExists(pathOf(release)) }
			.onFailure { logger.warn("Could not delete {}", release.storedName, it) }

		// Never leave a platform without a published build while older ones remain.
		if (wasLatest) {
			repository.findAllByPlatformOrderByUploadedAtDesc(platform)
				.sortedWith(newestFirst())
				.firstOrNull()
				?.let { publish(it.id!!) }
		}
	}

	/* ------------------------------------------------------------ internals */

	private fun pruneOldBuilds(platform: AppPlatform) {
		val keep = properties.keepPerPlatform
		if (keep <= 0) return
		val releases = repository.findAllByPlatformOrderByUploadedAtDesc(platform).sortedWith(newestFirst())
		if (releases.size <= keep) return
		releases.drop(keep)
			// The published build is never pruned, however old it is.
			.filterNot { it.isLatest }
			.forEach { stale ->
				repository.delete(stale)
				runCatching { Files.deleteIfExists(pathOf(stale)) }
					.onFailure { logger.warn("Could not delete the pruned {}", stale.storedName, it) }
			}
	}

	private fun pathOf(release: AppRelease): Path = storage.resolve(release.storedName).normalize()

	/** Streams to disk and hashes in one pass: the file is read once, however large. */
	private fun writeHashed(input: InputStream, target: Path): String {
		val digest = MessageDigest.getInstance("SHA-256")
		DigestInputStream(input, digest).use { hashing ->
			Files.copy(hashing, target, StandardCopyOption.REPLACE_EXISTING)
		}
		return digest.digest().joinToString("") { "%02x".format(it) }
	}

	/**
	 * The name the file is served under. Only the base name of what the browser
	 * sent is kept, so an upload can never name a path of its own.
	 */
	private fun safeFileName(original: String?, platform: AppPlatform, version: String): String {
		val base = original
			?.replace('\\', '/')
			?.substringAfterLast('/')
			?.trim()
			?.replace(Regex("[\\p{Cntrl}]"), "")
			?.takeIf { it.isNotEmpty() && it != "." && it != ".." }
			?: "ultunnel-${platform.slug}-$version.${platform.commonExtensions.first()}"
		return base.take(255)
	}

	private fun extensionOf(fileName: String): String {
		val dot = fileName.lastIndexOf('.')
		return if (dot > 0 && dot < fileName.length - 1) fileName.substring(dot).lowercase(Locale.ROOT) else ""
	}

	private fun contentTypeOf(fileName: String, declared: String?): String {
		val byExtension = when (extensionOf(fileName)) {
			".exe" -> "application/vnd.microsoft.portable-executable"
			".msi" -> "application/x-msi"
			".dmg" -> "application/x-apple-diskimage"
			".pkg" -> "application/vnd.apple.installer+xml"
			".apk" -> "application/vnd.android.package-archive"
			".aab" -> "application/octet-stream"
			".crx" -> "application/x-chrome-extension"
			".zip" -> "application/zip"
			else -> null
		}
		// A browser often sends application/octet-stream for anything it cannot name.
		return byExtension
			?: declared?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
			?: "application/octet-stream"
	}

	/** Newest first: by build number where both have one, then by version, then by upload time. */
	private fun newestFirst(): Comparator<AppRelease> = Comparator { left, right ->
		val byCode = when {
			left.versionCode != null && right.versionCode != null -> right.versionCode!!.compareTo(left.versionCode!!)
			else -> 0
		}
		if (byCode != 0) return@Comparator byCode
		val byVersion = AppVersions.compare(right.version, left.version)
		if (byVersion != 0) byVersion else right.uploadedAt.compareTo(left.uploadedAt)
	}

	private fun view(release: AppRelease): AppReleaseView = AppReleaseView(
		id = release.id!!,
		platform = release.platform.slug,
		platformTitle = release.platform.title,
		version = release.version,
		versionCode = release.versionCode,
		fileName = release.fileName,
		contentType = release.contentType,
		sizeBytes = release.sizeBytes,
		sha256 = release.sha256,
		releaseNotes = release.releaseNotes,
		mandatory = release.mandatory,
		isLatest = release.isLatest,
		uploadedAt = release.uploadedAt,
		uploadedBy = release.uploadedBy,
		downloads = release.downloads,
		downloadUrl = "${properties.baseUrl(release.platform)}/${release.version}",
	)
}
