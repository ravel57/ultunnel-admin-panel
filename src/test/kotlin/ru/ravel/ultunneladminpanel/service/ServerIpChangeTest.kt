package ru.ravel.ultunneladminpanel.service

import jakarta.persistence.EntityManager
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import ru.ravel.ultunneladminpanel.model.Proxy
import ru.ravel.ultunneladminpanel.model.ProxyServer
import ru.ravel.ultunneladminpanel.model.ProxyType
import ru.ravel.ultunneladminpanel.model.User
import ru.ravel.ultunneladminpanel.model.config.ConfigData
import ru.ravel.ultunneladminpanel.model.config.ConfigDataAmneziaWireguard
import ru.ravel.ultunneladminpanel.model.config.ConfigDataNativeProxy
import ru.ravel.ultunneladminpanel.repository.ConfigDataRepository
import ru.ravel.ultunneladminpanel.repository.ProxyRepository
import ru.ravel.ultunneladminpanel.repository.ProxyServerRepository
import ru.ravel.ultunneladminpanel.repository.UserRepository
import java.util.Base64
import java.util.Optional

/**
 * The address a user dials is frozen into the config the moment it is issued, so moving the
 * server has to rewrite the protocols and every stored config, not only the server row.
 */
class ServerIpChangeTest {

	private val proxyServerRepository = mock(ProxyServerRepository::class.java)
	private val proxyRepository = mock(ProxyRepository::class.java)
	private val userRepository = mock(UserRepository::class.java)
	private val configDataRepository = mock(ConfigDataRepository::class.java)

	private val service = ProxyServerService(
		mock(SshService::class.java), proxyServerRepository, proxyRepository,
		userRepository, configDataRepository, mock(EntityManager::class.java),
	)

	private fun hysteriaConfig(address: String, proxy: Proxy): ConfigDataNativeProxy =
		ConfigDataNativeProxy(
			outboundJson = """{"type":"hysteria2","tag":"proxy","server":"$address","server_port":443,""" +
				""""password":"secret","tls":{"enabled":true,"server_name":"panel.example.com"}}""",
		).apply {
			id = 100
			type = "hysteria2"
			server = address
			url = "hysteria2://secret@$address:443?sni=panel.example.com"
			this.proxy = proxy
		}

	private fun arrange(serverIp: String?): Triple<ProxyServer, Proxy, ConfigDataNativeProxy> {
		val proxy = Proxy(id = 10, type = ProxyType.HYSTERIA2, proxyPort = 443, serverIp = serverIp)
		val server = ProxyServer(
			id = 1, name = "nl-1", host = "panel.example.com", proxies = mutableListOf(proxy),
			login = "admin", password = "secret", useSubDomain = false, port = 2053, serverIp = serverIp,
		)
		val config = hysteriaConfig(serverIp ?: "panel.example.com", proxy)
		val user = User(id = 7, name = "alice", proxiesConfigs = mutableListOf<ConfigData>(config))
		`when`(proxyServerRepository.lockServer(1)).thenReturn(1)
		`when`(proxyServerRepository.findById(1)).thenReturn(Optional.of(server))
		`when`(configDataRepository.findAllByProxy_IdIn(setOf(10L))).thenReturn(listOf(config))
		`when`(userRepository.findAll()).thenReturn(mutableListOf(user))
		return Triple(server, proxy, config)
	}

