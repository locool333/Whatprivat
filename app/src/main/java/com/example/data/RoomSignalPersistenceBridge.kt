package com.example.data

import com.example.crypto.SignalPersistenceBridge

class RoomSignalPersistenceBridge(
    private val dao: SignalStateDao
) : SignalPersistenceBridge {
    override fun getMeta(key: String): ByteArray? = dao.getMeta(key)
    override fun putMeta(key: String, value: ByteArray) = dao.putMeta(SignalMetaEntity(key, value))
    override fun getIdentity(name: String): ByteArray? = dao.getIdentity(name)
    override fun putIdentity(name: String, value: ByteArray, userApproved: Boolean) =
        dao.putIdentity(SignalIdentityEntity(name, value, userApproved))
    override fun getSession(addressName: String, deviceId: Int): ByteArray? =
        dao.getSession(addressName, deviceId)
    override fun getSessionDevices(addressName: String): List<Int> =
        dao.getSessionDevices(addressName)
    override fun putSession(addressName: String, deviceId: Int, record: ByteArray) =
        dao.putSession(SignalSessionEntity(addressName, deviceId, record))
    override fun deleteSession(addressName: String, deviceId: Int) =
        dao.deleteSession(addressName, deviceId)
    override fun deleteAllSessions(addressName: String) =
        dao.deleteAllSessions(addressName)
    override fun getPreKey(id: Int): ByteArray? = dao.getPreKey(id)
    override fun putPreKey(id: Int, record: ByteArray) =
        dao.putPreKey(SignalPreKeyEntity(id, record))
    override fun removePreKey(id: Int) = dao.removePreKey(id)
    override fun getSignedPreKey(id: Int): ByteArray? = dao.getSignedPreKey(id)
    override fun getAllSignedPreKeys(): List<ByteArray> = dao.getAllSignedPreKeys()
    override fun putSignedPreKey(id: Int, record: ByteArray) =
        dao.putSignedPreKey(SignalSignedPreKeyEntity(id, record))
    override fun removeSignedPreKey(id: Int) = dao.removeSignedPreKey(id)
    override fun getKyberPreKey(id: Int): ByteArray? = dao.getKyberPreKey(id)
    override fun getAllKyberPreKeys(): List<ByteArray> = dao.getAllKyberPreKeys()
    override fun putKyberPreKey(id: Int, record: ByteArray) =
        dao.putKyberPreKey(SignalKyberPreKeyEntity(id, record))
    override fun markKyberPreKeyUsed(id: Int) = dao.markKyberPreKeyUsed(id)
    override fun isReplaySeen(replayId: String): Boolean = dao.isReplaySeen(replayId)
    override fun markReplaySeen(replayId: String) = dao.markReplaySeen(SignalReplayIdEntity(replayId))
    override fun clearAll() {
        dao.clearMeta()
        dao.clearIdentities()
        dao.clearSessions()
        dao.clearPreKeys()
        dao.clearSignedPreKeys()
        dao.clearKyberPreKeys()
        dao.clearReplayIds()
    }
}
