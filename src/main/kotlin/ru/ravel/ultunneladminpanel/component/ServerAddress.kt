package ru.ravel.ultunneladminpanel.component

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import ru.ravel.ultunneladminpanel.model.config.ConfigData
import ru.ravel.ultunneladminpanel.model.config.ConfigDataAmneziaWireguard
import ru.ravel.ultunneladminpanel.model.config.ConfigDataNativeProxy
import ru.ravel.ultunneladminpanel.model.config.ConfigDataWireguard
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Base64

/**
 * Moving already-issued user material to another server address.
 *
 * Links (`vless://…`, `hysteria2://…`, `tt://…`), the stored sing-box outbound JSON and the
 * AmneziaWG client `.conf` all have the address of the moment they were issued baked into them:
 * nothing recomputes them on download. When the server moves to another IP, every one of those
 * has to be rewritten in place, otherwise the user keeps dialling the old address.
 *
 * Only the address that is *dialled* is replaced. The TLS server name is deliberately left
 * alone: it comes from the panel's inbound (usually the certificate's domain), it is not the
 * address, and overwriting it with an IP would break the handshake.
 */
object ServerAddress {

	private const val MESSAGE = "Укажите IP или имя хоста сервера, без схемы, пути и пробелов"

	private val mapper = ObjectMapper()

	/** `Endpoint = 1.2.3.4:51820` of an AmneziaWG/WireGuard client config. */
	private val ENDPOINT_LINE = Regex("(?m)^([ \\t]*Endpoint[ \\t]*=[ \\t]*)(\\S+)")

	/**
	 * Normalizes an address the admin typed, or null when the field is left empty
	 * (which means "fall back to the server's host").
	 */
	fun normalize(value: String?): String? {
		val address = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
		require(address.length <= 255) { MESSAGE }
		require(!address.contains("://") && !address.contains('/') && !address.contains('@')) { MESSAGE }
		require(address.none { it.isWhitespace() }) { MESSAGE }
		/* A bare IPv6 is written without brackets here; the links add them where they are needed. */
		require(address.none { it == '[' || it == ']' }) { MESSAGE }
		require(address.any { it.isLetterOrDigit() }) { MESSAGE }
		return address
	}

	/**
	 * Points one stored user config at [address], everywhere that config keeps the address it
	 * dials: the `server` column, the share link, the sing-box outbound JSON of a native
	 * protocol, the AmneziaWG client config and the WireGuard peer rows.
	 *
	 * Returns whether anything changed, so the caller can tell how far the move reached.
	 */
	fun applyTo(config: ConfigData, address: String): Boolean {
		var changed = false
		fun <T> moved(current: T, next: T): T {
			if (current != next) changed = true
			return next
		}

		config.server = moved(config.server, address)
		config.url = moved(config.url, rewriteLink(config.url, address))
		when (config) {
			is ConfigDataNativeProxy -> {
				config.outboundJson = moved(config.outboundJson, rewriteOutbounds(config.outboundJson, address))
				config.auxiliaryOutboundsJson =
					moved(config.auxiliaryOutboundsJson, rewriteOutbounds(config.auxiliaryOutboundsJson, address))
			}
			is ConfigDataAmneziaWireguard -> {
				/*
				 * Moving the client config is enough, and the url column must be left alone:
				 * the vpn:// link is that whole config in base64, far longer than the 255
				 * characters the column holds. It is never stored — fillFields rebuilds it
				 * from the client config on every read — so writing it here is what made the
				 * move fail with "value too long for type character varying(255)".
				 */
				config.clientConfig = moved(config.clientConfig, rewriteTunnelConfig(config.clientConfig, address))
				config.peers?.forEach { peer -> peer.server = moved(peer.server, address) }
			}
			is ConfigDataWireguard -> config.peers?.forEach { peer -> peer.server = moved(peer.server, address) }
		}
		return changed
	}

	/**
	 * Replaces the host of a share link, leaving its scheme, credentials, port, query and
	 * fragment untouched — `sni=` and `host=` included, since those are TLS names, not addresses.
	 */
	fun rewriteLink(url: String?, address: String): String? {
		if (url.isNullOrBlank()) return url
		/* TrustTunnel carries its address inside a binary blob instead of a URL authority. */
		if (url.startsWith("tt://")) return rewriteTrustTunnelLink(url, address)
		/* The AmneziaVPN link is the whole client config in base64; it is rebuilt from that text. */
		if (url.startsWith("vpn://")) return url

		val schemeEnd = url.indexOf("://")
		if (schemeEnd <= 0) return url
		val authorityStart = schemeEnd + 3
		if (authorityStart >= url.length) return url
		val authorityEnd = url.withIndex()
			.firstOrNull { (index, char) -> index >= authorityStart && (char == '/' || char == '?' || char == '#') }
			?.index ?: url.length
		/* The last '@' of the authority: a generated password may itself contain one. */
		val credentialsEnd = url.lastIndexOf('@', authorityEnd - 1)
		val hostStart = if (credentialsEnd >= authorityStart) credentialsEnd + 1 else authorityStart
		if (hostStart >= authorityEnd) return url
		val hostEnd = if (url[hostStart] == '[') {
			url.indexOf(']', hostStart).takeIf { it in hostStart until authorityEnd }?.plus(1) ?: return url
		} else {
			url.indexOf(':', hostStart).takeIf { it in hostStart until authorityEnd } ?: authorityEnd
		}
		val host = bracketed(address)
		if (url.substring(hostStart, hostEnd) == host) return url
		return url.substring(0, hostStart) + host + url.substring(hostEnd)
	}

