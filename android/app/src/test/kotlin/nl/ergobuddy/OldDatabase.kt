package nl.ergobuddy

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONObject
import java.io.File

/** A database file as a build with schema [version] left it, made from the exported schema and filled by [fill]; returns [name]. */
fun Context.oldDatabase(version: Int, name: String = "migration-$version.db", fill: SQLiteDatabase.() -> Unit): String {
    val schema = JSONObject(File("../storage/schemas/nl.ergobuddy.storage.ErgoDatabase/$version.json").readText()).getJSONObject("database")
    val file = getDatabasePath(name)
    file.parentFile!!.mkdirs()
    SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            fun run(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", table))
            run(entity.getString("createSql"))
            val indices = entity.optJSONArray("indices") ?: continue
            for (n in 0 until indices.length()) run(indices.getJSONObject(n).getString("createSql"))
        }
        db.fill()
        db.version = version
    }
    return name
}
