package com.nexora.pockethost

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

object CloudflarePublisher {
    private const val ACCOUNT_ID = "8e9ec2d2bf8abde4b98b40c3157ed5bc"
    private const val API = "https://api.cloudflare.com/client/v4"
    private const val MAX_FILES = 20_000
    private const val MAX_FILE_SIZE = 25L * 1024 * 1024
    private const val MAX_TOTAL_SIZE = 100L * 1024 * 1024

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.MINUTES)
        .build()

    private data class AssetFile(val file: File, val path: String, val hash: String, val size: Long)

    fun publish(project: SiteProject, root: File, apiToken: String): String {
        require(apiToken.isNotBlank()) { "Falta el token de Cloudflare. Configúralo en Ajustes." }
        require(root.isDirectory) { "No se encontró la carpeta del proyecto." }
        require(File(root, "index.html").isFile) { "El proyecto no contiene index.html en la raíz." }

        val assets = collectAssets(root)
        require(assets.isNotEmpty()) { "No se encontraron archivos para publicar." }
        require(assets.size <= MAX_FILES) { "El sitio supera el límite de $MAX_FILES archivos de Cloudflare." }

        val manifest = JSONObject()
        val assetsByHash = assets.associateBy { it.hash }
        assets.forEach { asset ->
            manifest.put(asset.path, JSONObject().put("hash", asset.hash).put("size", asset.size))
        }

        val session = cloudflareRequest(
            method = "POST",
            path = "/accounts/$ACCOUNT_ID/workers/scripts/${project.workerName}/assets-upload-session",
            token = apiToken,
            jsonBody = JSONObject().put("manifest", manifest)
        )
        val uploadToken = session.getJSONObject("result").optString("jwt")
        require(uploadToken.isNotBlank()) { "Cloudflare no devolvió un token de carga." }
        var completionToken = uploadToken

        val buckets = session.getJSONObject("result").optJSONArray("buckets") ?: JSONArray()
        for (bucketIndex in 0 until buckets.length()) {
            val hashes = buckets.optJSONArray(bucketIndex) ?: continue
            val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
            for (hashIndex in 0 until hashes.length()) {
                val hash = hashes.optString(hashIndex)
                val asset = assetsByHash[hash] ?: continue
                val encoded = Base64.encodeToString(asset.file.readBytes(), Base64.NO_WRAP)
                multipart.addFormDataPart(
                    hash,
                    null,
                    encoded.toRequestBody(mimeType(asset.file).toMediaType())
                )
            }
            val uploadRequest = Request.Builder()
                .url("$API/accounts/$ACCOUNT_ID/workers/assets/upload?base64=true")
                .header("Authorization", "Bearer $uploadToken")
                .header("User-Agent", "Nexora-PocketHost/0.3.0")
                .post(multipart.build())
                .build()
            val uploadResponse = client.newCall(uploadRequest).execute()
            val uploadJson = uploadResponse.use { response ->
                val body = response.body?.string().orEmpty()
                parseCloudflareResponse(response.isSuccessful, body, "Subida de archivos")
            }
            val returnedToken = uploadJson.optJSONObject("result")?.optString("jwt").orEmpty()
            if (returnedToken.isNotBlank()) completionToken = returnedToken
        }

        val metadata = JSONObject()
            .put("main_module", "index.js")
            .put("compatibility_date", "2026-12-04")
            .put(
                "assets",
                JSONObject()
                    .put("jwt", completionToken)
                    .put("config", JSONObject().put("html_handling", "auto-trailing-slash"))
            )

        val workerCode = """
            export default {
              async fetch(request) {
                return new Response("Página no encontrada", {
                  status: 404,
                  headers: { "content-type": "text/plain; charset=utf-8" }
                });
              }
            };
        """.trimIndent()

        val workerBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "metadata",
                null,
                metadata.toString().toRequestBody("application/json".toMediaType())
            )
            .addFormDataPart(
                "index.js",
                "index.js",
                workerCode.toRequestBody("application/javascript+module".toMediaType())
            )
            .build()

        val deployRequest = Request.Builder()
            .url("$API/accounts/$ACCOUNT_ID/workers/scripts/${project.workerName}")
            .header("Authorization", "Bearer $apiToken")
            .header("User-Agent", "Nexora-PocketHost/0.3.0")
            .put(workerBody)
            .build()
        val deployResponse = client.newCall(deployRequest).execute()
        deployResponse.use { response ->
            parseCloudflareResponse(response.isSuccessful, response.body?.string().orEmpty(), "Publicación del sitio")
        }

        val enableRequest = Request.Builder()
            .url("$API/accounts/$ACCOUNT_ID/workers/scripts/${project.workerName}/subdomain")
            .header("Authorization", "Bearer $apiToken")
            .header("User-Agent", "Nexora-PocketHost/0.2.0")
            .post(
                JSONObject().put("enabled", true).put("previews_enabled", false)
                    .toString().toRequestBody("application/json".toMediaType())
            )
            .build()
        val enableResponse = client.newCall(enableRequest).execute()
        enableResponse.use { response ->
            parseCloudflareResponse(response.isSuccessful, response.body?.string().orEmpty(), "Activación de dirección pública")
        }

        return project.publicUrl
    }

    private fun collectAssets(root: File): List<AssetFile> {
        val base = root.canonicalFile
        val files = root.walkTopDown().filter { it.isFile }.toList()
        var total = 0L
        return files.map { file ->
            val canonical = file.canonicalFile
            require(canonical.path.startsWith(base.path + File.separator)) {
                "Se detectó un archivo fuera de la carpeta del sitio."
            }
            val size = canonical.length()
            require(size <= MAX_FILE_SIZE) {
                "El archivo ${canonical.name} supera el máximo de 25 MiB permitido por Cloudflare."
            }
            total += size
            require(total <= MAX_TOTAL_SIZE) {
                "El sitio supera el máximo de 100 MiB por publicación de Nexora PocketHost."
            }
            val relative = canonical.relativeTo(base).invariantSeparatorsPath
            val hash = sha256Truncated(canonical)
            AssetFile(canonical, "/$relative", hash, size)
        }
    }

    private fun sha256Truncated(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        BufferedInputStream(file.inputStream()).use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().copyOf(16).joinToString("") { byte ->
            "%02x".format(byte.toInt() and 0xff)
        }
    }

    private fun mimeType(file: File): String = when (file.extension.lowercase()) {
        "html", "htm" -> "text/html"
        "css" -> "text/css"
        "js", "mjs" -> "application/javascript"
        "json", "map" -> "application/json"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "ico" -> "image/x-icon"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "ttf" -> "font/ttf"
        "pdf" -> "application/pdf"
        "txt" -> "text/plain"
        else -> "application/octet-stream"
    }

    private fun cloudflareRequest(
        method: String,
        path: String,
        token: String,
        jsonBody: JSONObject
    ): JSONObject {
        val requestBody = jsonBody.toString().toRequestBody("application/json".toMediaType())
        val builder = Request.Builder()
            .url(API + path)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", "Nexora-PocketHost/0.2.0")
        val request = when (method) {
            "POST" -> builder.post(requestBody).build()
            "PUT" -> builder.put(requestBody).build()
            else -> error("Método HTTP no permitido.")
        }
        val response = client.newCall(request).execute()
        return response.use {
            parseCloudflareResponse(it.isSuccessful, it.body?.string().orEmpty(), "Cloudflare API")
        }
    }

    private fun parseCloudflareResponse(httpSuccess: Boolean, body: String, operation: String): JSONObject {
        val json = try {
            JSONObject(body)
        } catch (_: Exception) {
            throw IllegalStateException("$operation: Cloudflare devolvió una respuesta no válida.")
        }
        val apiSuccess = json.optBoolean("success", false)
        if (!httpSuccess || !apiSuccess) {
            val errors = json.optJSONArray("errors")
            val detail = if (errors != null && errors.length() > 0) {
                (0 until errors.length()).joinToString("; ") {
                    errors.optJSONObject(it)?.optString("message").orEmpty()
                }.ifBlank { "Error no especificado" }
            } else {
                "Revisa el token y los permisos de Workers Scripts Write."
            }
            throw IllegalStateException("$operation: $detail")
        }
        return json
    }
}