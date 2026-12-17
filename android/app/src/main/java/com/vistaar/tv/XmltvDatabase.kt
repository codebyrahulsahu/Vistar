package com.vistaar.tv

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "xmltv_programmes", primaryKeys = ["channelId", "startTimeMs", "stopTimeMs"],
    indices = [Index(value = ["channelId", "startTimeMs", "stopTimeMs"]), Index(value = ["stopTimeMs"])])
data class XmltvEntry(val channelId: Long, val startTimeMs: Long, val stopTimeMs: Long, val title: String, val description: String)

/** A staging table lets downloads fail or be cancelled without disturbing the last good schedule. */
@Entity(tableName = "xmltv_staging", primaryKeys = ["batch", "channelId", "startTimeMs", "stopTimeMs"])
data class XmltvStaged(val batch: String, val channelId: Long, val startTimeMs: Long, val stopTimeMs: Long, val title: String, val description: String)

@Dao
abstract class XmltvDao {
    @Query("SELECT * FROM xmltv_programmes WHERE channelId = :channelId ORDER BY startTimeMs")
    abstract fun observe(channelId: Long): Flow<List<XmltvEntry>>

    @Query("SELECT * FROM xmltv_programmes ORDER BY startTimeMs, channelId")
    abstract fun observeAll(): Flow<List<XmltvEntry>>

    /** Global programme search stays in Room and never starts a network request. */
    @Query("SELECT * FROM xmltv_programmes WHERE instr(lower(title), lower(:query)) > 0 ORDER BY startTimeMs, channelId")
    abstract fun searchTitles(query: String): Flow<List<XmltvEntry>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract fun stage(items: List<XmltvStaged>)

    @Query("DELETE FROM xmltv_staging WHERE batch = :batch")
    abstract fun clearBatch(batch: String)

    @Query("DELETE FROM xmltv_staging")
    abstract fun clearStaging()

    @Query("DELETE FROM xmltv_programmes")
    protected abstract fun clearProgrammes()

    @Query("INSERT OR REPLACE INTO xmltv_programmes (channelId, startTimeMs, stopTimeMs, title, description) SELECT channelId, startTimeMs, stopTimeMs, title, description FROM xmltv_staging WHERE batch = :batch AND stopTimeMs > :now")
    protected abstract fun copyBatch(batch: String, now: Long)

    @Query("SELECT COUNT(*) FROM xmltv_staging WHERE batch = :batch AND stopTimeMs > :now")
    protected abstract fun validCount(batch: String, now: Long): Int

    @Transaction
    open fun commitBatch(batch: String, now: Long): Boolean {
        if (validCount(batch, now) == 0) { clearBatch(batch); return false }
        clearProgrammes()
        copyBatch(batch, now)
        clearBatch(batch)
        return true
    }
}

@Database(entities = [XmltvEntry::class, XmltvStaged::class], version = 1, exportSchema = false)
abstract class XmltvDatabase : RoomDatabase() {
    abstract fun programmes(): XmltvDao
    companion object {
        @Volatile private var instance: XmltvDatabase? = null
        fun get(context: Context): XmltvDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, XmltvDatabase::class.java, "xmltv-schedules.db").build().also { instance = it }
        }
    }
}
