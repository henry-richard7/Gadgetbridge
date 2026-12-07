/*  Copyright (C) 2026 Gadgetbridge contributors

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.devices.moyoung

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import nodomain.freeyourgadget.gadgetbridge.test.TestBase
import java.util.Locale

class MoyoungWatchFaceApiClientTest : TestBase() {
    @Test
    fun resolveLanguageCode_mapsLegacyAndBlankCodes() {
        assertEquals("en", MoyoungWatchFaceApiClient.resolveLanguageCode(Locale.ENGLISH))
        assertEquals("de", MoyoungWatchFaceApiClient.resolveLanguageCode(Locale.GERMAN))
        assertEquals("id", MoyoungWatchFaceApiClient.resolveLanguageCode(Locale.Builder().setLanguage("in").setRegion("ID").build()))
        assertEquals("he", MoyoungWatchFaceApiClient.resolveLanguageCode(Locale.Builder().setLanguage("iw").setRegion("IL").build()))
        assertEquals("en", MoyoungWatchFaceApiClient.resolveLanguageCode(Locale.ROOT))
    }

    @Test
    fun buildTagListUri_includesExpectedQueryParams() {
        val uri = MoyoungWatchFaceApiClient.buildTagListUri(
            tpls = "33",
            fv = "MOY-GOJ3-2.3.3",
            maxSizeBytes = 524288L,
            lang = "en",
            page = 1,
            perPage = 20,
        )
        assertEquals("https", uri.scheme)
        assertEquals("api.moyoung.com", uri.authority)
        assertEquals("/faces/v4/tag-list", uri.path)
        assertEquals("en", uri.getQueryParameter("lang"))
        assertEquals("33", uri.getQueryParameter("tpls"))
        assertEquals("MOY-GOJ3-2.3.3", uri.getQueryParameter("fv"))
        assertEquals("1", uri.getQueryParameter("p"))
        assertEquals("20", uri.getQueryParameter("per_page"))
        assertEquals("524288", uri.getQueryParameter("max_size"))
        assertEquals("yes", uri.getQueryParameter("tested"))
    }

    @Test
    fun buildListUri_includesTagId() {
        val uri = MoyoungWatchFaceApiClient.buildListUri(
            tagId = 42,
            tpls = "33,10",
            fv = "moy-goj3-2.3.3",
            maxSizeBytes = 1048576L,
            lang = "fr",
            page = 3,
            perPage = 20,
        )
        assertEquals("/faces/v4/list", uri.path)
        assertEquals("42", uri.getQueryParameter("tag_id"))
        assertEquals("33,10", uri.getQueryParameter("tpls"))
        assertEquals("3", uri.getQueryParameter("p"))
        assertEquals("fr", uri.getQueryParameter("lang"))
    }

    @Test
    fun buildFaceDetailUri_includesFaceId() {
        val uri = MoyoungWatchFaceApiClient.buildFaceDetailUri(
            faceId = 98765L,
            fv = "MOY-GOJ3-2.3.3",
            maxSizeBytes = 524288L,
            lang = "en",
        )
        assertEquals("/faces/v4/face-detail", uri.path)
        assertEquals("98765", uri.getQueryParameter("id"))
        assertEquals("", uri.getQueryParameter("tpls"))
        assertEquals("MOY-GOJ3-2.3.3", uri.getQueryParameter("fv"))
        assertEquals("524288", uri.getQueryParameter("max_size"))
        assertEquals("yes", uri.getQueryParameter("tested"))
    }

    @Test
    fun parseTagListResponse_parsesTagsAndFaces() {
        val payload = """
            {
              "code": 0,
              "message": "ok",
              "data": [
                {
                  "id": 12,
                  "tag_name": "Digital",
                  "is_premium": false,
                  "faces": [
                    {
                      "id": 1001,
                      "name": "Neon Time",
                      "preview": "https://cdn.example/1001.png",
                      "file": null,
                      "size": 123456,
                      "download": 999,
                      "uploader": "Alice",
                      "tpls": [33, 34]
                    }
                  ]
                },
                {
                  "id": 15,
                  "tag_name": "Analog",
                  "is_premium": true,
                  "faces": [
                    {
                      "id": 1002,
                      "name": "Classic Dial",
                      "preview": "https://cdn.example/1002.png",
                      "file": "https://cdn.example/1002.bin",
                      "size": 200000,
                      "download": 42,
                      "uploader": null,
                      "tpl": 33
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val (tags) = MoyoungWatchFaceApiClient.parseTagListResponse(JSONObject(payload))
        assertEquals(2, tags.size)

        val digital = tags[0]
        assertEquals(12, digital.id)
        assertEquals("Digital", digital.name)
        assertFalse(digital.isPremium)
        assertEquals(1, digital.faces.size)
        assertEquals(1001L, digital.faces[0].id)
        assertEquals("Neon Time", digital.faces[0].name)
        assertEquals("https://cdn.example/1001.png", digital.faces[0].previewUrl)
        assertNull(digital.faces[0].fileUrl)
        assertEquals(123456L, digital.faces[0].sizeBytes)
        assertEquals(999, digital.faces[0].downloads)
        assertEquals("Alice", digital.faces[0].uploader)
        assertEquals(listOf(33, 34), digital.faces[0].tpls)

        val analog = tags[1]
        assertEquals(15, analog.id)
        assertTrue(analog.isPremium)
        assertEquals("https://cdn.example/1002.bin", analog.faces[0].fileUrl)
        assertNull(analog.faces[0].uploader)
        assertEquals(listOf(33), analog.faces[0].tpls)
    }

    @Test
    fun parseListResponse_parsesPageAndTotal() {
        val payload = """
            {
              "code": 0,
              "total": 45,
              "data": [
                {
                  "id": 2001,
                  "name": "Minimal",
                  "preview": "https://cdn.example/2001.png",
                  "file": "https://cdn.example/2001.bin",
                  "size": 80000,
                  "download": 10,
                  "tpls": [33]
                }
              ]
            }
        """.trimIndent()

        val result = MoyoungWatchFaceApiClient.parseListResponse(JSONObject(payload))
        assertEquals(45, result.total)
        assertEquals(1, result.faces.size)
        assertEquals("Minimal", result.faces[0].name)
    }

    @Test
    fun parseFaceDetailFileUrl_handlesObjectArrayAndNullFile() {
        val objJson = JSONObject("""{"code": 0, "data": {"id": 1, "file": "https://cdn.example/a.bin"}}""")
        assertEquals("https://cdn.example/a.bin", MoyoungWatchFaceApiClient.parseFaceDetailFileUrl(objJson))

        val arrJson = JSONObject("""{"code": 0, "data": [{"id": 1, "file": "https://cdn.example/b.bin"}]}""")
        assertEquals("https://cdn.example/b.bin", MoyoungWatchFaceApiClient.parseFaceDetailFileUrl(arrJson))

        val nullFileJson = JSONObject("""{"code": 0, "data": {"id": 1, "file": null}}""")
        assertNull(MoyoungWatchFaceApiClient.parseFaceDetailFileUrl(nullFileJson))
    }

    @Test
    fun parseResponses_throwMoyoungStoreApiExceptionOnNonZeroCode() {
        val errJson = JSONObject("""{"code": 500, "message": "Invalid firmware"}""")

        val ex1 = assertThrows(MoyoungStoreApiException::class.java) {
            MoyoungWatchFaceApiClient.parseTagListResponse(errJson)
        }
        assertEquals("Invalid firmware", ex1.message)

        assertThrows(MoyoungStoreApiException::class.java) {
            MoyoungWatchFaceApiClient.parseListResponse(errJson)
        }
        assertThrows(MoyoungStoreApiException::class.java) {
            MoyoungWatchFaceApiClient.parseFaceDetailFileUrl(errJson)
        }
    }
}
