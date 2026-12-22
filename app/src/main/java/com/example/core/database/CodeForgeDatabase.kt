package com.example.core.database

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.core.model.BuildRecordEntity
import com.example.core.model.OperationHistoryEntity
import com.example.core.model.ProjectEntity
import com.example.core.model.RecentFileEntity
import com.example.core.quality.QualityReportEntity
import com.example.core.quality.RepairHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY isPinned DESC, lastModified DESC")
    fun observeProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(project: ProjectEntity)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE projects SET buildStatus = :status, lastModified = :modified WHERE id = :id")
    suspend fun updateBuildStatus(id: String, status: String, modified: Long = System.currentTimeMillis())

    @Query("UPDATE projects SET fileCount = :count, lastModified = :modified WHERE id = :id")
    suspend fun updateFileCount(id: String, count: Int, modified: Long = System.currentTimeMillis())

    @Query("UPDATE projects SET isPinned = :pinned WHERE id = :id")
    suspend fun updatePinned(id: String, pinned: Boolean)
}

@Dao
interface RecentFileDao {
    @Query("SELECT * FROM recent_files ORDER BY lastOpened DESC LIMIT 20")
    fun observeRecentFiles(): Flow<List<RecentFileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(file: RecentFileEntity)

    @Query("DELETE FROM recent_files WHERE path = :path")
    suspend fun deleteByPath(path: String)

    @Query("DELETE FROM recent_files WHERE projectId = :projectId")
    suspend fun deleteForProject(projectId: String)
}

@Dao
interface BuildRecordDao {
    @Query("SELECT * FROM build_records ORDER BY timestamp DESC LIMIT 100")
    fun observeBuilds(): Flow<List<BuildRecordEntity>>

    @Insert
    suspend fun insert(record: BuildRecordEntity): Long

    @Query("DELETE FROM build_records")
    suspend fun clearAll()
}

@Dao
interface OperationHistoryDao {
    @Query("SELECT * FROM operation_history ORDER BY timestamp DESC LIMIT 200")
    fun observeHistory(): Flow<List<OperationHistoryEntity>>

    @Query("SELECT batchId FROM operation_history ORDER BY timestamp DESC LIMIT 1")
    suspend fun latestBatchId(): String?

    @Query("SELECT * FROM operation_history WHERE batchId = :batchId ORDER BY id DESC")
    suspend fun getByBatch(batchId: String): List<OperationHistoryEntity>

    @Insert
    suspend fun insertAll(records: List<OperationHistoryEntity>)

    @Query("DELETE FROM operation_history WHERE batchId = :batchId")
    suspend fun deleteBatch(batchId: String)
}

@Dao
interface QualityReportDao {
    @Query("SELECT * FROM quality_reports ORDER BY createdAt DESC LIMIT 50")
    fun observeReports(): Flow<List<QualityReportEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(report: QualityReportEntity)

    @Query("DELETE FROM quality_reports WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM quality_reports")
    suspend fun clearAll()
}

@Dao
interface RepairHistoryDao {
    @Query("SELECT * FROM repair_history ORDER BY timestamp DESC LIMIT 100")
    fun observeRepairs(): Flow<List<RepairHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(repair: RepairHistoryEntity)

    @Query("UPDATE repair_history SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("SELECT * FROM repair_history WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): RepairHistoryEntity?
}

@Database(
    entities = [
        ProjectEntity::class,
        RecentFileEntity::class,
        BuildRecordEntity::class,
        OperationHistoryEntity::class,
        com.example.core.quality.QualityReportEntity::class,
        com.example.core.quality.RepairHistoryEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class CodeForgeDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun recentFileDao(): RecentFileDao
    abstract fun buildRecordDao(): BuildRecordDao
    abstract fun operationHistoryDao(): OperationHistoryDao
    abstract fun qualityReportDao(): QualityReportDao
    abstract fun repairHistoryDao(): RepairHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: CodeForgeDatabase? = null

        fun getInstance(context: Context): CodeForgeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CodeForgeDatabase::class.java,
                    "codeforge_ide.db",
                ).fallbackToDestructiveMigration(dropAllTables = true).build().also {
                    INSTANCE = it
                }
            }
        }
    }
}
