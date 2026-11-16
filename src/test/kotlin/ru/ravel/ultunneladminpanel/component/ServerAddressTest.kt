package ru.ravel.ultunneladminpanel.component

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import ru.ravel.ultunneladminpanel.model.Proxy
import ru.ravel.ultunneladminpanel.model.ProxyType
import ru.ravel.ultunneladminpanel.model.config.ConfigDataAmneziaWireguard
import ru.ravel.ultunneladminpanel.model.config.ConfigDataNativeProxy
import ru.ravel.ultunneladminpanel.model.config.ConfigDataWireguard
import ru.ravel.ultunneladminpanel.model.config.ConfigDataVless
import ru.ravel.ultunneladminpanel.model.config.ConfigDataWireguardPeer
import ru.ravel.ultunneladminpanel.model.config.TlsSettings
import ru.ravel.ultunneladminpanel.service.NativeProxyConfigBuilder
import java.util.Base64

class ServerAddressTest {

	private val mapper = ObjectMapper()

	@Test
	fun replacesTheDialledHostOfALinkAndNothingElse() {
		assertEquals(
			"vless://uuid@5.6.7.8:443?security=tls&sni=panel.example.com&type=xhttp&path=%2F",
			ServerAddress.rewriteLink("vless://uuid@1.2.3.4:443?security=tls&sni=panel.example.com&type=xhttp&path=%2F", "5.6.7.8"),
		)
		/* The TLS name is the certificate's domain, not the address: it has to survive the move. */
		assertEquals(
			"hysteria2://secret@5.6.7.8:443?sni=panel.example.com&obfs=salamander",
			ServerAddress.rewriteLink("hysteria2://secret@panel.example.com:443?sni=panel.example.com&obfs=salamander", "5.6.7.8"),
		)
		/* A generated password may contain '@'; the host is what follows the last one. */
		assertEquals(
			"naive+https://alice:p%40ss@5.6.7.8:443?sni=panel.example.com",
			ServerAddress.rewriteLink("naive+https://alice:p%40ss@1.2.3.4:443?sni=panel.example.com", "5.6.7.8"),
		)
		assertEquals("ssh://alice:pass@5.6.7.8:22", ServerAddress.rewriteLink("ssh://alice:pass@1.2.3.4:22", "5.6.7.8"))
		assertEquals("trojan://pass@[2001:db8::2]:443", ServerAddress.rewriteLink("trojan://pass@1.2.3.4:443", "2001:db8::2"))
		assertEquals("trojan://pass@5.6.7.8:443", ServerAddress.rewriteLink("trojan://pass@[2001:db8::1]:443", "5.6.7.8"))
	}

	@Test
	fun leavesLinksWithoutADialledHostAlone() {
		assertEquals("", ServerAddress.rewriteLink("", "5.6.7.8"))
		assertNull(ServerAddress.rewriteLink(null, "5.6.7.8"))
		/* Rebuilt from the AmneziaWG client config instead of being parsed. */
		assertEquals("vpn://aaaa", ServerAddress.rewriteLink("vpn://aaaa", "5.6.7.8"))
		assertEquals("vless://uuid@5.6.7.8:443", ServerAddress.rewriteLink("vless://uuid@5.6.7.8:443", "5.6.7.8"))
	}

	@Test
	fun movesTheAddressOfAStoredTrustTunnelLink() {
		val settings = mapper.readTree("""{"http3":true}""")
		val stream = mapper.readTree("""{"tlsSettings":{"serverName":"panel.example.com"}}""")
		val issued = NativeProxyConfigBuilder.build("trusttunnel", "1.2.3.4", 443, "alice",
			"secret", null, settings, stream, mapper)
		val expected = NativeProxyConfigBuilder.build("trusttunnel", "5.6.7.8", 443, "alice",
			"secret", null, settings, stream, mapper)

		assertTrue(issued.url!!.startsWith("tt://?"))
		assertEquals(expected.url, ServerAddress.rewriteLink(issued.url, "5.6.7.8"))
	}

	@Test
	fun movesTheOutboundOfANativeProtocolWithoutTouchingItsCredentialsOrTlsName() {
		val config = ConfigDataNativeProxy(
			outboundJson = """{"type":"hysteria2","tag":"proxy","server":"1.2.3.4","server_port":443,""" +
				""""password":"secret","tls":{"enabled":true,"server_name":"panel.example.com"}}""",
			auxiliaryOutboundsJson = """[{"type":"shadowtls","tag":"proxy-shadowtls","server":"1.2.3.4","server_port":443}]""",
		).apply {
			type = "hysteria2"
			server = "1.2.3.4"
			url = "hysteria2://secret@1.2.3.4:443?sni=panel.example.com"
		}

		assertTrue(ServerAddress.applyTo(config, "5.6.7.8"))

		assertEquals("5.6.7.8", config.server)
		assertEquals("hysteria2://secret@5.6.7.8:443?sni=panel.example.com", config.url)
		val outbound = mapper.readTree(config.outboundJson)
		assertEquals("5.6.7.8", outbound.path("server").asText())
		assertEquals(443, outbound.path("server_port").asInt())
		assertEquals("secret", outbound.path("password").asText())
		assertEquals("panel.example.com", outbound.path("tls").path("server_name").asText())
		assertEquals("5.6.7.8", mapper.readTree(config.auxiliaryOutboundsJson).first().path("server").asText())
		/* Nothing left to move the second time around. */
		assertFalse(ServerAddress.applyTo(config, "5.6.7.8"))
	}

