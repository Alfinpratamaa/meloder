package com.meloder.app.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        DownloadEntity::class,
        BatchGroupEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class MeloderDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao

    companion object {
        private const val DB_NAME = "meloder.db"

        fun create(context: Context): MeloderDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                MeloderDatabase::class.java,
                DB_NAME,
            ).build()
    }
}