	/**
	 * Rewrites the address of a stored sing-box outbound (or of the auxiliary list of one):
	 * the outbound's own "server", and the "address" of every peer of a WireGuard endpoint.
	 */
	fun rewriteOutbounds(json: String?, address: String): String {
		val source = json?.takeIf { it.isNotBlank() } ?: return json ?: ""
		val root = runCatching { mapper.readTree(source) }.getOrNull() ?: return source
		var changed = false

		fun rewriteOutbound(node: ObjectNode) {
			if (node.hasNonNull("server") && node.path("server").asText() != address) {
				node.put("server", address)
				changed = true
			}
			(node.get("peers") as? ArrayNode)?.forEach { peer ->
				if (peer is ObjectNode && peer.hasNonNull("address") && peer.path("address").asText() != address) {
					peer.put("address", address)
					changed = true
				}
			}
		}

		when (root) {
			is ObjectNode -> rewriteOutbound(root)
			is ArrayNode -> root.forEach { if (it is ObjectNode) rewriteOutbound(it) }
			else -> return source
		}
		return if (changed) mapper.writeValueAsString(root) else source
	}

	/** Rewrites the `Endpoint` of an AmneziaWG/WireGuard client config, keeping its port. */
	fun rewriteTunnelConfig(config: String?, address: String): String? {
		if (config.isNullOrBlank()) return config
		return ENDPOINT_LINE.replace(config) { match ->
			match.groupValues[1] + withHost(match.groupValues[2], address)
		}
	}

	private fun bracketed(address: String): String = if (address.contains(':')) "[$address]" else address

	/** Replaces the host of a `host:port` pair, keeping the port it was issued with. */
	private fun withHost(value: String, address: String): String {
		val port = value.substringAfterLast(':', "")
		val host = bracketed(address)
		return if (port.isEmpty() || port.contains(']')) host else "$host:$port"
	}

	/**
	 * A TrustTunnel link is a base64 blob of varint-tagged fields (the same encoding
	 * [ru.ravel.ultunneladminpanel.service.NativeProxyConfigBuilder] writes), and field 2
	 * is the `host:port` it dials. Anything unreadable is left exactly as it was.
	 */
	private fun rewriteTrustTunnelLink(url: String, address: String): String {
		val blob = url.removePrefix("tt://?")
		if (blob == url || blob.isEmpty()) return url
		val bytes = runCatching { Base64.getUrlDecoder().decode(blob) }.getOrNull() ?: return url

		var cursor = 0
		fun varint(): Int? {
			if (cursor >= bytes.size) return null
			val first = bytes[cursor].toInt() and 255
			return when {
				first < 0x40 -> first.also { cursor += 1 }
				first < 0x80 -> {
					if (cursor + 1 >= bytes.size) return null
					(((first and 0x3F) shl 8) or (bytes[cursor + 1].toInt() and 255)).also { cursor += 2 }
				}
				else -> null
			}
		}

		val fields = mutableListOf<Pair<Int, ByteArray>>()
		while (cursor < bytes.size) {
			val tag = varint() ?: return url
			val length = varint() ?: return url
			if (cursor + length > bytes.size) return url
			fields += tag to bytes.copyOfRange(cursor, cursor + length)
			cursor += length
		}
		if (fields.none { it.first == ADDRESS_FIELD }) return url

		val output = ByteArrayOutputStream()
		fun writeVarint(value: Int) {
			if (value > 16383) return
			if (value < 64) output.write(value) else {
				output.write((value shr 8) or 0x40)
				output.write(value and 255)
			}
		}
		fields.forEach { (tag, value) ->
			val data = if (tag == ADDRESS_FIELD) {
				withHost(String(value, UTF_8), address).toByteArray(UTF_8)
			} else {
				value
			}
			if (data.size > 16383) return url
			writeVarint(tag)
			writeVarint(data.size)
			output.write(data)
		}
		return "tt://?" + Base64.getUrlEncoder().withoutPadding().encodeToString(output.toByteArray())
	}

	private const val ADDRESS_FIELD = 2
}
