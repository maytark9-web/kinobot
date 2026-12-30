package ai.maytark.kinobot

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** One line of the conversation, as it is stored on the phone. */
data class ChatMessage(val id: Long, val fromUser: Boolean, val text: String, val ts: Long)

/**
 * The conversation, kept on the device. Nothing is trimmed and nothing resets on launch:
 * every message stays until he deletes it himself.
 */
class ChatStore(context: Context) : SQLiteOpenHelper(context, DB, null, VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE messages (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "from_user INTEGER NOT NULL, " +
                "body TEXT NOT NULL, " +
                "ts INTEGER NOT NULL)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Only ever add columns; the transcript is never dropped.
        if (oldVersion < 2) {
            try {
                db.execSQL("ALTER TABLE messages ADD COLUMN kind TEXT")
            } catch (_: Throwable) {
            }
        }
    }

    fun add(fromUser: Boolean, text: String): Long {
        val values = ContentValues().apply {
            put("from_user", if (fromUser) 1 else 0)
            put("body", text)
            put("ts", System.currentTimeMillis())
        }
        return try {
            writableDatabase.insert("messages", null, values)
        } catch (t: Throwable) {
            -1L
        }
    }

    fun all(): List<ChatMessage> {
        val out = ArrayList<ChatMessage>()
        try {
            readableDatabase.query(
                "messages", arrayOf("id", "from_user", "body", "ts"),
                null, null, null, null, "id ASC"
            ).use { c ->
                while (c.moveToNext()) {
                    out.add(
                        ChatMessage(
                            c.getLong(0),
                            c.getInt(1) == 1,
                            c.getString(2).orEmpty(),
                            c.getLong(3)
                        )
                    )
                }
            }
        } catch (t: Throwable) {
            return emptyList()
        }
        return out
    }

    fun delete(id: Long) {
        try {
            writableDatabase.delete("messages", "id = ?", arrayOf(id.toString()))
        } catch (_: Throwable) {
        }
    }

    /** Deletes one stored line by its text (the transcript view carries the text). */
    fun deleteByText(text: String) {
        try {
            writableDatabase.delete("messages", "body = ?", arrayOf(text))
        } catch (_: Throwable) {
        }
    }

    fun isEmpty(): Boolean = all().isEmpty()

    companion object {
        private const val DB = "chat.db"
        private const val VERSION = 2
    }
}
