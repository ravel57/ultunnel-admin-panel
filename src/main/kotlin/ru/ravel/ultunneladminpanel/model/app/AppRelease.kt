package ru.ravel.ultunneladminpanel.model.app

import jakarta.persistence.*
import java.time.Instant

/**
 * One uploaded build of the client application. The file itself lives on disk —
 * installers run to hundreds of megabytes and have no business inside a row — and
 * [storedName] is its name inside the configured storage directory.
 *
 * Exactly one release per platform carries [isLatest]. That is what the download
 * hosts hand out and what the update check compares against, so publishing a build
 * and rolling back to the previous one are both a flag move, not a re-upload.
 */
@Entity
@Table(
	name = "app_release",
	uniqueConstraints = [
		UniqueConstraint(name = "uk_app_release_platform_version", columnNames = ["platform", "version"]),
	],
	indexes = [
		Index(name = "idx_app_release_platform", columnList = "platform"),
	],
)
class AppRelease(

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	var id: Long? = null,

	/*
	 * Converted, not @Enumerated: an enum column carries a check constraint
	 * listing the values known when the table was created, and ddl-auto=update
	 * never widens it. Adding a platform would then fail every upload of it in
	 * the database. See AppPlatformConverter.
	 */
	@Convert(converter = AppPlatformConverter::class)
	@Column(name = "platform", nullable = false, length = 32)
	var platform: AppPlatform = AppPlatform.WINDOWS,

	/** What the user sees, e.g. "1.4.2". Unique per platform. */
	@Column(name = "version", nullable = false, length = 64)
	var version: String = "",

	/**
	 * The monotonic build number where a platform has one (Android versionCode).
	 * When both sides of an update check have it, it decides; otherwise the
	 * dotted [version] is compared part by part.
	 */
	@Column(name = "version_code")
	var versionCode: Long? = null,

	/** The name the file is served under, e.g. "UlTunnel-1.4.2-setup.exe". */
	@Column(name = "file_name", nullable = false, length = 255)
	var fileName: String = "",

	/** The name inside the storage directory; unique, so two uploads never collide. */
	@Column(name = "stored_name", nullable = false, unique = true, length = 255)
	var storedName: String = "",

	@Column(name = "content_type", nullable = false, length = 128)
	var contentType: String = "application/octet-stream",

	@Column(name = "size_bytes", nullable = false)
	var sizeBytes: Long = 0,

	/** Hex SHA-256 of the file: the client can verify what it downloaded, and it doubles as the ETag. */
	@Column(name = "sha256", nullable = false, length = 64)
	var sha256: String = "",

	@Column(name = "release_notes", length = 4000)
	var releaseNotes: String? = null,

	/** A mandatory build tells the client it must not keep running the old one. */
	@Column(name = "mandatory", nullable = false)
	var mandatory: Boolean = false,

	@Column(name = "is_latest", nullable = false)
	var isLatest: Boolean = false,

	@Column(name = "uploaded_at", nullable = false)
	var uploadedAt: Instant = Instant.now(),

	@Column(name = "uploaded_by", length = 128)
	var uploadedBy: String? = null,

	@Column(name = "downloads", nullable = false)
	var downloads: Long = 0,
)
