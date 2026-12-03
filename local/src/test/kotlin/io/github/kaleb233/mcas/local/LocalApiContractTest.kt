package io.github.kaleb233.mcas.local

import io.github.kaleb233.mcas.client.ApiContract
import io.github.kaleb233.mcas.client.McasApi
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder

/** The API contract on the phone's own database; the other writer is the phone itself, e.g. another screen. */
class LocalApiContractTest : ApiContract() {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var database: LocalDatabase
    private lateinit var api: LocalApi

    override val phone: McasApi get() = api
    override val other: McasApi get() = api

    @Before
    fun open() {
        database = LocalStore(folder.newFolder("standalone"), driver).create()
        api = LocalApi(database, zone = { zone })
    }

    @After
    fun close() = database.close()
}
