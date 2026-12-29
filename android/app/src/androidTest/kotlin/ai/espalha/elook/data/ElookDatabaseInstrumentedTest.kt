package ai.espalha.elook.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ElookDatabaseInstrumentedTest {
    private lateinit var context: Context
    private lateinit var db: ElookDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, ElookDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun assetEmbutidoContemListaStevenBlackValida() {
        val content = context.assets.open(BlocklistImporter.BUILTIN_ASSET)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        val imported = BlocklistImporter.parse(content, fromHostsFile = true)

        assertTrue("Lista pequena demais: ${imported.domains.size}", imported.domains.size >= 80_000)
        assertTrue(imported.domains.contains("doubleclick.net"))
        assertTrue(imported.domains.contains("googlesyndication.com"))
        assertFalse(imported.domains.contains("example.com"))
        assertFalse(imported.domains.contains("localhost"))
        assertEquals(imported.domains.size, imported.domains.toSet().size)
    }

    @Test
    fun daoDeRegrasElogFuncionaNoRoom() = runBlocking {
        val rules = db.domainRules()
        rules.insertAll(
            listOf(
                DomainRuleEntity(domain = "doubleclick.net", source = "BUILTIN"),
                DomainRuleEntity(
                    domain = "example.com",
                    source = "USER",
                    isAllowed = true,
                    category = "user",
                ),
            ),
        )

        assertEquals(2, rules.countPage(null, null, null, false))
        assertEquals(1, rules.countPage("double", null, null, false))
        assertEquals(1, rules.countBySource("BUILTIN"))
        assertEquals(1, rules.countBySource("USER"))
        assertEquals(2, rules.countBlocked() + rules.countAllowed())
        assertTrue(rules.findByDomain("doubleclick.net", false) != null)
        assertTrue(rules.findByDomain("example.com", false) == null)

        val logs = db.dnsLog()
        val now = System.currentTimeMillis()
        logs.insert(DnsLogEntity(timestampMs = now, domain = "ads.example.com", qtype = "A", action = "BLOCKED"))
        logs.insert(
            DnsLogEntity(
                timestampMs = now + 1,
                domain = "example.com",
                qtype = "AAAA",
                action = "ALLOWED",
                packageName = "com.android.chrome",
                appLabel = "Chrome",
            ),
        )
        logs.insert(
            DnsLogEntity(timestampMs = now + 2, domain = "offline.example.com", qtype = "A", action = "ERROR"),
        )

        assertEquals(3, logs.countAll())
        assertEquals(1, logs.queryPage(10, 0, action = "BLOCKED", query = null, packageName = null).size)
        assertEquals(1, logs.countBlockedSince(now))
        val page = logs.queryPage(10, 0, action = null, query = "chrome", packageName = null)
        assertEquals(1, page.size)
        assertEquals("Chrome", page.first().appLabel)

        logs.pruneToMax(2)
        assertEquals(2, logs.countAll())
        logs.deleteOlderThan(now + 2)
        assertEquals(1, logs.countAll())
        logs.deleteAll()
        assertEquals(0, logs.countAll())
    }
}
