package com.tvrongo.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update

/** Sursă salvată de utilizator sau extrasă automat (persistată local). */
@Entity(tableName = "sources", indices = [Index("channelKey")])
data class SourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val channelKey: String,
    val url: String,
    val label: String?,
    /** "USER" | "EXTRACTED" | "HIDDEN" (HIDDEN = mormânt pt. sursele din APK) */
    val origin: String,
    val sortOrder: Int = 0,
    val addedAt: Long = System.currentTimeMillis()
)

/** Reminder pentru un program din grila TV. */
@Entity(tableName = "reminders", indices = [Index("startEpoch")])
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val channelKey: String,
    val channelName: String,
    val programTitle: String,
    val startEpoch: Long,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface SourceDao {
    @Query("SELECT * FROM sources WHERE channelKey = :key ORDER BY sortOrder, addedAt")
    suspend fun forChannel(key: String): List<SourceEntity>

    @Query("SELECT * FROM sources ORDER BY channelKey, sortOrder, addedAt")
    suspend fun all(): List<SourceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: SourceEntity): Long

    @Update
    suspend fun update(entity: SourceEntity)

    @Query("DELETE FROM sources WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM sources WHERE channelKey = :key AND url = :url AND origin != 'HIDDEN'")
    suspend fun deleteByUrl(key: String, url: String)

    @Query("DELETE FROM sources WHERE channelKey = :key AND url = :url")
    suspend fun deleteAnyByUrl(key: String, url: String)

    @Query("SELECT COUNT(*) FROM sources")
    suspend fun count(): Int

    @Query("DELETE FROM sources WHERE channelKey = :key AND origin = 'HIDDEN'")
    suspend fun clearHidden(key: String)

    @Query("DELETE FROM sources")
    suspend fun clearAll()
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders WHERE startEpoch >= :now ORDER BY startEpoch")
    suspend fun upcoming(now: Long): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE id = :id")
    suspend fun byId(id: Long): ReminderEntity?

    @Query("SELECT * FROM reminders WHERE startEpoch BETWEEN :from AND :to")
    suspend fun between(from: Long, to: Long): List<ReminderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ReminderEntity): Long

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM reminders WHERE startEpoch < :threshold")
    suspend fun pruneOld(threshold: Long)
}

@Database(
    entities = [SourceEntity::class, ReminderEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun sourceDao(): SourceDao
    abstract fun reminderDao(): ReminderDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "tvgo.db"
                ).fallbackToDestructiveMigration().build().also { instance = it }
            }
    }
}
