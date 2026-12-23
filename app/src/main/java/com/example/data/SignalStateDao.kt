package com.example.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(tableName = "signal_meta")
data class SignalMetaEntity(
    @PrimaryKey val key: String,
    val value: ByteArray
)

@Entity(tableName = "signal_identities")
data class SignalIdentityEntity(
    @PrimaryKey val name: String,
    val identityKeyBytes: ByteArray,
    val userApproved: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "signal_sessions", primaryKeys = ["addressName", "deviceId"])
data class SignalSessionEntity(
    val addressName: String,
    val deviceId: Int,
    val recordBytes: ByteArray
)

@Entity(tableName = "signal_prekeys")
data class SignalPreKeyEntity(
    @PrimaryKey val id: Int,
    val recordBytes: ByteArray
)

@Entity(tableName = "signal_signed_prekeys")
data class SignalSignedPreKeyEntity(
    @PrimaryKey val id: Int,
    val recordBytes: ByteArray
)

@Entity(tableName = "signal_kyber_prekeys")
data class SignalKyberPreKeyEntity(
    @PrimaryKey val id: Int,
    val recordBytes: ByteArray,
    val used: Boolean = false
)

@Entity(tableName = "signal_replay_ids")
data class SignalReplayIdEntity(
    @PrimaryKey val replayId: String,
    val seenAt: Long = System.currentTimeMillis()
)

@Dao
interface SignalStateDao {
    @Query("SELECT value FROM signal_meta WHERE `key` = :key LIMIT 1")
    fun getMeta(key: String): ByteArray?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putMeta(entity: SignalMetaEntity)

    @Query("SELECT identityKeyBytes FROM signal_identities WHERE name = :name LIMIT 1")
    fun getIdentity(name: String): ByteArray?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putIdentity(entity: SignalIdentityEntity)

    @Query("SELECT recordBytes FROM signal_sessions WHERE addressName = :name AND deviceId = :deviceId LIMIT 1")
    fun getSession(name: String, deviceId: Int): ByteArray?

    @Query("SELECT deviceId FROM signal_sessions WHERE addressName = :name")
    fun getSessionDevices(name: String): List<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putSession(entity: SignalSessionEntity)

    @Query("DELETE FROM signal_sessions WHERE addressName = :name AND deviceId = :deviceId")
    fun deleteSession(name: String, deviceId: Int)

    @Query("DELETE FROM signal_sessions WHERE addressName = :name")
    fun deleteAllSessions(name: String)

    @Query("SELECT recordBytes FROM signal_prekeys WHERE id = :id LIMIT 1")
    fun getPreKey(id: Int): ByteArray?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putPreKey(entity: SignalPreKeyEntity)

    @Query("DELETE FROM signal_prekeys WHERE id = :id")
    fun removePreKey(id: Int)

    @Query("SELECT recordBytes FROM signal_signed_prekeys WHERE id = :id LIMIT 1")
    fun getSignedPreKey(id: Int): ByteArray?

    @Query("SELECT recordBytes FROM signal_signed_prekeys")
    fun getAllSignedPreKeys(): List<ByteArray>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putSignedPreKey(entity: SignalSignedPreKeyEntity)

    @Query("DELETE FROM signal_signed_prekeys WHERE id = :id")
    fun removeSignedPreKey(id: Int)

    @Query("SELECT recordBytes FROM signal_kyber_prekeys WHERE id = :id LIMIT 1")
    fun getKyberPreKey(id: Int): ByteArray?

    @Query("SELECT recordBytes FROM signal_kyber_prekeys")
    fun getAllKyberPreKeys(): List<ByteArray>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putKyberPreKey(entity: SignalKyberPreKeyEntity)

    @Query("UPDATE signal_kyber_prekeys SET used = 1 WHERE id = :id")
    fun markKyberPreKeyUsed(id: Int)

    @Query("SELECT EXISTS(SELECT 1 FROM signal_replay_ids WHERE replayId = :replayId)")
    fun isReplaySeen(replayId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun markReplaySeen(entity: SignalReplayIdEntity)

    @Query("DELETE FROM signal_meta")
    fun clearMeta()

    @Query("DELETE FROM signal_identities")
    fun clearIdentities()

    @Query("DELETE FROM signal_sessions")
    fun clearSessions()

    @Query("DELETE FROM signal_prekeys")
    fun clearPreKeys()

    @Query("DELETE FROM signal_signed_prekeys")
    fun clearSignedPreKeys()

    @Query("DELETE FROM signal_kyber_prekeys")
    fun clearKyberPreKeys()

    @Query("DELETE FROM signal_replay_ids")
    fun clearReplayIds()
}
