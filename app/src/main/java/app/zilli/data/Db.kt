package app.zilli.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "requests")
data class RequestEntity(
    @PrimaryKey val id: String,
    val category: String,
    val text: String,
    val createdAt: Long,
    val source: String,          // "gaze" | "touch"
    val notificationStatus: String = "none", // caregiver sync is not built yet
    val ackStatus: String = "none",
    val canceled: Boolean = false
)

@Entity(tableName = "phrases")
data class PhraseEntity(
    @PrimaryKey val id: String,
    val category: String,
    val text: String,
    val sortOrder: Int,
    val enabled: Boolean = true,
    val favorite: Boolean = false
)

@Dao
interface RequestDao {
    @Insert suspend fun insert(r: RequestEntity)
    @Query("SELECT * FROM requests ORDER BY createdAt DESC") fun all(): Flow<List<RequestEntity>>
    @Query("SELECT text, COUNT(*) AS n FROM requests WHERE canceled = 0 GROUP BY text ORDER BY n DESC LIMIT 5")
    fun top(): Flow<List<TopRow>>
    @Query("DELETE FROM requests") suspend fun clear()
}
data class TopRow(val text: String, val n: Int)

@Dao
interface PhraseDao {
    @Query("SELECT * FROM phrases ORDER BY category, sortOrder") fun all(): Flow<List<PhraseEntity>>
    @Query("SELECT COUNT(*) FROM phrases") suspend fun count(): Int
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(p: PhraseEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAll(p: List<PhraseEntity>)
    @Query("DELETE FROM phrases WHERE id = :id") suspend fun delete(id: String)
}

@Database(entities = [RequestEntity::class, PhraseEntity::class], version = 1, exportSchema = false)
abstract class ZilliDb : RoomDatabase() {
    abstract fun requests(): RequestDao
    abstract fun phrases(): PhraseDao
    companion object {
        fun build(c: Context) = Room.databaseBuilder(c, ZilliDb::class.java, "zilli.db").build()
    }
}

object DefaultPhrases {
    val categories = listOf("basic" to "الاحتياجات الأساسية", "condition" to "حالتي", "comm" to "التواصل", "fun" to "الترفيه")
    private val raw = mapOf(
        "basic" to listOf("أنا عطشان", "أريد الطعام", "أريد تغيير وضعيتي", "أريد الراحة", "أحتاج مساعدة"),
        "condition" to listOf("أشعر بالتعب", "أشعر بالألم", "أشعر بالبرد", "أشعر بالحرارة", "أريد التحدث"),
        "comm" to listOf("اتصل بأسرتي", "اتصل بمقدم الرعاية", "أرسل تنبيهًا", "أحتاج إلى مساعدة"),
        "fun" to listOf("شغّل التلفاز", "شغّل الموسيقى", "أريد نشاطًا آخر")
    )
    fun all(): List<PhraseEntity> = raw.flatMap { (cat, list) ->
        list.mapIndexed { i, t -> PhraseEntity("$cat-$i", cat, t, i) }
    }
}
