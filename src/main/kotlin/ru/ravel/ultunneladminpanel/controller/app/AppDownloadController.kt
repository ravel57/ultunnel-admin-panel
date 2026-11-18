package ru.ravel.ultunneladminpanel.controller.app

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.io.Resource
import org.springframework.http.*
import org.springframework.web.bind.annotation.*
import ru.ravel.ultunneladminpanel.dto.app.AppUpdateCheckResponse
import ru.ravel.ultunneladminpanel.model.app.AppPlatform
import org.springframework.util.StreamUtils
import ru.ravel.ultunneladminpanel.service.app.AppReleaseService
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * The public side of the application downloads: no session, no key, anyone may
 * fetch a build or ask what the current one is.
 *
 * The addresses users already have stay what they were — win.ultunnel.ru,
 * mac.ultunnel.ru, apk.ultunnel.ru, chrome.ultunnel.ru. nginx proxies each host
 * onto its platform here:
 *
 *     location = /        { proxy_pass http://ultunnel/apps/download/windows; }
 *     location = /update  { proxy_pass http://ultunnel/apps/api/v1/update/windows; }
 *
 * The platform in the path takes any of its usual spellings (win, windows, exe;
 * mac, macos, dmg; apk, android; chrome, crx), so a host can be proxied under
 * whichever name the config already uses.
 */
@RestController
@RequestMapping("/apps")
@CrossOrigin
class AppDownloadController(
	private val appReleaseService: AppReleaseService,
) {

	/** The published build for the platform. */
	@GetMapping("/download/{platform}")
	fun download(
		@PathVariable platform: String,
		request: HttpServletRequest,
		response: HttpServletResponse,
	): ResponseEntity<Resource>? = send(AppPlatform.require(platform), null, request, response)

	/** One exact build, so a client can be pinned or rolled back by hand. */
	@GetMapping("/download/{platform}/{version}")
	fun downloadVersion(
		@PathVariable platform: String,
		@PathVariable version: String,
		request: HttpServletRequest,
		response: HttpServletResponse,
	): ResponseEntity<Resource>? = send(AppPlatform.require(platform), version, request, response)

	/**
	 * The update check: what the current build is, and whether it is newer than
	 * the caller's. The caller's own version goes in `version` (and `versionCode`
	 * where the platform has build numbers); without them the answer still
	 * describes the published build, with updateAvailable=false.
	 */
	@GetMapping("/api/v1/update/{platform}")
	fun checkUpdate(
		@PathVariable platform: String,
		@RequestParam(required = false) version: String?,
		@RequestParam(required = false) versionCode: Long?,
	): ResponseEntity<AppUpdateCheckResponse> = ResponseEntity
		.ok()
		.cacheControl(CacheControl.noStore())
		.body(appReleaseService.checkUpdate(AppPlatform.require(platform), version, versionCode))

	/** The same answer for one platform, read without sending a version. */
	@GetMapping("/api/v1/latest/{platform}")
	fun latest(
		@PathVariable platform: String,
		@RequestParam(required = false) version: String?,
		@RequestParam(required = false) versionCode: Long?,
	): ResponseEntity<AppUpdateCheckResponse> = checkUpdate(platform, version, versionCode)

	/** Every platform's current build at once, for a download page listing them all. */
	@GetMapping("/api/v1/latest")
	fun latestAll(): ResponseEntity<Map<String, AppUpdateCheckResponse>> = ResponseEntity
		.ok()
		.cacheControl(CacheControl.noStore())
		.body(AppPlatform.entries.associate { it.slug to appReleaseService.checkUpdate(it, null, null) })

	/**
	 * The version endpoint the application itself polls:
	 * `https://win.ultunnel.ru/version`, and the same under mac/apk/chrome.
	 *
	 * By default it answers with the published version as bare text — "1.4.2" and
	 * nothing else — so a client needs no JSON parser to compare it with its own.
	 * Ask for JSON (`Accept: application/json`, or `?format=json`) and the full
	 * [AppUpdateCheckResponse] comes back instead; send `?version=` with what the
	 * client is running and `updateAvailable` answers the question outright.
	 */
	@GetMapping("/version/{platform}")
	fun version(
		@PathVariable platform: String,
		@RequestParam(required = false) version: String?,
		@RequestParam(required = false) versionCode: Long?,
		@RequestParam(required = false) format: String?,
		@RequestHeader(value = HttpHeaders.ACCEPT, required = false) accept: String?,
	): ResponseEntity<Any> {
		val resolved = AppPlatform.require(platform)
		val answer = appReleaseService.checkUpdate(resolved, version, versionCode)

		val wantsJson = format.equals("json", ignoreCase = true) ||
			(format == null && accept?.contains(MediaType.APPLICATION_JSON_VALUE, ignoreCase = true) == true)

		val response = ResponseEntity.ok()
			// A cached answer would keep clients on an old build after a release.
			.cacheControl(CacheControl.noStore())
			.header("X-App-Version", answer.version ?: "")
			.apply { answer.versionCode?.let { header("X-App-Version-Code", it.toString()) } }
			.header("X-App-Update-Available", answer.updateAvailable.toString())

		return if (wantsJson) {
			response.contentType(MediaType.APPLICATION_JSON).body(answer)
		} else {
			// No build yet: an empty body, not the word "null" for a client to parse.
			response.contentType(MediaType.TEXT_PLAIN).body(answer.version ?: "")
		}
	}

	/* ------------------------------------------------------------ internals */

	/**
	 * Sends the file, honouring a Range header. A ranged reply is written straight
	 * to [response] and the method returns null: the message converter for
	 * resource regions cannot be reached through a ResponseEntity whose body type
	 * is only known at runtime, and an installer is exactly the download that has
	 * to resume rather than start over.
	 */
	private fun send(
		platform: AppPlatform,
		version: String?,
		request: HttpServletRequest,
		response: HttpServletResponse,
	): ResponseEntity<Resource>? {
		val (release, resource) = appReleaseService.fileOf(platform, version)

		val headers = HttpHeaders().apply {
			contentType = MediaType.parseMediaType(release.contentType)
			// One header carrying both spellings: filename for old clients, filename* for the rest.
			set(HttpHeaders.CONTENT_DISPOSITION, utf8Disposition(release.fileName))
			set(HttpHeaders.ACCEPT_RANGES, "bytes")
			// The hash is the identity of the file; a rebuild under the same version changes it.
			eTag = "\"${release.sha256}\""
			cacheControl = CacheControl.noCache().mustRevalidate().headerValue
			set("X-App-Version", release.version)
			release.versionCode?.let { set("X-App-Version-Code", it.toString()) }
			set("X-App-Sha256", release.sha256)
		}

		val range = singleRange(request.getHeader(HttpHeaders.RANGE), release.sizeBytes)
		if (range != null) {
			val (start, end) = range
			if (start > end || start >= release.sizeBytes) {
				response.status = HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE.value()
				response.setHeader(HttpHeaders.CONTENT_RANGE, "bytes */${release.sizeBytes}")
				return null
			}
			appReleaseService.countDownload(release.id!!)
			response.status = HttpStatus.PARTIAL_CONTENT.value()
			headers.forEach { name, values -> values.forEach { response.addHeader(name, it) } }
			response.setHeader(HttpHeaders.CONTENT_RANGE, "bytes $start-$end/${release.sizeBytes}")
			response.setContentLengthLong(end - start + 1)
			resource.inputStream.use { StreamUtils.copyRange(it, response.outputStream, start, end) }
			response.outputStream.flush()
			return null
		}

		appReleaseService.countDownload(release.id!!)
		return ResponseEntity.ok()
			.headers(headers)
			.contentLength(release.sizeBytes)
			.body(resource)
	}

	/**
	 * The one range a client actually asks for, as absolute positions. A request
	 * for several ranges at once is answered with the whole file, which the Range
	 * specification allows and which no download manager asks for anyway.
	 */
	private fun singleRange(header: String?, length: Long): Pair<Long, Long>? {
		if (header.isNullOrBlank()) return null
		val ranges = runCatching { HttpRange.parseRanges(header) }.getOrNull() ?: return null
		val range = ranges.singleOrNull() ?: return null
		return range.getRangeStart(length) to range.getRangeEnd(length)
	}

	/** A plain-ASCII fallback name, for clients that cannot read filename*. */
	private fun asciiName(fileName: String): String = fileName
		.map { if (it.code in 32..126 && it != '"' && it != '\\') it else '_' }
		.joinToString("")
		.ifBlank { "download" }

	private fun utf8Disposition(fileName: String): String {
		val encoded = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20")
		return "attachment; filename=\"${asciiName(fileName)}\"; filename*=UTF-8''$encoded"
	}
}
