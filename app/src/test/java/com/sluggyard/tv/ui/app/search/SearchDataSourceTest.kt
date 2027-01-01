package com.sluggyard.tv.ui.app.search

import com.sluggyard.tv.core.addonprotocol.AddonCatalogDeclaration
import com.sluggyard.tv.core.addonprotocol.AddonManifestPolicy
import com.sluggyard.tv.core.addonprotocol.AddonRegistryState
import com.sluggyard.tv.core.addonprotocol.AddonTransportResult
import com.sluggyard.tv.core.addonprotocol.ManagedAddon
import com.sluggyard.tv.core.addonprotocol.StremioAddonGateway
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SearchDataSourceTest {
    private val gateway = mockk<StremioAddonGateway>()
    private var calls = 0

    private fun catalog(name: String) = mockk<AddonCatalogDeclaration>(relaxed = true) {
        every { id } returns name
        every { type } returns "movie"
    }

    private fun source(): SearchDataSource {
        val catalogs = listOf(catalog("slow"), catalog("fast"))
        mockkObject(AddonManifestPolicy)
        every { AddonManifestPolicy.searchEligibleCatalogs(any()) } returns catalogs
        val addon = mockk<ManagedAddon>(relaxed = true)
        val registry = mockk<AddonRegistryState> { every { enabledAddons } returns listOf(addon) }
        return SearchDataSource({ registry }, gateway)
    }

    /** [ids] null stands for a source that cannot be reached. */
    private fun answer(catalogId: String, afterMs: Long, ids: List<String>?) {
        coEvery { gateway.fetchCatalog(any(), any(), catalogId, any()) } coAnswers {
            calls++
            delay(afterMs)
            if (ids == null) throw IOException("offline")
            val metas = ids.joinToString(",") { """{"id":"$it","type":"movie","name":"$it"}""" }
            AddonTransportResult.Success(Json.parseToJsonElement("""{"metas":[$metas]}""").jsonObject)
        }
    }

    @AfterTest
    fun tearDown() = unmockkAll()

    @Test
    fun `the first source to answer is shown without waiting for the slow one`() = runTest {
        answer("fast", 100, listOf("tt1", "tt2"))
        answer("slow", 9_000, listOf("tt2", "tt3"))
        val steps = source().search("dune").toList().map { list -> list.map { it.id } }
        assertEquals(listOf(listOf("tt1", "tt2"), listOf("tt1", "tt2", "tt3")), steps)
    }

    @Test
    fun `repeating a search needs no network`() = runTest {
        answer("fast", 0, listOf("tt1"))
        answer("slow", 0, listOf("tt2"))
        val source = source()
        source.search("dune").toList()
        assertEquals(2, source.search(" Dune ").toList().single().size)
        assertEquals(2, calls)
    }

    @Test
    fun `only a total failure is an error`() = runTest {
        answer("fast", 0, null)
        answer("slow", 0, listOf("tt2"))
        assertEquals(1, source().search("a").toList().single().size)
        answer("slow", 0, null)
        assertFailsWith<IOException> { source().search("b").toList() }
    }
}
