package com.artesoft.brasspawn.online

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class PlayerSearchTest {
    private val paths = mutableListOf<String>()
    private fun service(recordReply: HttpReply): OnlineApi {
        val transport = object : HttpTransport {
            override suspend fun send(method: String, url: String, headers: Map<String, String>, body: String?, timeoutMs: Int): HttpReply {
                paths += url.substringAfter("/brasspawn/v1")
                val payload = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                return when (paths.last()) {
                    "/players/search" -> {
                        assertEquals("\"A\"", payload["alias"].toString())
                        HttpReply(200, """{"players":[{"id":"a","alias":"Ada"},{"id":"b","alias":"Ana"}]}""")
                    }
                    "/records" -> {
                        assertEquals("3", payload["minutes"].toString())
                        assertEquals("""["a","b"]""", payload["ids"].toString())
                        recordReply
                    }
                    else -> error("Unexpected request")
                }
            }
        }
        return OnlineApi(transport, "https://example.invalid", "test").also { it.session = "test" }
    }

    @Test fun oneLetterSearchReadsRatingsOnTheChosenClock() = runBlocking {
        val players = service(HttpReply(200, """{"records":{"b":{"rating":1562,"games":5}}}""")).search(" A ", 3)
        assertEquals(listOf("/players/search", "/records"), paths)
        assertEquals(listOf("Ada", "Ana"), players.map { it.alias })
        assertEquals(0, players.first().record.games)
        assertEquals(1562, players.last().record.rating)
    }

    @Test fun onlineDirectoryUsesServerMapKeysAndNicknames() = runBlocking {
        val api = service(HttpReply(200, """{"records":{"b":{"alias":"New player","rating":1300,"games":0}}}"""))
        val players = api.records(3, listOf("a", "b"))
        assertEquals(Player("b", "New player", Record.new.copy(rating = 1300)), players["b"])
        assertFalse("a" in players)
    }

    @Test fun failedRecordLookupPreservesNicknameMatches() = runBlocking {
        val players = service(HttpReply(503, "{}")).search("A", 3)
        assertEquals(listOf("a", "b"), players.map { it.id })
        assertTrue(players.all { it.record.games == 0 })
    }

    @Test fun blankNicknameDoesNotQueryServer() = runBlocking {
        assertTrue(service(HttpReply(200, "{}")).search(" ", 3).isEmpty())
        assertTrue(paths.isEmpty())
    }
}
