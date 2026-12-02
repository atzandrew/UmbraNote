package net.umbranote.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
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
import java.io.IOException
import java.util.concurrent.TimeUnit

class DriveException(val code: Int, msg: String) : IOException("Drive $code: $msg")

/** Minimal Google Drive v3 REST client. */
class DriveApi(
    private val token: suspend () -> String,
    private val invalidateToken: suspend () -> Unit,
) {
    data class DFile(
        val id: String, val name: String, val mime: String, val version: String, val parents: List<String>,
        /** Content hash; only set for binary (non-Google-Docs) files. */
        val md5: String? = null,
    ) {
        val isFolder get() = mime == FOLDER
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }
    private val base = "https://www.googleapis.com/drive/v3/files"
    private val upload = "https://www.googleapis.com/upload/drive/v3/files"
    private val fileFields = "id,name,mimeType,version,parents,md5Checksum"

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

    private fun parse(bytes: ByteArray): DFile = parseObj(json.parseToJsonElement(bytes.decodeToString()).jsonObject)

    private fun parseObj(o: JsonObject) = DFile(
        id = o["id"]!!.jsonPrimitive.content,
        name = o["name"]?.jsonPrimitive?.content ?: "",
        mime = o["mimeType"]?.jsonPrimitive?.content ?: "",
        version = o["version"]?.jsonPrimitive?.content ?: "",
        parents = o["parents"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList(),
        md5 = o["md5Checksum"]?.jsonPrimitive?.content,
    )

    private fun q(s: String) = s.replace("\\", "\\\\").replace("'", "\\'")

    suspend fun list(query: String): List<DFile> {
        val out = mutableListOf<DFile>()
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

    suspend fun children(folderId: String) = list("'${q(folderId)}' in parents and trashed = false")

    suspend fun get(id: String): DFile? = try {
        parse(call { it.url("$base/$id?fields=$fileFields,trashed".toHttpUrl()) })
    } catch (e: DriveException) {
        if (e.code == 404) null else throw e
    }

    suspend fun findFolder(name: String, parent: String): DFile? =
        list("name = '${q(name)}' and '${q(parent)}' in parents and mimeType = '$FOLDER' and trashed = false").firstOrNull()

    suspend fun createFolder(name: String, parent: String): DFile {
        val meta = buildJsonObject {
            put("name", name); put("mimeType", FOLDER)
            put("parents", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(parent)) })
        }
        return parse(call { it.url("$base?fields=$fileFields".toHttpUrl()).post(meta.toString().toRequestBody(JSON)) })
    }

    suspend fun download(id: String): ByteArray = call { it.url("$base/$id?alt=media".toHttpUrl()) }

    private fun multipart(meta: JsonObject, mime: String, bytes: ByteArray): RequestBody =
        MultipartBody.Builder().setType("multipart/related".toMediaType())
            .addPart(meta.toString().toRequestBody(JSON))
            .addPart(bytes.toRequestBody(mime.toMediaType()))
            .build()

    suspend fun create(name: String, parent: String, mime: String, bytes: ByteArray): DFile {
        val meta = buildJsonObject {
            put("name", name); put("mimeType", mime)
            put("parents", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(parent)) })
        }
        val url = "$upload?uploadType=multipart&fields=$fileFields".toHttpUrl()
        return parse(call { it.url(url).post(multipart(meta, mime, bytes)) })
    }

    /** Updates content, name and/or parent folder of a file. */
    suspend fun update(
        id: String, name: String?, mime: String, bytes: ByteArray?,
        addParent: String? = null, removeParent: String? = null,
    ): DFile {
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

    suspend fun trash(id: String) {
        try {
            call { it.url("$base/$id?fields=id".toHttpUrl()).patch("""{"trashed":true}""".toRequestBody(JSON)) }
        } catch (e: DriveException) {
            if (e.code != 404) throw e
        }
    }

    companion object {
        const val FOLDER = "application/vnd.google-apps.folder"
        val JSON = "application/json; charset=UTF-8".toMediaType()
    }
}
