package nl.ergobuddy.ble

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.core.ble.BlePermissions
import nl.ergobuddy.erg.ErgConnState
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.ble_err_bt_off
import nl.ergobuddy.shared.resources.ble_err_location_off
import nl.ergobuddy.shared.resources.ble_err_no_ble
import nl.ergobuddy.shared.resources.ble_err_perm_29
import nl.ergobuddy.shared.resources.ble_err_perm_31
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/** Dutch text from the shared resources for non-composable code (shown in the debug screen). Called on the main thread; resources are tiny. */
internal fun str(res: StringResource, vararg args: Any): String = runBlocking { getString(res, *args) }

/** Checks of what Bluetooth needs before it can work: BLE hardware, permissions, adapter on, location on (API 29 and 30 only). */
object BlePrerequisites {
    fun missingPermissions(ctx: Context, sdk: Int = Build.VERSION.SDK_INT): List<String> =
        BlePermissions.required(sdk).filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }

    /** The reason Bluetooth cannot be used right now, as a connection state; null when everything is fine. */
    fun blocker(ctx: Context): ErgConnState? {
        if (!ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) return ErgConnState.Failed(str(Res.string.ble_err_no_ble))
        if (missingPermissions(ctx).isNotEmpty()) return ErgConnState.NoPermission
        val adapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        if (adapter == null || !adapter.isEnabled) return ErgConnState.BluetoothOff
        if (Build.VERSION.SDK_INT < 31) {
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            if (lm != null && !lm.isLocationEnabled) return ErgConnState.Failed(str(Res.string.ble_err_location_off))
        }
        return null
    }

    fun permissionMessage(): String = str(if (Build.VERSION.SDK_INT >= 31) Res.string.ble_err_perm_31 else Res.string.ble_err_perm_29)
    fun bluetoothOffMessage(): String = str(Res.string.ble_err_bt_off)
}
