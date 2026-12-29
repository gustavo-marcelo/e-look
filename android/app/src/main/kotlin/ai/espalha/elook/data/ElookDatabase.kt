package ai.espalha.elook.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [DomainRuleEntity::class, DnsLogEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class ElookDatabase : RoomDatabase() {
    abstract fun domainRules(): DomainRuleDao
    abstract fun dnsLog(): DnsLogDao

    companion object {
        @Volatile
        private var instance: ElookDatabase? = null

        fun getInstance(context: Context): ElookDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ElookDatabase::class.java,
                    "elook.db",
                )
                    .build()
                    .also { instance = it }
            }
        }
    }
}
