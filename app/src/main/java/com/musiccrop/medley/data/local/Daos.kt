package com.musiccrop.medley.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface VideoProjectDao {
    @Query("SELECT * FROM video_projects ORDER BY updatedAt DESC")
    fun observeAllProjects(): Flow<List<VideoProjectEntity>>

    @Query("SELECT * FROM video_projects WHERE id = :projectId")
    fun observeProject(projectId: Long): Flow<VideoProjectEntity?>

    @Query("SELECT * FROM video_projects WHERE id = :projectId")
    suspend fun getProject(projectId: Long): VideoProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(project: VideoProjectEntity): Long

    @Update
    suspend fun update(project: VideoProjectEntity)

    @Delete
    suspend fun delete(project: VideoProjectEntity)
}

@Dao
interface ReferenceTrackDao {
    @Query("SELECT * FROM reference_tracks WHERE projectId = :projectId ORDER BY addedAt ASC")
    fun observeTracks(projectId: Long): Flow<List<ReferenceTrackEntity>>

    @Query("SELECT * FROM reference_tracks WHERE projectId = :projectId ORDER BY addedAt ASC")
    suspend fun getTracks(projectId: Long): List<ReferenceTrackEntity>

    @Query("SELECT * FROM reference_tracks WHERE id = :trackId")
    suspend fun getTrack(trackId: Long): ReferenceTrackEntity?

    @Query("SELECT * FROM reference_tracks WHERE status = 'READY' AND localAudioPath IS NOT NULL ORDER BY addedAt DESC")
    fun observeAllReadyTracks(): Flow<List<ReferenceTrackEntity>>

    @Query("SELECT * FROM reference_tracks WHERE sourceUrl = :sourceUrl AND status = 'READY' AND localAudioPath IS NOT NULL ORDER BY addedAt DESC LIMIT 1")
    suspend fun findLatestReadyByUrl(sourceUrl: String): ReferenceTrackEntity?

    @Query("SELECT COUNT(*) FROM reference_tracks WHERE localAudioPath = :localAudioPath")
    suspend fun countTracksUsingFile(localAudioPath: String): Int

    @Query("UPDATE reference_tracks SET localAudioPath = NULL, status = :status, errorMessage = :errorMessage WHERE localAudioPath = :localAudioPath")
    suspend fun clearAudioPathReferences(
        localAudioPath: String,
        status: com.musiccrop.medley.domain.model.TrackStatus,
        errorMessage: String?
    )

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(track: ReferenceTrackEntity): Long

    @Update
    suspend fun update(track: ReferenceTrackEntity)

    @Delete
    suspend fun delete(track: ReferenceTrackEntity)
}

@Dao
interface MatchedSegmentDao {
    @Query("SELECT * FROM matched_segments WHERE projectId = :projectId ORDER BY orderIndex ASC")
    fun observeSegments(projectId: Long): Flow<List<MatchedSegmentEntity>>

    @Query("SELECT * FROM matched_segments WHERE projectId = :projectId ORDER BY orderIndex ASC")
    suspend fun getSegments(projectId: Long): List<MatchedSegmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(segments: List<MatchedSegmentEntity>)

    @Update
    suspend fun update(segment: MatchedSegmentEntity)

    @Query("DELETE FROM matched_segments WHERE projectId = :projectId")
    suspend fun clearProjectSegments(projectId: Long)

    @Transaction
    suspend fun replaceSegments(projectId: Long, segments: List<MatchedSegmentEntity>) {
        clearProjectSegments(projectId)
        insertAll(segments)
    }
}
