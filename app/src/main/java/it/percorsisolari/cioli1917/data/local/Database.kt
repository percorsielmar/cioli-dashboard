package it.percorsisolari.cioli1917.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase

@Entity(tableName = "cached_response")
data class CachedResponse(@PrimaryKey val key: String, val payload: String, val syncedAt: Long)

@Entity(tableName = "seen_anomaly")
data class SeenAnomaly(@PrimaryKey val id: String)

@Dao
interface CacheDao {
    @Query("SELECT * FROM cached_response WHERE `key` = :key")
    suspend fun get(key: String): CachedResponse?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(item: CachedResponse)

    @Query("DELETE FROM cached_response")
    suspend fun clear()
}

@Dao
interface SeenAnomalyDao {
    @Query("SELECT id FROM seen_anomaly")
    suspend fun ids(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(items: List<SeenAnomaly>)

    @Query("DELETE FROM seen_anomaly")
    suspend fun clear()
}

@Database(entities = [CachedResponse::class, SeenAnomaly::class], version = 1, exportSchema = false)
abstract class CioliDatabase : RoomDatabase() {
    abstract fun cache(): CacheDao
    abstract fun seenAnomalies(): SeenAnomalyDao
}
