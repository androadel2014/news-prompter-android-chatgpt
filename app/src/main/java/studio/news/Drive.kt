package studio.news

import android.accounts.Account
import android.content.Context
import android.net.Uri
import com.google.android.gms.auth.GoogleAuthUtil
import java.io.IOException
import java.io.RandomAccessFile
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive"
const val TOKEN_FILE = "fcm-token-chatgpt.txt"
private const val API = "https://www.googleapis.com/drive/v3"
private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
private const val FOLDER = "application/vnd.google-apps.folder"

class DriveError(val status: Int) : IOException("Drive returned HTTP $status")

data class Folders(val root: String, val assignments: String, val recordings: String)

private val folderLock = Mutex()

class Drive(private val context: Context) {
    private val app = context.studio
    private val store = app.store
    private val account =
        Account(requireNotNull(app.prefs.getString("account", null)), "com.google")
    private var token = GoogleAuthUtil.getToken(context, account, "oauth2:$DRIVE_SCOPE")
    private val http = OkHttpClient.Builder().followRedirects(false).build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private fun call(req: Request): Response {
        fun send() =
            http
                .newCall(req.newBuilder().header("Authorization", "Bearer $token").build())
                .execute()
        var res = send()
        if (res.code == 401) {
            res.close()
            GoogleAuthUtil.clearToken(context, token)
            token = GoogleAuthUtil.getToken(context, account, "oauth2:$DRIVE_SCOPE")
            res = send()
        }
        return res
    }

    private fun json(url: String, method: String = "GET", body: JSONObject? = null): JSONObject {
        val req =
            Request.Builder()
                .url(url)
                .method(method, body?.toString()?.toRequestBody(jsonType))
                .build()
        return call(req).use {
            if (!it.isSuccessful) throw DriveError(it.code)
            JSONObject(it.body?.string().orEmpty().ifBlank { "{}" })
        }
    }

    private fun escaped(s: String) = s.replace("\\", "\\\\").replace("'", "\\'")

    private fun list(parent: String, extra: String = ""): List<JSONObject> {
        val q = "'${escaped(parent)}' in parents and trashed=false" + extra
        val result = mutableListOf<JSONObject>()
        var page = ""
        do {
            val cursor = if (page.isEmpty()) "" else "&pageToken=$page"
            val response =
                json(
                    "$API/files?q=${Uri.encode(q)}&pageSize=1000&orderBy=createdTime&fields=nextPageToken,files(id,name,mimeType,modifiedTime)$cursor"
                )
            val items = response.getJSONArray("files")
            for (i in 0 until items.length()) result += items.getJSONObject(i)
            page = Uri.encode(response.optString("nextPageToken"))
        } while (page.isNotEmpty())
        return result
    }

    private fun meta(parent: String, name: String, mime: String) =
        JSONObject().put("name", name).put("mimeType", mime).put("parents", JSONArray().put(parent))

    private fun findOrCreate(parent: String, name: String, type: String): String =
        list(parent, " and name='${escaped(name)}' and mimeType='$type'")
            .firstOrNull()
            ?.getString("id")
            ?: json("$API/files", "POST", meta(parent, name, type)).getString("id")

    suspend fun folders() =
        folderLock.withLock {
            val root = findOrCreate("root", "News Prompter", FOLDER)
            Folders(
                root,
                findOrCreate(root, "Assignments", FOLDER),
                findOrCreate(root, "Recordings", FOLDER),
            )
        }

    fun writeToken(parent: String, value: String) {
        val id = findOrCreate(parent, TOKEN_FILE, "text/plain")
        val req =
            Request.Builder()
                .url("$UPLOAD/files/$id?uploadType=media")
                .patch(value.toRequestBody("text/plain".toMediaType()))
                .build()
        call(req).use { if (!it.isSuccessful) throw DriveError(it.code) }
    }

