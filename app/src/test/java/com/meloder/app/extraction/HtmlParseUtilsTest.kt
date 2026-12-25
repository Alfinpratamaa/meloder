package com.meloder.app.extraction

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test

class HtmlParseUtilsTest {

    @Test
    fun `readBoundedBody returns full body when within limit`() {
        val response = fakeResponse("hello meloder")
        response.use {
            assertEquals("hello meloder", HtmlParseUtils.readBoundedBody(it, maxBytes = 64))
        }
    }

    @Test
    fun `readBoundedBody caps output strictly at maxBytes`() {
        val payload = "A".repeat(25_000)
        val response = fakeResponse(payload)
        response.use {
            val result = HtmlParseUtils.readBoundedBody(it, maxBytes = 1024)
            assertEquals(1024, result.length)
        }
    }

    private fun fakeResponse(body: String): Response =
        Response.Builder()
            .request(Request.Builder().url("https://example.com/").build())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body.toResponseBody("text/html; charset=utf-8".toMediaType()))
            .build()
}
