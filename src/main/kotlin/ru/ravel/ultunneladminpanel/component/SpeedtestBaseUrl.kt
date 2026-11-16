package ru.ravel.ultunneladminpanel.component

import java.net.URI

object SpeedtestBaseUrl {
    fun normalize(value: String?): String? {
        val source = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val message = "Укажите адрес панели для замера скорости: http(s)://host[:port]/subPath, без ID подписки, параметров и пароля"
        val url = try { URI(source) } catch (_: Exception) { throw IllegalArgumentException(message) }
        require(url.scheme?.lowercase() in setOf("http", "https") && !url.host.isNullOrBlank() &&
            url.rawUserInfo == null && url.rawQuery == null && url.rawFragment == null &&
            (url.port == -1 || url.port in 1..65535) && source.length <= 2048) { message }
        return url.toASCIIString().trimEnd('/')
    }
}
