package ru.ravel.ultunneladminpanel.dto

/**
 * Change of the address users connect to. An empty [serverIp] clears the override,
 * so the server's own host is used again.
 */
data class ChangeServerIpRequest(
	val serverId: Long,
	val serverIp: String? = null,
)

/** What the change actually rewrote, so the admin sees it reached the issued configs. */
data class ServerIpChangeResult(
	val serverId: Long?,
	val previousAddress: String?,
	val currentAddress: String,
	val serverIp: String?,
	val updatedProtocols: Int,
	val updatedConfigs: Int,
	val affectedUsers: Int,
)
