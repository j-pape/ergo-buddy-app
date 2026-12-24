package nl.ergobuddy.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.saveable.listSaver

/**
 * Text and choices that must survive turning the phone. Portrait and landscape build some pages differently (the shell with its rail, settings), so
 * a plain `remember` on such a page starts again after the turn. What is kept here lives above that split (see `AppContent`), by key, as text.
 * Keys are unique per input; a value is removed (see [Held.clear]) when the input is finished, so that it does not come back later.
 */
class HeldState {
    val values: SnapshotStateMap<String, String> = mutableStateMapOf()

    companion object {
        /** Also survives the app being recreated by the system (listSaver of the key and value pairs). */
        val Saver = listSaver<HeldState, String>(
            save = { held -> held.values.entries.flatMap { listOf(it.key, it.value) } },
            restore = { list -> HeldState().also { held -> list.chunked(2).forEach { held.values[it[0]] = it[1] } } },
        )
    }
}

val LocalHeldState = compositionLocalOf<HeldState?> { null }

/** One kept text: reads and writes the entry for its key; the entry is absent (and [initial] is shown) until something is typed. */
class Held internal constructor(private val map: SnapshotStateMap<String, String>, private val key: String, private val initial: String) : MutableState<String> {
    override var value: String
        get() = map[key] ?: initial
        set(v) { map[key] = v }

    override fun component1(): String = value
    override fun component2(): (String) -> Unit = { value = it }

    /** The input is finished (saved, cancelled): the next time it starts from [initial] again. */
    fun clear() { map.remove(key) }

    /** True when something is kept for this key. */
    val isKept: Boolean get() = map.containsKey(key)
}

/** Like `remember { mutableStateOf(initial) }`, but kept above the turn of the phone when [LocalHeldState] is provided (without it, it is just remembered). */
@Composable
fun rememberHeld(key: String, initial: String = ""): Held {
    val shared = LocalHeldState.current
    val map = shared?.values ?: remember { mutableStateMapOf<String, String>() }
    return remember(map, key, initial) { Held(map, key, initial) }
}

/** A kept choice that can be empty (null), as a delegate: `var editing by rememberHeldChoice("key", { it.name }, { name -> Edit.entries.firstOrNull { it.name == name } })`. */
class HeldChoice<T> internal constructor(private val held: Held, private val encode: (T) -> String, private val decode: (String) -> T?) {
    operator fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>): T? = if (held.isKept) decode(held.value) else null
    operator fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: T?) { if (value == null) held.clear() else held.value = encode(value) }
}

@Composable
fun <T> rememberHeldChoice(key: String, encode: (T) -> String, decode: (String) -> T?): HeldChoice<T> {
    val held = rememberHeld(key)
    return remember(held) { HeldChoice(held, encode, decode) }
}
