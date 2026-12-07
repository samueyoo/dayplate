package dev.dayplate

import android.os.Looper
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32])
class AndroidFlowTest {
    @Test
    fun launchesActivity() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idle()
        assertNotNull(controller.get().findViewById<android.view.View>(android.R.id.content))
        controller.pause().stop().destroy()
    }

    @Test
    fun originalsAndJournalSurviveCacheRemoval() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val j = Journal(app)
        val db =
            androidx.room.Room.databaseBuilder(app, JournalDb::class.java, "dayplate.db").build()
        val src = Facts("Original", "100 g", mapOf(1008 to 170.0))
        val f =
            Food(
                "fdc-test",
                src.copy(name = "Edited", values = mapOf(1008 to 200.0)),
                original = src,
                editedAt = 100,
                source = "USDA",
            )
        withContext(Dispatchers.IO) {
            assertNull(db.records().find("food", f.id))
            j.log(f, 50.0, weightPortions.first(), "2026-12-07")
            j.saveFood(f.copy(facts = f.facts.copy(values = mapOf(1008 to 220.0))))
            val temp = File(app.cacheDir, "sample")
            temp.writeText("temporary")
            temp.delete()
            val persisted = codec.decodeFromString<Food>(db.records().find("food", f.id)!!.payload)
            assertEquals("Original", persisted.original.name)
            assertTrue("Energy" in persisted.changes)
            val entry =
                codec.decodeFromString<Entry>(db.records().observe("log").first().single().payload)
            assertEquals(100.0, entry.values.getValue(1008), 0.0)
            assertEquals(0, j.importFoods(listOf(f)))
            db.close()
        }
    }

    @Test
    fun publishedDunkinTableWhenAvailable() = runBlocking {
        val file = File("../.build-tools/dunkin.pdf")
        org.junit.Assume.assumeTrue("Optional downloaded guide fixture", file.isFile)
        val e = extractPdf(RuntimeEnvironment.getApplication(), file)
        assertTrue("Recognize published layout", e.dunkin)
        assertTrue("Expected hundreds of products, found " + e.rows.size, e.rows.size > 500)
        val row =
            e.rows.first {
                it.name.contains("Peppermint Mocha Coffee Chiller") && it.serving == "Medium"
            }
        val food = tableFood(row, "Dunkin’", "Official", guideColumns)
        assertEquals(790.0, food.facts.values.getValue(1008), 0.0)
        assertEquals(220.0, food.facts.values.getValue(1093), 0.0)
        assertEquals(6.0, food.facts.values.getValue(1003), 0.0)
        val reference = File("../.build-tools/guide-reference.json")
        if (reference.isFile) {
            File("build/guide-extracted.json")
                .writeText(
                    codec.encodeToString(
                        kotlinx.serialization.builtins.ListSerializer(TableRow.serializer()),
                        e.rows,
                    )
                )
            val expected = codec.decodeFromString<List<TableRow>>(reference.readText())
            val actual =
                e.rows.associateBy { Triple(it.page, normalized(it.name), normalized(it.serving)) }
            val missing =
                expected.filter { r ->
                    actual[Triple(r.page, normalized(r.name), normalized(r.serving))]?.cells !=
                        r.cells
                }
            assertTrue(
                "Reference disagreements: " +
                    missing.size +
                    " of " +
                    expected.size +
                    ". First rows: " +
                    missing.take(4),
                missing.isEmpty(),
            )
        }
        println(
            "Official guide: " +
                e.rows.size +
                " candidate rows; " +
                e.skipped +
                " unparsed numeric lines."
        )
    }
}