    fun inbox(parent: String) {
        val files =
            list(parent).filter {
                it.optString("name").endsWith(".json", true) ||
                    it.optString("mimeType") == "application/json"
            }
        for (f in files) {
            val fileId = f.getString("id")
            if (f.getString("name").startsWith("DONE_")) {
                store
                    .stories()
                    .firstOrNull { it.assignment && it.drive == fileId }
                    ?.let { store.done(it.id) }
                continue
            }
            val obj =
                try {
                    json("$API/files/$fileId?alt=media")
                } catch (e: org.json.JSONException) {
                    continue
                }
            val id = obj.optString("id")
            val title = obj.optString("headline")
            val script = obj.optString("script")
            if (id.isBlank() || title.isBlank() || script.isBlank()) continue
            val created =
                runCatching {
                        OffsetDateTime.parse(obj.getString("created_at")).toInstant().toEpochMilli()
                    }
                    .getOrElse { Instant.parse(f.getString("modifiedTime")).toEpochMilli() }
            store.save(Story(id, title, script, created, true, fileId))
        }
        val present = files.map { it.getString("id") }.toSet()
        store
            .stories()
            .filter { it.assignment && it.drive.isNotEmpty() && it.drive !in present }
            .forEach { store.done(it.id) }
    }

    fun finish(t: Take, folders: Folders) {
        if (t.story.isNotEmpty()) {
            if (store.get(t.story, true)?.drive.isNullOrEmpty()) inbox(folders.assignments)
            val story = store.get(t.story, true) ?: throw IOException("Waiting for assignment file")
            if (story.drive.isEmpty()) throw IOException("Waiting for assignment file")
            val path = "$API/files/${story.drive}"
            val name = json("$path?fields=name").getString("name")
            if (!name.startsWith("DONE_"))
                json(path, "PATCH", JSONObject().put("name", "DONE_$name"))
            store.done(t.story)
        }
        store.set(t.id, "renamed" to true)
    }

    // Preallocate the Drive ID and persist it before sending bytes. A lost final response
    // can be reconciled by checking that same file, even after the session expires.
    fun upload(t: Take, parent: String, stopped: () -> Boolean) {
        val file = store.file(t.id)
        val total = file.length()
        require(total > 0)
        val remote =
            t.remote.ifEmpty {
                json("$API/files/generateIds?count=1&space=drive")
                    .getJSONArray("ids")
                    .getString(0)
                    .also { store.set(t.id, "remote" to it) }
            }
        if (t.remote.isNotEmpty()) {
            try {
                if (
                    json("$API/files/$remote?fields=id,size").optString("size").toLongOrNull() ==
                        total
                )
                    return
            } catch (e: DriveError) {
                if (e.status != 404) throw e
            }
        }
        val stamp =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US)
                .withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochMilli(t.time))
        val name = "${t.story.ifEmpty { "free" }}__${stamp}.mp4"
        val session =
            t.session.ifEmpty {
                val req =
                    Request.Builder()
                        .url("$UPLOAD/files?uploadType=resumable")
                        .header("X-Upload-Content-Type", "video/mp4")
                        .header("X-Upload-Content-Length", total.toString())
                        .post(
                            meta(parent, name, "video/mp4")
                                .put("id", remote)
                                .toString()
                                .toRequestBody(jsonType)
                        )
                        .build()
                call(req).use {
                    if (!it.isSuccessful) throw DriveError(it.code)
                    requireNotNull(it.header("Location")).also { url ->
                        store.set(t.id, "session" to url)
                    }
                }
            }
        fun send(range: String, bytes: ByteArray): Long {
            val req =
                Request.Builder()
                    .url(session)
                    .header("Content-Range", range)
                    .put(bytes.toRequestBody("video/mp4".toMediaType()))
                    .build()
            return call(req).use {
                when {
                    it.isSuccessful -> total
                    it.code == 308 ->
                        it.header("Range")?.substringAfterLast('-')?.toLong()?.plus(1) ?: 0L
                    else -> {
                        if (it.code == 404 || it.code == 410) store.set(t.id, "session" to "")
                        throw DriveError(it.code)
                    }
                }
            }
        }
        var offset = if (t.session.isEmpty()) 0L else send("bytes */$total", byteArrayOf())
        RandomAccessFile(file, "r").use { input ->
            while (offset < total) {
                if (stopped()) throw IOException("Upload paused")
                input.seek(offset)
                val bytes = ByteArray(minOf(4L * 1024 * 1024, total - offset).toInt())
                input.readFully(bytes)
                val next = send("bytes $offset-${offset+bytes.size-1}/$total", bytes)
                if (next <= offset) throw IOException("Upload paused")
                offset = next
            }
        }
    }
}
