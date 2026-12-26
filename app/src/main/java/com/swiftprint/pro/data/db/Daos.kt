package com.swiftprint.pro.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PrinterDao {
    @Query("SELECT * FROM printer_profiles ORDER BY isDefault DESC, createdAt ASC")
    fun observeAll(): Flow<List<PrinterProfileEntity>>

    @Query("SELECT * FROM printer_profiles ORDER BY isDefault DESC, createdAt ASC")
    suspend fun getAll(): List<PrinterProfileEntity>

    @Query("SELECT * FROM printer_profiles WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): PrinterProfileEntity?

    @Query("SELECT * FROM printer_profiles WHERE isDefault = 1 LIMIT 1")
    suspend fun getDefaultPrinter(): PrinterProfileEntity?

    @Query("SELECT * FROM printer_profiles WHERE isBackup = 1 LIMIT 1")
    suspend fun getBackupPrinter(): PrinterProfileEntity?

    @Query("SELECT * FROM printer_profiles WHERE ipAddress = :ip LIMIT 1")
    suspend fun getByIp(ip: String): PrinterProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(printer: PrinterProfileEntity): Long

    @Update
    suspend fun update(printer: PrinterProfileEntity)

    @Delete
    suspend fun delete(printer: PrinterProfileEntity)

    @Query("UPDATE printer_profiles SET isDefault = 0")
    suspend fun clearDefaultFlag()

    @Query("UPDATE printer_profiles SET isDefault = 1 WHERE id = :id")
    suspend fun setDefaultById(id: Long)

    @Query("UPDATE printer_profiles SET isBackup = 0")
    suspend fun clearBackupFlag()

    @Query("UPDATE printer_profiles SET isBackup = 1 WHERE id = :id")
    suspend fun setBackupById(id: Long)
}

@Dao
interface PresetDao {
    @Query("SELECT * FROM print_presets ORDER BY sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<PresetEntity>>

    @Query("SELECT COUNT(*) FROM print_presets")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(preset: PresetEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(presets: List<PresetEntity>)

    @Update
    suspend fun update(preset: PresetEntity)

    @Delete
    suspend fun delete(preset: PresetEntity)
}

@Dao
interface PrintJobDao {
    @Query(
        """
        SELECT * FROM print_jobs
        WHERE status NOT IN ('COMPLETED', 'CANCELLED')
        ORDER BY
            CASE status
                WHEN 'PRINTING' THEN 0
                WHEN 'OPTIMIZING' THEN 1
                WHEN 'CONNECTING' THEN 2
                WHEN 'RECONNECTING' THEN 3
                WHEN 'PAUSED_MANUAL_DUPLEX' THEN 4
                WHEN 'PAUSED_ERROR' THEN 5
                WHEN 'QUEUED' THEN 6
                WHEN 'PAUSED_USER' THEN 7
                ELSE 8
            END ASC,
            priorityOrder ASC,
            createdAt ASC
        """
    )
    fun observeActiveQueue(): Flow<List<PrintJobEntity>>

    @Query("SELECT * FROM print_jobs ORDER BY createdAt DESC LIMIT 50")
    fun observeRecentJobs(): Flow<List<PrintJobEntity>>

    @Query("SELECT * FROM print_jobs WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): PrintJobEntity?

    @Query("SELECT * FROM print_jobs WHERE status = 'QUEUED' ORDER BY priorityOrder ASC, createdAt ASC LIMIT 1")
    suspend fun getNextQueuedJob(): PrintJobEntity?

    @Query(
        """
        SELECT * FROM print_jobs
        WHERE status IN ('PRINTING', 'OPTIMIZING', 'CONNECTING', 'RECONNECTING', 'PAUSED_ERROR', 'PAUSED_MANUAL_DUPLEX')
        ORDER BY priorityOrder ASC
        """
    )
    suspend fun getInterruptedOrPausedJobs(): List<PrintJobEntity>

    @Query("SELECT COUNT(*) FROM print_jobs WHERE status IN ('QUEUED', 'OPTIMIZING', 'CONNECTING', 'PRINTING', 'RECONNECTING', 'PAUSED_ERROR', 'PAUSED_MANUAL_DUPLEX', 'PAUSED_USER')")
    fun observeQueueDepth(): Flow<Int>

    @Query("SELECT MIN(priorityOrder) FROM print_jobs WHERE status = 'QUEUED'")
    suspend fun getMinQueuedPriority(): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(job: PrintJobEntity): Long

    @Update
    suspend fun update(job: PrintJobEntity)

    @Query("UPDATE print_jobs SET status = :status, faultType = :faultType, faultMessage = :faultMessage WHERE id = :id")
    suspend fun updateStatusAndFault(id: Long, status: String, faultType: String, faultMessage: String)

    @Query("UPDATE print_jobs SET lastConfirmedPage = :page, progressPercent = :progress, transferSpeedKbps = :speedKbps WHERE id = :id")
    suspend fun updateProgressCheckpoint(id: Long, page: Int, progress: Int, speedKbps: Int)

    @Query("UPDATE print_jobs SET optimizedFilePath = :path, optimizedSizeBytes = :bytes, totalPages = :totalPages WHERE id = :id")
    suspend fun updateOptimizationResult(id: Long, path: String, bytes: Long, totalPages: Int)

    @Query("UPDATE print_jobs SET priorityOrder = :priority WHERE id = :id")
    suspend fun updatePriority(id: Long, priority: Long)

    @Query("UPDATE print_jobs SET printerId = :printerId, printerName = :printerName WHERE status = 'QUEUED'")
    suspend fun rerouteQueuedJobsToPrinter(printerId: Long, printerName: String)

    @Query("DELETE FROM print_jobs WHERE status IN ('COMPLETED', 'CANCELLED', 'FAILED')")
    suspend fun clearFinishedJobs()

    @Query("DELETE FROM print_jobs WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface PrintHistoryDao {
    @Query("SELECT * FROM print_history ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<PrintHistoryEntity>>

    @Query("SELECT * FROM print_history ORDER BY timestamp DESC")
    suspend fun getAll(): List<PrintHistoryEntity>

    @Query("SELECT COALESCE(SUM(pagesPrinted * copies), 0) FROM print_history WHERE status = 'COMPLETED' AND timestamp >= :sinceMillis")
    fun observePagesSince(sinceMillis: Long): Flow<Int>

    @Query("SELECT COALESCE(SUM(pagesPrinted * copies), 0) FROM print_history WHERE status = 'COMPLETED' AND isColor = 1 AND timestamp >= :sinceMillis")
    fun observeColorPagesSince(sinceMillis: Long): Flow<Int>

    @Query("SELECT COALESCE(SUM(pagesPrinted * copies), 0) FROM print_history WHERE status = 'COMPLETED' AND isColor = 0 AND timestamp >= :sinceMillis")
    fun observeBwPagesSince(sinceMillis: Long): Flow<Int>

    @Query("SELECT COALESCE(SUM(estimatedCost), 0.0) FROM print_history WHERE status = 'COMPLETED' AND timestamp >= :sinceMillis")
    fun observeCostSince(sinceMillis: Long): Flow<Double>

    @Query("SELECT COALESCE(SUM(estimatedRevenue), 0.0) FROM print_history WHERE status = 'COMPLETED' AND timestamp >= :sinceMillis")
    fun observeRevenueSince(sinceMillis: Long): Flow<Double>

    @Query("SELECT COALESCE(SUM(faultsRecovered), 0) FROM print_history")
    fun observeTotalFaultsRecovered(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: PrintHistoryEntity): Long

    @Query("DELETE FROM print_history")
    suspend fun clearAll()
}

@Dao
interface SavedDraftDao {
    @Query("SELECT * FROM saved_drafts WHERE expiresAt > :nowMillis ORDER BY createdAt DESC")
    fun observeActiveDrafts(nowMillis: Long): Flow<List<SavedDraftEntity>>

    @Query("SELECT * FROM saved_drafts ORDER BY createdAt DESC")
    fun observeAllDrafts(): Flow<List<SavedDraftEntity>>

    @Query("SELECT * FROM saved_drafts WHERE sourceContentHash = :hash AND expiresAt > :nowMillis ORDER BY createdAt DESC LIMIT 1")
    suspend fun findByContentHash(hash: String, nowMillis: Long): SavedDraftEntity?

    @Query("SELECT * FROM saved_drafts WHERE sourceContentHash = :hash AND optimizationKey = :optKey AND optimizedFilePath IS NOT NULL AND expiresAt > :nowMillis LIMIT 1")
    suspend fun findReusableOptimizedDraft(hash: String, optKey: String, nowMillis: Long): SavedDraftEntity?

    @Query("SELECT * FROM saved_drafts WHERE expiresAt <= :nowMillis")
    suspend fun getExpiredDrafts(nowMillis: Long): List<SavedDraftEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(draft: SavedDraftEntity): Long

    @Update
    suspend fun update(draft: SavedDraftEntity)

    @Delete
    suspend fun delete(draft: SavedDraftEntity)

    @Query("DELETE FROM saved_drafts WHERE expiresAt <= :nowMillis")
    suspend fun deleteExpired(nowMillis: Long)
}

@Dao
interface ErrorLogDao {
    @Query("SELECT * FROM error_logs ORDER BY timestamp DESC LIMIT 500")
    fun observeAll(): Flow<List<ErrorLogEntity>>

    @Query("SELECT * FROM error_logs ORDER BY timestamp DESC LIMIT 500")
    suspend fun getAll(): List<ErrorLogEntity>

    @Query("SELECT COUNT(*) FROM error_logs WHERE severity = 'ERROR'")
    fun observeErrorCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: ErrorLogEntity): Long

    @Query("DELETE FROM error_logs WHERE id NOT IN (SELECT id FROM error_logs ORDER BY timestamp DESC LIMIT 500)")
    suspend fun trimToLatest500()

    @Query("DELETE FROM error_logs")
    suspend fun clearAll()
}
