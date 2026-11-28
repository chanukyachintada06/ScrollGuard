package com.example.data.db

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.security.SecurityVault
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [
        UsageSessionEntity::class,
        DailyStatEntity::class,
        LimitRuleEntity::class,
        LockStateEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class ScrollGuardDatabase : RoomDatabase() {
    abstract fun usageSessionDao(): UsageSessionDao
    abstract fun dailyStatDao(): DailyStatDao
    abstract fun limitRuleDao(): LimitRuleDao
    abstract fun lockStateDao(): LockStateDao

    companion object {
        private const val DB_NAME = "scrollguard_encrypted.db"

        @Volatile
        private var instance: ScrollGuardDatabase? = null

        fun getInstance(context: Context, securityVault: SecurityVault): ScrollGuardDatabase {
            return instance ?: synchronized(this) {
                instance ?: buildEncryptedDatabase(context.applicationContext, securityVault)
                    .also { instance = it }
            }
        }

        private fun buildEncryptedDatabase(
            context: Context,
            securityVault: SecurityVault,
        ): ScrollGuardDatabase {
            System.loadLibrary("sqlcipher")
            val dbKey = securityVault.getOrCreateDatabaseKey()
            // SupportOpenHelperFactory retains a reference to dbKey for lazy DB opening on first query.
            val factory = SupportOpenHelperFactory(dbKey)
            return Room.databaseBuilder(
                context,
                ScrollGuardDatabase::class.java,
                DB_NAME
            )
                .openHelperFactory(factory)
                .build()
        }

        @VisibleForTesting
        fun createInMemoryForTest(context: Context): ScrollGuardDatabase {
            return Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                ScrollGuardDatabase::class.java
            )
                .allowMainThreadQueries()
                .build()
        }
    }
}
