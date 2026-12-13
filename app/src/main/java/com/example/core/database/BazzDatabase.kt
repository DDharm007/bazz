package com.example.core.database

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedDeviceDao {
    @Query("SELECT * FROM saved_devices ORDER BY lastConnectedAt DESC")
    fun observeAll(): Flow<List<SavedDeviceEntity>>

    @Query("SELECT * FROM saved_devices WHERE address = :address LIMIT 1")
    suspend fun getByAddress(address: String): SavedDeviceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(device: SavedDeviceEntity)

    @Query("DELETE FROM saved_devices WHERE address = :address")
    suspend fun deleteByAddress(address: String)

    @Query("DELETE FROM saved_devices")
    suspend fun clearAll()
}

@Dao
interface ActivityLogDao {
    @Query("SELECT * FROM activity_logs ORDER BY timestamp DESC LIMIT 200")
    fun observeAll(): Flow<List<ActivityLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: ActivityLogEntity)

    @Query("DELETE FROM activity_logs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM activity_logs")
    suspend fun clearAll()
}

@Dao
interface EqPresetDao {
    @Query("SELECT * FROM custom_eq_presets ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<CustomEqPresetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(preset: CustomEqPresetEntity): Long

    @Query("UPDATE custom_eq_presets SET name = :newName, updatedAt = :updatedAt WHERE id = :id")
    suspend fun rename(id: Long, newName: String, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM custom_eq_presets WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface TouchConfigDao {
    @Query("SELECT * FROM touch_configs WHERE deviceAddress = :address LIMIT 1")
    fun observeForDevice(address: String): Flow<TouchConfigEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(config: TouchConfigEntity)
}

@Database(
    entities = [
        SavedDeviceEntity::class,
        ActivityLogEntity::class,
        CustomEqPresetEntity::class,
        TouchConfigEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class BazzDatabase : RoomDatabase() {
    abstract fun savedDeviceDao(): SavedDeviceDao
    abstract fun activityLogDao(): ActivityLogDao
    abstract fun eqPresetDao(): EqPresetDao
    abstract fun touchConfigDao(): TouchConfigDao

    companion object {
        @Volatile
        private var INSTANCE: BazzDatabase? = null

        fun getInstance(context: Context): BazzDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    BazzDatabase::class.java,
                    "bazz_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
