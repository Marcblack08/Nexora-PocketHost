package com.nexora.pockethost

import android.content.Context
import org.json.JSONObject
import java.util.UUID

internal enum class MappingProtocol { UPNP, NAT_PMP }
internal enum class MappingState { PENDING, ACTIVE, UNCERTAIN, CLOSED }
internal data class MappingRecord(
    val project: String,
    val network: String,
    val gateway: String,
    val client: String,
    val protocol: MappingProtocol,
    val internalPort: Int,
    val requestedPort: Int,
    val externalPort: Int?,
    val leaseSeconds: Int,
    val createdAt: Long,
    val confirmedAt: Long?,
    val epoch: Long?,
    val token: String,
    val state: MappingState
) {
    val description get() = "PocketHost-$token"
}

/** Durable journal; an uncertain operation is never retried with another protocol automatically.
 * No router mutations are wired into the application in this phase. */
internal class MappingJournal private constructor(context: Context) {
    companion object {
        @Volatile private var instance: MappingJournal? = null
        fun instance(context: Context): MappingJournal = instance ?: synchronized(this) {
            instance ?: MappingJournal(context.applicationContext).also {
                it.reconcileAfterRestart()
                instance = it
            }
        }
    }
    private val prefs = context.applicationContext.getSharedPreferences("secure_mapping_v1", Context.MODE_PRIVATE)

    @Synchronized
    fun get(project: String): MappingRecord? {
        val raw = prefs.getString(project, null) ?: return null
        val o = JSONObject(raw)
        fun nullableInt(key: String) = if (o.isNull(key)) null else o.getInt(key)
        fun nullableLong(key: String) = if (o.isNull(key)) null else o.getLong(key)
        return MappingRecord(project, o.getString("network"), o.getString("gateway"), o.getString("client"),
            MappingProtocol.valueOf(o.getString("protocol")), o.getInt("internal"), o.getInt("requested"),
            nullableInt("external"), o.getInt("lease"), o.getLong("created"), nullableLong("confirmed"),
            nullableLong("epoch"), o.getString("token"), MappingState.valueOf(o.getString("state")))
    }

    private fun save(r: MappingRecord) {
        val o = JSONObject().put("network", r.network).put("gateway", r.gateway).put("client", r.client)
            .put("protocol", r.protocol.name).put("internal", r.internalPort).put("requested", r.requestedPort)
            .put("external", r.externalPort ?: JSONObject.NULL).put("lease", r.leaseSeconds)
            .put("created", r.createdAt).put("confirmed", r.confirmedAt ?: JSONObject.NULL)
            .put("epoch", r.epoch ?: JSONObject.NULL).put("token", r.token).put("state", r.state.name)
        check(prefs.edit().putString(r.project, o.toString()).commit()) { "Unable to persist mapping journal" }
    }

    @Synchronized
    fun begin(project: String, network: LanNetwork, protocol: MappingProtocol, internal: Int, external: Int): MappingRecord {
        require(project.isNotBlank() && internal in 1024..65535 && external in 1024..65535)
        require(get(project)?.state.let { it == null || it == MappingState.CLOSED }) { "Unresolved prior mapping" }
        val r = MappingRecord(project, network.identity, requireNotNull(network.gateway.hostAddress),
            requireNotNull(network.local.hostAddress), protocol, internal, external, null, 900,
            System.currentTimeMillis(), null, null, UUID.randomUUID().toString(), MappingState.PENDING)
        save(r)
        return r
    }

    @Synchronized
    fun confirm(record: MappingRecord, external: Int, lease: Int, epoch: Long?): MappingRecord {
        val current = requireNotNull(get(record.project))
        require(current == record && current.state == MappingState.PENDING)
        require(external in 1024..65535 && lease in 1..current.leaseSeconds)
        require(if (current.protocol == MappingProtocol.NAT_PMP) epoch != null && epoch in 0..0xffffffffL
            else epoch == null && external == current.requestedPort)
        val updated = current.copy(externalPort = external, leaseSeconds = lease,
            confirmedAt = System.currentTimeMillis(), epoch = epoch, state = MappingState.ACTIVE)
        save(updated)
        return updated
    }

    @Synchronized
    fun uncertain(record: MappingRecord) {
        val current = requireNotNull(get(record.project))
        require(current == record && current.state in listOf(MappingState.PENDING, MappingState.ACTIVE))
        save(current.copy(state = MappingState.UNCERTAIN))
    }

    @Synchronized
    fun all(): List<MappingRecord> = prefs.all.keys.map { requireNotNull(get(it)) }

    // On process restart or loss of network, do not assume the rule has expired or is still ours.
    @Synchronized
    fun reconcileAfterRestart() {
        all().filter { it.state == MappingState.PENDING || it.state == MappingState.ACTIVE }
            .forEach { uncertain(it) }
    }
}
