package ru.ravel.ultunneladminpanel.controller

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*
import org.springframework.mock.web.MockHttpServletResponse
import ru.ravel.ultunneladminpanel.config.JacksonConfig
import ru.ravel.ultunneladminpanel.model.Proxy
import ru.ravel.ultunneladminpanel.model.config.ConfigDataNativeProxy
import ru.ravel.ultunneladminpanel.service.ProxyServerService
import ru.ravel.ultunneladminpanel.service.UserService

class ProfileSpeedtestMetadataTest {
    private val mapper = JacksonConfig().objectMapper()

    private fun response(base: String?): String {
        val servers = mock(ProxyServerService::class.java)
        val users = mock(UserService::class.java)
        val config = ConfigDataNativeProxy(outboundJson = """{"type":"trojan","tag":"proxy","server":"vpn.example.com","server_port":443,"password":"test"}""").apply {
            serverName = "Netherlands"
            proxy = Proxy(id = 123)
        }
        `when`(servers.getProxyServer("test-key")).thenReturn(listOf(config))
        `when`(servers.speedtestBaseUrls()).thenReturn(mapOf(123L to base))
        val response = MockHttpServletResponse()
        ApiController(servers, users, mapper).getUsersProxyServersSingbox("test-key", "desktop", response)
        return response.contentAsString
    }

    @Test
    fun `configured panel address reaches the public profile response outside core config`() {
        val row = mapper.readTree(response("https://panel.example.com/sub"))[0]
        assertEquals("https://panel.example.com/sub", row["speedtestBaseUrl"].asText())
        assertFalse(mapper.readTree(row["configs"][0].asText()).has("speedtestBaseUrl"))
    }

    @Test
    fun `new API always exposes the base field even when unconfigured`() {
        val row = mapper.readTree(response(null))[0]
        assertTrue(row.has("speedtestBaseUrl"))
        assertTrue(row["speedtestBaseUrl"].isNull)
    }
}
