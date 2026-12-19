package com.moread.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.moread.app.core.model.BookEntity
import com.moread.app.core.model.BookmarkEntity

@Database(
    entities = [BookEntity::class, BookmarkEntity::class],
    version = 1,
    exportSchema = true
)
abstract class MoReadDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun bookmarkDao(): BookmarkDao

    companion object {
        @Volatile
        private var instance: MoReadDatabase? = null

        fun getInstance(context: Context): MoReadDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MoReadDatabase::class.java,
                    "moread.db"
                ).fallbackToDestructiveMigration().build().also { instance = it }
            }
    }
}
