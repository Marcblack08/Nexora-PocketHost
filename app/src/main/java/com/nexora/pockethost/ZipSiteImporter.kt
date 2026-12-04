package com.nexora.pockethost

import android.content.Context
import android.net.Uri
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

object ZipSiteImporter {
    private const val MAX_ZIP = 100L * 1024 * 1024
    private const val MAX_UNPACKED = 250L * 1024 * 1024
    private const val MAX_ENTRIES = 5000

    fun import(context: Context, uri: Uri, displayName: String): SiteProject {
        val id = UUID.randomUUID().toString()
        val destination = File(context.filesDir, "sites/$id")
        check(destination.mkdirs()) { "No se pudo crear la carpeta del proyecto." }
        try {
            val temp = File(context.cacheDir, "$id.zip")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= MAX_ZIP) { "El ZIP supera 100 MB." }
                        output.write(buffer, 0, n)
                    }
                }
            } ?: error("No se pudo leer el ZIP.")

            var unpacked = 0L
            var entries = 0
            ZipInputStream(BufferedInputStream(temp.inputStream())).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries++
                    require(entries <= MAX_ENTRIES) { "Demasiados archivos en el ZIP." }
                    val relative = entry.name.replace('\\', '/')
                    require(relative.isNotBlank() && !relative.startsWith("/") &&
                        !Regex("^[A-Za-z]:").containsMatchIn(relative)) {
                        "Ruta insegura en el ZIP."
                    }
                    val target = File(destination, relative).canonicalFile
                    val base = destination.canonicalFile
                    require(target.path == base.path || target.path.startsWith(base.path + File.separator)) {
                        "El ZIP intenta escribir fuera de la carpeta del proyecto."
                    }
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { output ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val n = zip.read(buffer)
                                if (n < 0) break
                                unpacked += n
                                require(unpacked <= MAX_UNPACKED) { "El ZIP extraído supera 250 MB." }
                                output.write(buffer, 0, n)
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
            temp.delete()
            require(File(destination, "index.html").isFile) {
                "No se encontró index.html en la raíz del ZIP."
            }

            val name = displayName.trim().take(60).ifBlank { "Sitio web" }
            val existing = ProjectStore(context).load()
            val usedPorts = existing.map { it.port }.toSet()
            val port = (8081..8180).firstOrNull { it !in usedPorts }
                ?: error("No hay puertos locales disponibles.")
            val slug = ProjectAddress.uniqueSlug(name, existing.map { it.slug }.toSet(), id.substring(0, 4))
            val workerName = ProjectAddress.workerName(slug)
            val publicUrl = ProjectAddress.publicUrl(workerName)

            return SiteProject(
                id = id,
                name = name,
                port = port,
                createdAt = System.currentTimeMillis(),
                slug = slug,
                workerName = workerName,
                publicUrl = publicUrl,
                published = false
            )
        } catch (e: Exception) {
            destination.deleteRecursively()
            throw e
        }
    }
}