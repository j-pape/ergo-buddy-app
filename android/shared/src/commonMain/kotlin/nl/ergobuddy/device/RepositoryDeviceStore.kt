package nl.ergobuddy.device

import nl.ergobuddy.core.ble.BleDeviceKind
import nl.ergobuddy.storage.DeviceEntity
import nl.ergobuddy.storage.DeviceRepository

/** The remembered devices in the database ([DeviceEntity]); `kind` holds the name of the [BleDeviceKind]. */
class RepositoryDeviceStore(private val repository: DeviceRepository) : DeviceStore {
    override suspend fun all(): List<KnownDevice> = repository.all().mapNotNull { it.toKnown() }

    override suspend fun save(device: KnownDevice) = repository.save(DeviceEntity(device.address, device.name, device.kind.name, device.lastSeenMs))

    override suspend fun forget(address: String) = repository.forget(address)
}

internal fun DeviceEntity.toKnown(): KnownDevice? =
    BleDeviceKind.entries.firstOrNull { it.name == kind }?.let { KnownDevice(address, name, it, lastSeen) }
