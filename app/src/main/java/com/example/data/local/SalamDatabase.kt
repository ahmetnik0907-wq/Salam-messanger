package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        PeerEntity::class,
        ChatEntity::class,
        MessageEntity::class,
        SeenMessageEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class SalamDatabase : RoomDatabase() {
    abstract fun peerDao(): PeerDao
    abstract fun chatDao(): ChatDao
    abstract fun messageDao(): MessageDao
    abstract fun seenMessageDao(): SeenMessageDao

    companion object {
        @Volatile
        private var INSTANCE: SalamDatabase? = null

        fun getInstance(context: Context): SalamDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SalamDatabase::class.java,
                    "salam_offline_db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
