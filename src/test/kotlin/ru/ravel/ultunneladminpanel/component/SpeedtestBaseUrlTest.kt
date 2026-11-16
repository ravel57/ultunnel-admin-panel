package ru.ravel.ultunneladminpanel.component

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class SpeedtestBaseUrlTest {
    @Test
    fun preservesPublishedPanelOriginAndAlias() {
        assertEquals("https://sub.example.com:19922/custom/json", SpeedtestBaseUrl.normalize(" https://sub.example.com:19922/custom/json/ "))
        assertEquals("http://[2001:db8::1]:19922/sub", SpeedtestBaseUrl.normalize("http://[2001:db8::1]:19922/sub"))
        assertNull(SpeedtestBaseUrl.normalize(" "))
    }

    @Test
    fun rejectsCredentialsQueriesAndInvalidOrigins() {
        listOf("vpn.example.com/sub", "ftp://panel.example.com/sub", "https://user:pass@panel.example.com/sub",
            "https://panel.example.com/sub?secret=abc", "https://panel.example.com/sub#abc", "https://panel.example.com:0/sub").forEach {
            assertThrows(IllegalArgumentException::class.java) { SpeedtestBaseUrl.normalize(it) }
        }
    }
}
