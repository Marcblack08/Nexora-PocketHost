package com.nexora.pockethost

/** Policy layer for future router transport. No live mapping or deletion is authorized yet. */
internal object SecurePortMappingManager {
    const val MAX_LEASE_SECONDS = 900
    const val PUBLIC_MAPPING_ENABLED = false

    fun ownsUpnp(record: MappingRecord, network: LanNetwork, external: Int, entry: IgdCodec.Entry): Boolean =
        record.protocol == MappingProtocol.UPNP &&
            record.state == MappingState.ACTIVE &&
            record.network == network.identity &&
            record.gateway == network.gateway.hostAddress &&
            record.client == network.local.hostAddress &&
            record.externalPort == external &&
            entry.client == record.client && entry.port == record.internalPort &&
            entry.description == record.description && entry.enabled &&
            entry.lease in 1L..record.leaseSeconds.toLong()

    // NAT-PMP does not expose an ownership token or read-only per-mapping lookup.
    // Only a continuously tracked same-process grant could be eligible for future cleanup;
    // after restart, ambiguous reply, expiry or network change require manual review.
    fun eligibleNatPmpCleanup(record: MappingRecord, network: LanNetwork,
                              elapsedSeconds: Long, currentEpoch: Long, sameProcessGrant: Boolean): Boolean =
        sameProcessGrant && record.state == MappingState.ACTIVE &&
            record.protocol == MappingProtocol.NAT_PMP && record.network == network.identity &&
            record.client == network.local.hostAddress && record.gateway == network.gateway.hostAddress &&
            record.externalPort != null && elapsedSeconds in 0L until record.leaseSeconds.toLong() &&
            record.epoch?.let { NatPmpCodec.epochConsistent(it, currentEpoch, elapsedSeconds) } == true
}