	@Test
	fun movesTheServerItsProtocolsAndEveryIssuedConfig() {
		val (server, proxy, config) = arrange(serverIp = "1.2.3.4")

		val result = service.changeServerIp(1, " 5.6.7.8 ")

		assertEquals("5.6.7.8", server.serverIp)
		assertEquals("5.6.7.8", proxy.serverIp)
		assertEquals("5.6.7.8", config.server)
		assertEquals("hysteria2://secret@5.6.7.8:443?sni=panel.example.com", config.url)
		assertTrue(config.outboundJson.contains(""""server":"5.6.7.8""""))
		assertFalse(config.outboundJson.contains("1.2.3.4"))
		assertEquals("1.2.3.4", result.previousAddress)
		assertEquals("5.6.7.8", result.currentAddress)
		assertEquals(1, result.updatedProtocols)
		assertEquals(1, result.updatedConfigs)
		assertEquals(1, result.affectedUsers)
	}

	@Test
	fun clearingTheIpPutsTheServerHostBackIntoTheLinks() {
		val (server, proxy, config) = arrange(serverIp = "1.2.3.4")

		val result = service.changeServerIp(1, "  ")

		assertNull(server.serverIp)
		assertNull(proxy.serverIp)
		assertEquals("panel.example.com", config.server)
		assertEquals("hysteria2://secret@panel.example.com:443?sni=panel.example.com", config.url)
		assertEquals("panel.example.com", result.currentAddress)
		assertEquals(1, result.updatedConfigs)
	}

	@Test
	fun settingAnIpOnAHostOnlyServerMovesTheConfigsOffTheHost() {
		val (_, _, config) = arrange(serverIp = null)

		val result = service.changeServerIp(1, "5.6.7.8")

		assertEquals("5.6.7.8", config.server)
		assertEquals("hysteria2://secret@5.6.7.8:443?sni=panel.example.com", config.url)
		assertEquals("panel.example.com", result.previousAddress)
		assertEquals(1, result.updatedConfigs)
	}

	@Test
	fun repeatingTheSameAddressChangesNothing() {
		val (_, _, config) = arrange(serverIp = "1.2.3.4")
		val url = config.url

		val result = service.changeServerIp(1, "1.2.3.4")

		assertEquals(url, config.url)
		assertEquals(0, result.updatedProtocols)
		assertEquals(0, result.updatedConfigs)
		assertEquals(0, result.affectedUsers)
	}

	/**
	 * Every column the move writes has to fit: config_data.url is varchar(255), while the
	 * AmneziaWG vpn:// link is the whole client config in base64 and is rebuilt on read.
	 */
	@Test
	fun movingATunnelDoesNotWriteTheOversizedLinkIntoTheUrlColumn() {
		val proxy = Proxy(id = 10, type = ProxyType.AMNEZIA_WG, proxyPort = 51820, serverIp = "1.2.3.4")
		val server = ProxyServer(id = 1, name = "nl-1", host = "panel.example.com", proxies = mutableListOf(proxy),
			login = "admin", password = "secret", useSubDomain = false, port = 2053, serverIp = "1.2.3.4")
		val clientConfig = "[Interface]\nAddress = 10.8.0.2/32\nPrivateKey = ${"k".repeat(44)}\n\n" +
			"[Peer]\nPublicKey = ${"p".repeat(44)}\nAllowedIPs = 0.0.0.0/0\nEndpoint = 1.2.3.4:51820\n"
		val config = ConfigDataAmneziaWireguard(server = "1.2.3.4", serverPort = 51820, clientConfig = clientConfig)
			.apply { id = 101; this.proxy = proxy }
		val user = User(id = 7, name = "alice", proxiesConfigs = mutableListOf<ConfigData>(config))
		`when`(proxyServerRepository.lockServer(1)).thenReturn(1)
		`when`(proxyServerRepository.findById(1)).thenReturn(Optional.of(server))
		`when`(configDataRepository.findAllByProxy_IdIn(setOf(10L))).thenReturn(listOf(config))
		`when`(userRepository.findAll()).thenReturn(mutableListOf(user))

		val result = service.changeServerIp(1, "5.6.7.8")

		assertEquals(1, result.updatedConfigs)
		assertEquals("5.6.7.8", config.server)
		assertTrue(config.clientConfig!!.contains("Endpoint = 5.6.7.8:51820"))
		assertTrue((config.url?.length ?: 0) <= 255)
		/* What the user downloads carries the new address. */
		assertTrue(String(Base64.getUrlDecoder().decode(config.fillFields().url!!.removePrefix("vpn://")))
			.contains("Endpoint = 5.6.7.8:51820"))
	}

	@Test
	fun rejectsAnAddressThatIsNotAHost() {
		arrange(serverIp = "1.2.3.4")
		assertThrows(IllegalArgumentException::class.java) { service.changeServerIp(1, "https://5.6.7.8") }
	}
}
