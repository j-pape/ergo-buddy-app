package nl.ergobuddy.account

import kotlinx.coroutines.CoroutineScope
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.sync.DeviceInfo

/**
 * The account of a real platform, made in one place so that a platform cannot leave something out: the address of the website, the version that goes
 * in the `X-App-Version` header (the same one as in [device]), whether schedules are switched on and how to turn a time into the UTC offset of that
 * moment (for the day a training was rowed, also across daylight saving). Every parameter is required. A test (`PlatformAccountTest`) fails when
 * Android or iOS builds an [AccountController] or [HttpSyncApi] any other way.
 */
fun createAccountController(
    data: AppData,
    baseUrl: String,
    device: DeviceInfo,
    schedulesEnabled: Boolean,
    clock: () -> Long,
    utcOffsetMinutes: (Long) -> Int,
    scope: CoroutineScope,
): AccountController = AccountController(data, syncApiFor(baseUrl, device), device, clock, scope, schedulesEnabled, utcOffsetMinutes)

/** The api of the website for this device: every `/sync` request carries the version of the app (not when the platform could not tell it). */
internal fun syncApiFor(baseUrl: String, device: DeviceInfo): HttpSyncApi = HttpSyncApi(baseUrl, appVersion = device.appVersion.takeIf { it.isNotBlank() })
