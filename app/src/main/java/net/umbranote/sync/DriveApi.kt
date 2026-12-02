package net.umbranote.sync

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

class DriveException(val code: Int, msg: String) : IOException("Drive $code: $msg")

/** Minimal Google Drive v3 REST client. */
class DriveApi(
    private val token: suspend () -> String,
    private val invalidateToken: suspend () -> Unit,
) : Drive {

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }
    private val base = "https://www.googleapis.com/drive/v3/files"
    private val upload = "https://www.googleapis.com/upload/drive/v3/files"
    private val fileFields = "id,name,mimeType,version,parents,md5Checksum,appProperties"

    private suspend fun call(build: (Request.Builder) -> Request.Builder): ByteArray = withContext(Dispatchers.IO) {
        var retried = false
        while (true) {
            val req = build(Request.Builder()).header("Authorization", "Bearer ${token()}").build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body.bytes()
                if (resp.code == 401 && !retried) {
                    retried = true
                    invalidateToken()
                } else if (!resp.isSuccessful) {
                    throw DriveException(resp.code, body.decodeToString().take(300))
                } else return@withContext body
            }
        }
        @Suppress("UNREACHABLE_CODE") ByteArray(0)
    }

    private fun parse(bytes: ByteArray): DriveFile = parseObj(json.parseToJsonElement(bytes.decodeToString()).jsonObject)

    private fun parseObj(o: JsonObject) = DriveFile(
        id = o["id"]!!.jsonPrimitive.content,
        name = o["name"]?.jsonPrimitive?.content ?: "",
        mime = o["mimeType"]?.jsonPrimitive?.content ?: "",
        version = o["version"]?.jsonPrimitive?.content ?: "",
        parents = o["parents"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList(),
        md5 = o["md5Checksum"]?.jsonPrimitive?.content,
        trashed = o["trashed"]?.jsonPrimitive?.booleanOrNull ?: false,
        pinned = (o["appProperties"] as? JsonObject)?.get(PINNED)?.jsonPrimitive?.content == "true",
    )

    private fun q(s: String) = s.replace("\\", "\\\\").replace("'", "\\'")

    suspend fun list(query: String): List<DriveFile> {
        val out = mutableListOf<DriveFile>()
        var page: String? = null
        do {
            val url = base.toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("fields", "nextPageToken,files($fileFields)")
                .addQueryParameter("pageSize", "1000")
                .addQueryParameter("spaces", "drive")
                .apply { page?.let { addQueryParameter("pageToken", it) } }
                .build()
            val o = json.parseToJsonElement(call { it.url(url) }.decodeToString()).jsonObject
            o["files"]?.jsonArray?.forEach { out += parseObj(it.jsonObject) }
            page = o["nextPageToken"]?.jsonPrimitive?.content
        } while (page != null)
        return out
    }

    override suspend fun children(folderId: String) = list("'${q(folderId)}' in parents and trashed = false")

    override suspend fun get(id: String): DriveFile? = try {
        parse(call { it.url("$base/$id?fields=$fileFields,trashed".toHttpUrl()) })
    } catch (e: DriveException) {
        if (e.code == 404) null else throw e
    }

    override suspend fun findFolder(name: String, parent: String): DriveFile? =
        list("name = '${q(name)}' and '${q(parent)}' in parents and mimeType = '$FOLDER_MIME' and trashed = false").firstOrNull()

    override suspend fun createFolder(name: String, parent: String): DriveFile {
        val meta = buildJsonObject {
            put("name", name); put("mimeType", FOLDER_MIME)
            put("parents", buildJsonArray { add(JsonPrimitive(parent)) })
        }
        return parse(call { it.url("$base?fields=$fileFields".toHttpUrl()).post(meta.toString().toRequestBody(JSON)) })
    }

    override suspend fun download(id: String): ByteArray = call { it.url("$base/$id?alt=media".toHttpUrl()) }

    private fun multipart(meta: JsonObject, mime: String, bytes: ByteArray): RequestBody =
        MultipartBody.Builder().setType("multipart/related".toMediaType())
            .addPart(meta.toString().toRequestBody(JSON))
            .addPart(bytes.toRequestBody(mime.toMediaType()))
            .build()

    override suspend fun create(name: String, parent: String, mime: String, bytes: ByteArray): DriveFile {
        val meta = buildJsonObject {
            put("name", name); put("mimeType", mime)
            put("parents", buildJsonArray { add(JsonPrimitive(parent)) })
        }
        val url = "$upload?uploadType=multipart&fields=$fileFields".toHttpUrl()
        return parse(call { it.url(url).post(multipart(meta, mime, bytes)) })
    }

    override suspend fun update(
        id: String, name: String?, mime: String, bytes: ByteArray?,
        addParent: String?, removeParent: String?,
    ): DriveFile {
        val meta = buildJsonObject { name?.let { put("name", it) } }
        val url: HttpUrl = (if (bytes != null) "$upload/$id" else "$base/$id").toHttpUrl().newBuilder()
            .apply { if (bytes != null) addQueryParameter("uploadType", "multipart") }
            .addQueryParameter("fields", fileFields)
            .apply {
                addParent?.let { addQueryParameter("addParents", it) }
                removeParent?.let { addQueryParameter("removeParents", it) }
            }.build()
        val body = if (bytes != null) multipart(meta, mime, bytes) else meta.toString().toRequestBody(JSON)
        return parse(call { it.url(url).patch(body) })
    }

    override suspend fun setPinned(id: String, pinned: Boolean): DriveFile {
        // A null value removes the property, so unpinned files carry nothing extra.
        val body = buildJsonObject {
            put("appProperties", buildJsonObject { put(PINNED, if (pinned) JsonPrimitive("true") else JsonNull) })
        }
        return parse(call { it.url("$base/$id?fields=$fileFields".toHttpUrl()).patch(body.toString().toRequestBody(JSON)) })
    }

    override suspend fun trash(id: String) {
        try {
            call { it.url("$base/$id?fields=id".toHttpUrl()).patch("""{"trashed":true}""".toRequestBody(JSON)) }
        } catch (e: DriveException) {
            if (e.code != 404) throw e
        }
    }

    companion object {
        private const val PINNED = "pinned"
        val JSON = "application/json; charset=UTF-8".toMediaType()
    }
}
