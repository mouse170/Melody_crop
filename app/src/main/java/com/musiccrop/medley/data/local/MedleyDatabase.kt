package com.musiccrop.medley.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.musiccrop.medley.domain.model.MatchStatus
import com.musiccrop.medley.domain.model.TrackStatus

class MedleyTypeConverters {
    @TypeConverter
    fun fromTrackStatus(status: TrackStatus): String = status.name

    @TypeConverter
    fun toTrackStatus(value: String): TrackStatus = TrackStatus.valueOf(value)

    @TypeConverter
    fun fromMatchStatus(status: MatchStatus): String = status.name

    @TypeConverter
    fun toMatchStatus(value: String): MatchStatus = MatchStatus.valueOf(value)
}

@Database(
    entities = [
        VideoProjectEntity::class,
        ReferenceTrackEntity::class,
        MatchedSegmentEntity::class
    ],
    version = 2,
    exportSchema = false
)
@TypeConverters(MedleyTypeConverters::class)
abstract class MedleyDatabase : RoomDatabase() {
    abstract fun videoProjectDao(): VideoProjectDao
    abstract fun referenceTrackDao(): ReferenceTrackDao
    abstract fun matchedSegmentDao(): MatchedSegmentDao

    companion object {
        @Volatile
        private var INSTANCE: MedleyDatabase? = null

        fun getInstance(context: Context): MedleyDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MedleyDatabase::class.java,
                    "medley_crop.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
