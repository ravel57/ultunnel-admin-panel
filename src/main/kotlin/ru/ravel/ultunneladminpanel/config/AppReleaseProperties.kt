package ru.ravel.ultunneladminpanel.config

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component
import ru.ravel.ultunneladminpanel.model.app.AppPlatform

/**
 * Where uploaded builds live and under which public address each platform is
 * handed out. The addresses are the ones clients already use — win/mac/apk/chrome
 * .ultunnel.ru — so the update check can point a client straight at them.
 */
@Component
@ConfigurationProperties(prefix = "app.releases")
class AppReleaseProperties {

	/** Directory the uploaded files are written to; relative paths resolve against the working directory. */
	var storageDir: String = "data/app-releases"

	/** How many builds per platform are kept. Older ones are deleted on upload; 0 keeps everything. */
	var keepPerPlatform: Int = 10

	/** Public base address per platform slug, e.g. windows -> https://win.ultunnel.ru */
	var downloadUrls: MutableMap<String, String> = mutableMapOf()

	/** The address the published build of [platform] is served at, without a trailing slash. */
	fun baseUrl(platform: AppPlatform): String {
		val configured = downloadUrls.entries
			.firstOrNull { AppPlatform.parse(it.key) == platform }
			?.value
			?.trim()
			?.trimEnd('/')
		return if (configured.isNullOrEmpty()) "/apps/download/${platform.slug}" else configured
	}
}
