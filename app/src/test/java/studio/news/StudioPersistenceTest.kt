package studio.news

import android.app.Application
import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class StudioPersistenceTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Test fun offlineTakeRetainsItsBytesAndUploadIdentityAcrossRestart() {
        val db = StudioStore(app)
        val story = Story("desk-9", "العنوان", "الفقرة الأولى", 5, true, "drive-story")
        db.save(story)
        val id = db.begin(story)
        val bytes = ByteArray(1024) { it.toByte() }
        db.file(id).writeBytes(bytes)
        db.set(id, "state" to "uploading", "duration" to 9000L, "remote" to "reserved-id", "session" to "session-url")
        db.close()

        StudioStore(app).use { restarted ->
            restarted.recover()
            val take = restarted.take(id)
            assertEquals("waiting", take.state)
            assertEquals("reserved-id", take.remote)
            assertEquals("session-url", take.session)
            assertEquals(story.id, take.story)
            assertEquals(story.title, take.title)
            assertArrayEquals(bytes, restarted.file(id).readBytes())
        }
    }

    @Test fun lateDoorbellPreservesCachedScriptAndCompletedAssignment() {
        StudioStore(app).use { db ->
            val assignment = Story("same", "Assignment", "اقرأ النص", 12, true, "original-file")
            val script = Story("same", "Local script", "Read this", 7, false)
            db.save(script)
            db.save(assignment)
            db.save(assignment.copy(body = "", drive = ""))
            assertEquals(assignment, db.get("same", true))
            db.done("same")
            db.save(assignment.copy(body = "", drive = ""))
            assertEquals(listOf(script), db.stories())
            assertEquals("original-file", db.get("same", true)?.drive)
        }
    }

    @Test fun settingsRetainSingleUnitChangesAndBounds() {
        val prefs = app.getSharedPreferences("controls", Context.MODE_PRIVATE)
        val first = DeskSettings(prefs)
        assertEquals(38, first.speed)
        assertEquals(44, first.font)
        assertFalse(first.awake)
        first.speed(first.speed + 1)
        first.font(first.font - 1)
        first.layout()
        first.mirror()
        val next = DeskSettings(prefs)
        assertEquals(39, next.speed)
        assertEquals(43, next.font)
        assertFalse(next.above)
        assertTrue(next.mirror)
        next.speed(221)
        next.font(25)
        assertEquals(220, next.speed)
        assertEquals(26, next.font)
    }
}
