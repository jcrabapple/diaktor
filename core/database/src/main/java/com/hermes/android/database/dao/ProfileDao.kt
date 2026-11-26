package com.hermes.android.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.security.DatabaseSecretGuard
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileDao {

    @Upsert
    suspend fun upsertProfileRaw(profile: ProfileEntity)

    @Upsert
    suspend fun upsertProfilesRaw(profiles: List<ProfileEntity>)

    @Transaction
    suspend fun upsertProfile(profile: ProfileEntity) {
        DatabaseSecretGuard.validateProfile(profile)
        upsertProfileRaw(profile)
    }

    @Transaction
    suspend fun upsertProfiles(profiles: List<ProfileEntity>) {
        profiles.forEach(DatabaseSecretGuard::validateProfile)
        upsertProfilesRaw(profiles)
    }

    @Query("SELECT * FROM profiles WHERE serverId = :serverId ORDER BY isDefault DESC, name ASC")
    fun observeProfiles(serverId: String): Flow<List<ProfileEntity>>

    @Query("SELECT * FROM profiles WHERE serverId = :serverId ORDER BY isDefault DESC, name ASC")
    suspend fun listProfiles(serverId: String): List<ProfileEntity>

    @Query("SELECT * FROM profiles WHERE serverId = :serverId AND name = :name LIMIT 1")
    suspend fun getProfile(serverId: String, name: String): ProfileEntity?

    @Query(
        """
        UPDATE profiles
        SET unreadCount = :unreadCount,
            openRequestCount = :openRequestCount,
            pendingRequestKindsJson = :pendingRequestKindsJson,
            updatedAt = :updatedAt
        WHERE serverId = :serverId AND name = :name
        """
    )
    suspend fun updateActivityCounters(
        serverId: String,
        name: String,
        unreadCount: Int,
        openRequestCount: Int,
        pendingRequestKindsJson: String,
        updatedAt: Long,
    ): Int

    @Query("DELETE FROM profiles WHERE serverId = :serverId AND name = :name")
    suspend fun deleteProfile(serverId: String, name: String)
}
