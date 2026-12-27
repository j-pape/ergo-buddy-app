package nl.ergobuddy.group

/** The workout of a group as it travels: a library workout by its id, or an own workout in the exchange format. */
sealed interface GroupWorkoutRef {
    data class Library(val id: String) : GroupWorkoutRef

    /** [json] is a document of contracts/workout.schema.json; [libraryId] is set when the server says it is one of the library. */
    data class Document(val json: String, val libraryId: String? = null) : GroupWorkoutRef

    /** A game instead of a workout: [type] with a [course] (race), a [level] (Bingo), a [route] (Schatduiken) or a [measure] (Afvalrace). */
    data class Game(val type: String, val course: String? = null, val level: String? = null, val route: String? = null, val measure: String? = null) : GroupWorkoutRef
}

/** A place in a group: what the relay needs, and who is who. */
data class GroupSeat(
    val groupId: String,
    val memberId: String,
    val starterId: String,
    /** Opens the connection to the relay. Not to be shown or logged. */
    val ticket: String,
    val relayUrl: String,
    val expiresAtMs: Long,
) {
    override fun toString() = "GroupSeat(memberId=$memberId)"
}

/** What a code leads to, before joining. [seconds] is the length as a group, without warm-up and cool-down. */
data class GroupInvitation(
    val starterName: String,
    val workout: GroupWorkoutRef,
    val workoutName: String,
    val seconds: Int,
    val plannedAtMs: Long?,
    val expiresAtMs: Long,
)

data class CreatedGroup(val seat: GroupSeat, val code: String, val joinUrl: String, val workout: GroupWorkoutRef)

data class JoinedGroup(val seat: GroupSeat, val workout: GroupWorkoutRef)

/** Why a request about a group did not work. */
enum class GroupProblem {
    /** Group workouts are not switched on at the server. */
    OFF,

    /** Unknown, expired or closed: the server does not tell them apart. */
    NOT_FOUND,

    /** The account is not (or no longer) linked. */
    NOT_LINKED,
    FORBIDDEN,

    /** The server does not accept the name or the workout. */
    INVALID,
    TOO_MANY,
    APP_TOO_OLD,

    /** No network, or the server cannot be reached. */
    OFFLINE,
    SERVER,
}

sealed interface GroupResult<out T> {
    data class Ok<T>(val value: T) : GroupResult<T>

    data class Failed(val problem: GroupProblem) : GroupResult<Nothing>
}

/**
 * The HTTP side of group workouts. Creating and closing use the device token of the linked app; looking up and joining
 * send only the code, the chosen name and, when coming back, the ticket: no account, no token and nothing that identifies the phone.
 */
interface GroupApi {
    suspend fun create(token: String, name: String, workout: GroupWorkoutRef, plannedAtMs: Long?): GroupResult<CreatedGroup>

    suspend fun close(token: String, groupId: String): GroupResult<Unit>

    /** The games the server has switched on for groups. */
    suspend fun games(): GroupResult<List<String>> = GroupResult.Ok(emptyList())

    suspend fun lookup(code: String): GroupResult<GroupInvitation>

    /** [ticket] of an earlier join of this group keeps the same place and gives a fresh ticket. */
    suspend fun join(code: String, name: String, ticket: String? = null): GroupResult<JoinedGroup>
}
