package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "saved_scans")
data class ScanEntity(
    @PrimaryKey val id: String,
    val timestampMillis: Long,
    val specimenTag: String,
    val focusMode: String,
    val aiMode: String,
    val zoomFactor: Float,
    val effectiveMagnification: Int,
    val sharpnessPercent: Int,
    val subjectKey: String,
    val observationsDelimited: String,
    val customSubjectText: String?,
    val customObservationsDelimited: String,
    val customNextActionText: String?,
    val confidence: String,
    val nextActionKey: String,
    val micronsPerPixel: Double,
    val imageFilePath: String,
    val flatFieldApplied: Boolean
)

@Dao
interface ScanDao {
    @Query("SELECT * FROM saved_scans ORDER BY timestampMillis DESC")
    fun observeAllScans(): Flow<List<ScanEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScan(scan: ScanEntity)

    @Query("DELETE FROM saved_scans WHERE id = :id")
    suspend fun deleteScanById(id: String)
}

@Database(entities = [ScanEntity::class], version = 2, exportSchema = false)
abstract class ScanHistoryDatabase : RoomDatabase() {
    abstract fun scanDao(): ScanDao

    companion object {
        @Volatile
        private var instance: ScanHistoryDatabase? = null

        fun getInstance(context: Context): ScanHistoryDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ScanHistoryDatabase::class.java,
                    "eytatye_scans.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