	@Test
	fun movesAWireguardEndpointAndItsPeers() {
		val config = ConfigDataNativeProxy(
			outboundJson = """{"type":"wireguard","tag":"proxy","address":["10.8.0.2/32"],"private_key":"key",""" +
				""""mtu":1420,"peers":[{"address":"1.2.3.4","port":51820,"public_key":"peer"}]}""",
			endpoint = true,
		).apply { type = "wireguard"; server = "1.2.3.4"; url = "" }

		assertTrue(ServerAddress.applyTo(config, "5.6.7.8"))

		val movedPeers = mapper.readTree(config.outboundJson).path("peers")
		assertEquals("5.6.7.8", movedPeers.first().path("address").asText())
		assertEquals(51820, movedPeers.first().path("port").asInt())
		assertEquals(listOf("10.8.0.2/32"), mapper.readTree(config.outboundJson).path("address").map { it.asText() })

		val stored = ConfigDataWireguard(server = "1.2.3.4", serverPort = 51820).apply {
			peers = listOf(ConfigDataWireguardPeer(server = "1.2.3.4", serverPort = 51820, publicKey = "peer"))
		}
		assertTrue(ServerAddress.applyTo(stored, "5.6.7.8"))
		assertEquals("5.6.7.8", stored.server)
		assertEquals(listOf("5.6.7.8"), stored.peersJson?.map { it.address })
	}

	@Test
	fun movesTheAmneziaClientConfigWithoutStoringItsLink() {
		/* Keys are 44 base64 characters each, as the panel exports them. */
		val clientConfig = "[Interface]\nAddress = 10.8.0.2/32\nDNS = 1.1.1.1\nPrivateKey = ${"k".repeat(44)}\n\n" +
			"[Peer]\nPublicKey = ${"p".repeat(44)}\nPresharedKey = ${"s".repeat(44)}\n" +
			"AllowedIPs = 0.0.0.0/0\nEndpoint = 1.2.3.4:51820\nPersistentKeepalive = 25\n"
		val config = ConfigDataAmneziaWireguard(server = "1.2.3.4", serverPort = 51820, clientConfig = clientConfig)

		assertTrue(ServerAddress.applyTo(config, "5.6.7.8"))

		assertEquals("5.6.7.8", config.server)
		assertTrue(config.clientConfig!!.contains("Endpoint = 5.6.7.8:51820"))
		assertTrue(config.clientConfig!!.contains("AllowedIPs = 0.0.0.0/0"))
		/*
		 * The url column is varchar(255) and the vpn:// link is the whole client config in
		 * base64, so the move must not put it there: writing it made the whole change fail.
		 */
		assertNull(config.url)
		/* The link the user downloads is rebuilt on read, out of the moved client config. */
		val link = config.fillFields().url!!
		assertEquals(
			"vpn://" + Base64.getUrlEncoder().withoutPadding().encodeToString(config.clientConfig!!.toByteArray()),
			link,
		)
		assertTrue(link.length > 255, "the link is longer than the column it must not be written to")
	}

	@Test
	fun movesALegacyConfigWhoseLinkIsRebuiltFromTheStoredAddress() {
		val proxy = Proxy(id = 10, type = ProxyType.VLESS, serverIp = "1.2.3.4")
		val config = ConfigDataVless(server = "1.2.3.4", serverPort = 443, uuid = "uuid",
			tls = TlsSettings(serverName = "panel.example.com")).apply { this.proxy = proxy }

		assertTrue(ServerAddress.applyTo(config, "5.6.7.8"))
		assertEquals("5.6.7.8", config.server)

		/* The protocol row no longer carries an override (the admin cleared the server IP):
		   the link is then built from the address stored on the config itself. */
		proxy.serverIp = null
		val link = config.fillFields().url!!
		assertTrue(link.startsWith("vless://uuid@5.6.7.8:443"), link)
		assertTrue(link.contains("sni=panel.example.com"), link)
	}

	@Test
	fun normalizesTheTypedAddressAndRejectsNonAddresses() {
		assertEquals("1.2.3.4", ServerAddress.normalize(" 1.2.3.4 "))
		assertEquals("2001:db8::1", ServerAddress.normalize("2001:db8::1"))
		assertEquals("vpn.example.com", ServerAddress.normalize("vpn.example.com"))
		assertNull(ServerAddress.normalize(" "))
		assertNull(ServerAddress.normalize(null))
		listOf("https://1.2.3.4", "1.2.3.4/32", "1.2.3.4:443/panel", "user@1.2.3.4", "1.2.3.4 5.6.7.8", "[2001:db8::1]")
			.forEach { assertThrows(IllegalArgumentException::class.java) { ServerAddress.normalize(it) } }
	}
}
