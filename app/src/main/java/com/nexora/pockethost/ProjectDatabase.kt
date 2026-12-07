package com.nexora.pockethost

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

internal object ProjectDataPolicy {
    const val MAX_ENTRIES = 100
    const val MAX_VALUE_BYTES = 4096
    private val idPattern = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    fun validProject(id: String) = idPattern.matches(id)
    fun validKey(key: String) = key.matches(Regex("[A-Za-z0-9_-]{1,64}"))
    fun validValue(value: String) = value.toByteArray(Charsets.UTF_8).size <= MAX_VALUE_BYTES
}

internal data class DataEntry(val key: String, val value: String, val published: Boolean)

/** Separate app-private SQLite database per project, never inside the served directory.
 * Web clients can only read explicitly published entries. All writes are native UI only. */
internal object ProjectDatabase {
    private fun name(id: String): String {
        require(ProjectDataPolicy.validProject(id)) { "ID de proyecto inválido." }
        return "pockethost-$id.db"
    }

    private class Helper(context: Context, name: String) : SQLiteOpenHelper(context, name, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE records (entry_key TEXT PRIMARY KEY NOT NULL, entry_value TEXT NOT NULL, published INTEGER NOT NULL DEFAULT 0 CHECK(published IN (0,1)))")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            error("Migración de datos no disponible.")
        }
    }

    private fun <T> access(context: Context, id: String, block: (SQLiteDatabase) -> T): T {
        val helper = Helper(context.applicationContext, name(id))
        return try { block(helper.writableDatabase) } finally { helper.close() }
    }

    @Synchronized
    fun entries(context: Context, id: String): List<DataEntry> =
        if (!context.getDatabasePath(name(id)).exists()) emptyList() else
            access(context, id) { db -> query(db, false) }

    private fun query(db: SQLiteDatabase, publicOnly: Boolean): List<DataEntry> =
        db.query("records", arrayOf("entry_key", "entry_value", "published"),
            if (publicOnly) "published = ?" else null, if (publicOnly) arrayOf("1") else null,
            null, null, "entry_key ASC", ProjectDataPolicy.MAX_ENTRIES.toString()).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(DataEntry(cursor.getString(0), cursor.getString(1), cursor.getInt(2) == 1))
            }
        }

    @Synchronized
    fun put(context: Context, id: String, key: String, value: String, published: Boolean) {
        require(ProjectDataPolicy.validKey(key)) { "Clave inválida: usa 1–64 letras, números, guiones o guiones bajos." }
        require(ProjectDataPolicy.validValue(value)) { "El valor supera 4 KB." }
        access(context, id) { db ->
            db.beginTransaction()
            try {
                val exists = db.query("records", arrayOf("entry_key"), "entry_key = ?", arrayOf(key),
                    null, null, null, "1").use { it.moveToFirst() }
                val count = android.database.DatabaseUtils.queryNumEntries(db, "records")
                require(exists || count < ProjectDataPolicy.MAX_ENTRIES) { "Límite de 100 registros alcanzado." }
                val values = ContentValues().apply {
                    put("entry_key", key)
                    put("entry_value", value)
                    put("published", if (published) 1 else 0)
                }
                check(db.insertWithOnConflict("records", null, values, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
    }

    @Synchronized
    fun remove(context: Context, id: String, key: String) {
        require(ProjectDataPolicy.validKey(key))
        if (context.getDatabasePath(name(id)).exists()) access(context, id) {
            it.delete("records", "entry_key = ?", arrayOf(key))
        }
    }

    @Synchronized
    fun publicJson(context: Context, id: String): String {
        val rows = if (!context.getDatabasePath(name(id)).exists()) emptyList() else
            access(context, id) { query(it, true) }
        return JSONObject().put("records", JSONArray().apply {
            rows.forEach { put(JSONObject().put("key", it.key).put("value", it.value)) }
        }).toString()
    }

    @Synchronized
    fun deleteEmpty(context: Context, id: String) {
        require(entries(context, id).isEmpty()) { "La base de datos contiene registros. Expórtalos y elimínalos desde el editor antes de borrar el proyecto." }
        val dbName = name(id)
        if (context.getDatabasePath(dbName).exists()) {
            check(context.deleteDatabase(dbName)) { "No se pudo eliminar la base vacía." }
        }
    }

    /** Restore only to an empty project, in one transaction. Imported entries are private. */
    @Synchronized
    fun restore(context: Context, id: String, bytes: ByteArray) {
        require(bytes.size in 1..(3 * 1024 * 1024)) { "Archivo de respaldo demasiado grande." }
        val json = JSONObject(Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString())
        require(json.getString("format") == "pockethost-data-v1") { "Formato de respaldo no compatible." }
        val records = json.getJSONArray("records")
        require(records.length() <= ProjectDataPolicy.MAX_ENTRIES) { "Demasiados registros." }
        val keys = mutableSetOf<String>()
        val rows = (0 until records.length()).map {
            val row = records.getJSONObject(it)
            val key = row.get("key") as? String ?: error("Clave inválida.")
            val value = row.get("value") as? String ?: error("Valor inválido.")
            require(ProjectDataPolicy.validKey(key) && ProjectDataPolicy.validValue(value) && keys.add(key)) {
                "Registro inválido o duplicado."
            }
            DataEntry(key, value, false)
        }
        access(context, id) { db ->
            db.beginTransaction()
            try {
                require(android.database.DatabaseUtils.queryNumEntries(db, "records") == 0L) {
                    "Solo puedes restaurar en una base vacía."
                }
                rows.forEach { row ->
                    val values = ContentValues().apply {
                        put("entry_key", row.key)
                        put("entry_value", row.value)
                        put("published", 0)
                    }
                    check(db.insertOrThrow("records", null, values) != -1L)
                }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
    }

    @Synchronized
    fun backupJson(context: Context, id: String): String =
        JSONObject().put("format", "pockethost-data-v1").put("project", id)
            .put("records", JSONArray().apply {
                entries(context, id).forEach {
                    put(JSONObject().put("key", it.key).put("value", it.value).put("published", it.published))
                }
            }).toString()
}
