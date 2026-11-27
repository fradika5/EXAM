package com.example.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ExamDao {
    // --- ExamConfig (Read / Create / Update) ---
    @Query("SELECT * FROM exam_config WHERE id = 1 LIMIT 1")
    fun observeConfig(): Flow<ExamConfigEntity?>

    @Query("SELECT * FROM exam_config WHERE id = 1 LIMIT 1")
    suspend fun getConfigOnce(): ExamConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConfig(config: ExamConfigEntity)

    // --- ExamProfile (Full CRUD) ---
    @Query("SELECT * FROM exam_profiles ORDER BY isActive DESC, updatedAt DESC")
    fun observeProfiles(): Flow<List<ExamProfileEntity>>

    @Query("SELECT * FROM exam_profiles WHERE isActive = 1 LIMIT 1")
    fun observeActiveProfile(): Flow<ExamProfileEntity?>

    @Query("SELECT * FROM exam_profiles")
    suspend fun getAllProfilesOnce(): List<ExamProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProfile(profile: ExamProfileEntity): Long

    @Update
    suspend fun updateProfile(profile: ExamProfileEntity)

    @Delete
    suspend fun deleteProfile(profile: ExamProfileEntity)

    @Query("UPDATE exam_profiles SET isActive = 0")
    suspend fun deactivateAllProfiles()

    @Query("UPDATE exam_profiles SET isActive = 1, updatedAt = :timestamp WHERE id = :profileId")
    suspend fun activateProfileById(profileId: Long, timestamp: Long = System.currentTimeMillis())

    @Transaction
    suspend fun setActiveProfile(profileId: Long) {
        deactivateAllProfiles()
        activateProfileById(profileId)
    }

    // --- ExamSession (Create / Read / Update / Delete) ---
    @Query("SELECT * FROM exam_sessions ORDER BY startedAt DESC LIMIT 50")
    fun observeSessions(): Flow<List<ExamSessionEntity>>

    @Insert
    suspend fun insertSession(session: ExamSessionEntity): Long

    @Query("UPDATE exam_sessions SET resolvedHost = :host WHERE id = :sessionId")
    suspend fun updateSessionResolvedHost(sessionId: Long, host: String)

    @Query("UPDATE exam_sessions SET violationCount = violationCount + 1 WHERE id = :sessionId")
    suspend fun incrementSessionViolations(sessionId: Long)

    @Query("UPDATE exam_sessions SET endedAt = :endedAt, exitReason = :exitReason WHERE id = :sessionId")
    suspend fun finishSession(sessionId: Long, endedAt: Long, exitReason: String)

    @Query("DELETE FROM exam_sessions")
    suspend fun clearAllSessions()

    // --- ViolationLog (Create / Read / Delete) ---
    @Query("SELECT * FROM violation_logs ORDER BY timestamp DESC LIMIT 200")
    fun observeViolationLogs(): Flow<List<ViolationLogEntity>>

    @Insert
    suspend fun insertViolationLog(log: ViolationLogEntity): Long

    @Query("DELETE FROM violation_logs WHERE id = :logId")
    suspend fun deleteViolationLogById(logId: Long)

    @Query("DELETE FROM violation_logs")
    suspend fun clearAllViolationLogs()
}
