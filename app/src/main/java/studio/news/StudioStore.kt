package studio.news

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.media.MediaMetadataRetriever
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

data class Story(
    val id: String,
    val title: String,
    val body: String,
    val time: Long,
    val assignment: Boolean,
    val drive: String = "",
    val done: Boolean = false,
)

data class Take(
    val id: String,
    val story: String,
    val title: String,
    val time: Long,
    val duration: Long,
    val state: String,
    val remote: String,
    val session: String,
    val renamed: Boolean,
)

class StudioApp : Application() {
    val store by lazy { StudioStore(this) }
    val prefs by lazy { getSharedPreferences("studio", MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        store.recover()
        NewsMessaging.channel(this)
        Jobs.restore(this)
    }
}

val Context.studio: StudioApp
    get() = applicationContext as StudioApp

private fun values(vararg fields: Pair<String, Any>): ContentValues =
    ContentValues().apply {
        fields.forEach { (key, v) ->
            when (v) {
                is Long -> put(key, v)
                is Int -> put(key, v)
                is Boolean -> put(key, v)
                is String -> put(key, v)
                else -> error("Unsupported field")
            }
        }
    }

class StudioStore(private val context: Context) :
    SQLiteOpenHelper(context, "newsroom.db", null, 1) {
    val revision = MutableStateFlow(0L)

    private fun changed() {
        revision.update { it + 1 }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE stories(id TEXT, assignment INTEGER, title TEXT, body TEXT, time INTEGER, drive TEXT DEFAULT '', done INTEGER DEFAULT 0, PRIMARY KEY(id,assignment))"
        )
        db.execSQL(
            "CREATE TABLE takes(id TEXT PRIMARY KEY, story TEXT, title TEXT, time INTEGER, duration INTEGER DEFAULT 0, state TEXT DEFAULT 'capturing', remote TEXT DEFAULT '', session TEXT DEFAULT '', renamed INTEGER DEFAULT 0)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = error("Unknown schema")

    private fun <T> read(
        sql: String,
        args: Array<String> = emptyArray(),
        map: (Cursor) -> T,
    ): List<T> =
        readableDatabase.rawQuery(sql, args).use { c ->
            buildList { while (c.moveToNext()) add(map(c)) }
        }

    private fun story(c: Cursor) =
        Story(
            c.getString(0),
            c.getString(2),
            c.getString(3),
            c.getLong(4),
            c.getInt(1) == 1,
            c.getString(5),
            c.getInt(6) == 1,
        )

    fun stories() = read("SELECT * FROM stories WHERE done=0 ORDER BY time DESC", map = ::story)

    fun get(id: String, assignment: Boolean) =
        read(
                "SELECT * FROM stories WHERE id=? AND assignment=?",
                arrayOf(id, if (assignment) "1" else "0"),
                ::story,
            )
            .firstOrNull()

    @Synchronized
    fun save(s: Story) {
        val prev = get(s.id, s.assignment)
        writableDatabase.insertWithOnConflict(
            "stories",
            null,
            values(
                "id" to s.id,
                "assignment" to s.assignment,
                "title" to s.title,
                "body" to s.body.ifEmpty { prev?.body.orEmpty() },
                "time" to s.time,
                "drive" to s.drive.ifEmpty { prev?.drive.orEmpty() },
                "done" to (s.done || prev?.done == true),
            ),
            SQLiteDatabase.CONFLICT_REPLACE,
        )
        changed()
    }

    fun deleteScript(id: String) {
        writableDatabase.delete("stories", "id=? AND assignment=0", arrayOf(id))
        changed()
    }

    fun done(id: String) {
        writableDatabase.update(
            "stories",
            values("done" to true),
            "id=? AND assignment=1",
            arrayOf(id),
        )
        changed()
    }

    private fun take(c: Cursor) =
        Take(
            c.getString(0),
            c.getString(1),
            c.getString(2),
            c.getLong(3),
            c.getLong(4),
            c.getString(5),
            c.getString(6),
            c.getString(7),
            c.getInt(8) == 1,
        )

    fun takes() = read("SELECT * FROM takes ORDER BY time DESC", map = ::take)

    fun take(id: String) = read("SELECT * FROM takes WHERE id=?", arrayOf(id), ::take).first()

    fun file(id: String) = File(File(context.filesDir, "takes").apply { mkdirs() }, "$id.mp4")

    fun begin(s: Story?): String {
        val id = UUID.randomUUID().toString()
        writableDatabase.insertOrThrow(
            "takes",
            null,
            values(
                "id" to id,
                "story" to (s?.takeIf { it.assignment }?.id ?: ""),
                "title" to (s?.title ?: "Unscripted take"),
                "time" to System.currentTimeMillis(),
            ),
        )
        changed()
        return id
    }

    fun set(id: String, vararg fields: Pair<String, Any>) {
        writableDatabase.update("takes", values(*fields), "id=?", arrayOf(id))
        changed()
    }

    fun salvage(id: String): Boolean {
        val duration =
            runCatching {
                    val reader = MediaMetadataRetriever()
                    try {
                        reader.setDataSource(file(id).absolutePath)
                        reader
                            .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                            ?.toLongOrNull() ?: 0L
                    } finally {
                        reader.release()
                    }
                }
                .getOrDefault(0L)
        set(id, "duration" to duration, "state" to if (duration > 0) "waiting" else "interrupted")
        return duration > 0
    }

    fun recover() {
        takes().forEach {
            if (it.state == "capturing") salvage(it.id)
            else if (it.state == "uploading") set(it.id, "state" to "waiting")
        }
    }
}
