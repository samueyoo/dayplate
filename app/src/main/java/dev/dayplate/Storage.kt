package dev.dayplate

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.encodeToString

@Entity(primaryKeys = ["kind", "id"])
data class Record(val kind: String, val id: String, val payload: String)

@Dao
interface Records {
    @Query("SELECT * FROM Record WHERE kind = :kind ORDER BY id")
    fun observe(kind: String): Flow<List<Record>>

    @Query("SELECT * FROM Record WHERE kind = :kind AND id = :id")
    suspend fun find(kind: String, id: String): Record?

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(record: Record)

    @Query("DELETE FROM Record WHERE kind = :kind AND id = :id")
    suspend fun delete(kind: String, id: String)
}

@Database(entities = [Record::class], version = 1, exportSchema = false)
abstract class JournalDb : RoomDatabase() {
    abstract fun records(): Records
}

class Journal(app: Application) : AndroidViewModel(app) {
    private val db = Room.databaseBuilder(app, JournalDb::class.java, "dayplate.db").build()

    override fun onCleared() {
        super.onCleared()
        db.close()
    }

    private val dao = db.records()

    private inline fun <reified T> stream(kind: String) =
        dao.observe(kind).map { rows -> rows.map { codec.decodeFromString<T>(it.payload) } }

    private fun <T> Flow<T>.live(initial: T) =
        stateIn(viewModelScope, SharingStarted.Eagerly, initial)

    val foods = stream<Food>("food").map(::resolveRecipes).live(emptyList())
    val entries = stream<Entry>("log").live(emptyList())
    val weights =
        stream<WeighIn>("weight").map { it.sortedByDescending(WeighIn::time) }.live(emptyList())
    val templates =
        stream<Template>("template")
            .map { saved -> if (saved.none { it.id == plate.id }) listOf(plate) + saved else saved }
            .live(listOf(plate))
    val goals = stream<Map<Int, Goal>>("goals").map { it.firstOrNull().orEmpty() }.live(emptyMap())
    val summaries = stream<Hit>("hit").live(emptyList())
    val preferences = app.getSharedPreferences("settings", 0)
    val message = MutableStateFlow("")

    private inline fun <reified T> row(kind: String, id: String, value: T) =
        Record(kind, id, codec.encodeToString(value))

    suspend fun log(food: Food, amount: Double, unit: Portion, day: String) {
        require(amount.isFinite() && amount > 0 && unit.factor.isFinite() && unit.factor > 0)
        val values = scaled(food.facts.values, amount * unit.factor)
        require(values.values.all { it.isFinite() && it >= 0 })
        val entry =
            Entry(
                foodId = food.id,
                name = food.facts.name,
                day = day,
                amount = amount,
                unit = unit.label,
                values = values,
            )
        db.withTransaction {
            dao.put(row("food", food.id, food))
            dao.put(row("log", entry.id, entry))
        }
    }

    suspend fun cacheHits(hits: List<Hit>) =
        db.withTransaction { hits.forEach { dao.put(row("hit", it.id, it)) } }

    suspend fun importFoods(foods: List<Food>): Int =
        db.withTransaction {
            var added = 0
            foods.forEach {
                if (dao.find("food", it.id) == null) {
                    dao.put(row("food", it.id, it))
                    added++
                }
            }
            added
        }

    suspend fun saveFood(f: Food) = dao.put(row("food", f.id, f))

    suspend fun saveTemplate(t: Template) = dao.put(row("template", t.id, t))

    suspend fun saveWeight(w: WeighIn) = dao.put(row("weight", w.id, w))

    suspend fun saveGoals(g: Map<Int, Goal>) = dao.put(row("goals", "daily", g))

    suspend fun remove(kind: String, id: String) = dao.delete(kind, id)
}
