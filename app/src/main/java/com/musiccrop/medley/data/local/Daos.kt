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
