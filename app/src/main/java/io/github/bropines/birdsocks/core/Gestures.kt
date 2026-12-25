package io.github.bropines.birdsocks.core

import android.content.Context

/**
 * What a swipe on a device in the Peers list does. [id] is what is stored, so it never changes.
 */
enum class PeerSwipe(val id: String) {
    NONE("none"),
    COPY_IP("copy_ip"),
    COPY_NAME("copy_name"),
    COPY_AS("copy_as"),
    DETAILS("details");

    companion object {
        fun byId(id: String?) = entries.firstOrNull { it.id == id }
    }
}

/** What a swipe on the main screen's status card does. */
enum class StatusSwipe(val id: String) {
    NONE("none"),
    NEXT_ACCOUNT("next_account"),
    PREV_ACCOUNT("prev_account"),
    EXIT_NODE_TOGGLE("exit_node_toggle"),
    EXIT_NODE_PICKER("exit_node_picker"),
    RECONNECT("reconnect"),
    OPEN_PEERS("open_peers"),
    OPEN_LOGS("open_logs"),
    OPEN_SETTINGS("open_settings"),
    OPEN_NETWORKS("open_networks"),
    OPEN_DNS("open_dns"),
    OPEN_DIAGNOSTICS("open_diagnostics");

    companion object {
        fun byId(id: String?) = entries.firstOrNull { it.id == id }
    }
}

/** Long press on the main screen's status card. */
enum class StatusHold(val id: String) {
    NONE("none"),
    TUNNEL_MODE("tunnel_mode"),
    OPEN_SETTINGS("open_settings"),
    OPEN_ACCOUNTS("open_accounts");

    companion object {
        fun byId(id: String?) = entries.firstOrNull { it.id == id } ?: NONE
    }
}

/**
 * Settings → Appearance → Gestures: which gestures the app answers and how.
 *
 * A swipe has two directions, named as the finger moves in a left-to-right layout: "to end"
 * is a swipe towards the end of the line (rightwards), "to start" back towards its start. In a
 * right-to-left layout they follow the reading direction, as Compose's own swipe APIs do.
 * [NONE][PeerSwipe.NONE] in both directions leaves the row as it was, with no drag at all.
 */
object Gestures {
    const val KEY_PREDICTIVE_BACK = "gesture_predictive_back"
    const val KEY_PEER_TO_END = "gesture_peer_to_end"
    const val KEY_PEER_TO_START = "gesture_peer_to_start"
    const val KEY_STATUS_TO_END = "gesture_status_to_end"
    const val KEY_STATUS_TO_START = "gesture_status_to_start"
    const val KEY_STATUS_HOLD = "gesture_status_hold"

    val KEYS = listOf(
        KEY_PREDICTIVE_BACK,
        KEY_PEER_TO_END, KEY_PEER_TO_START,
        KEY_STATUS_TO_END, KEY_STATUS_TO_START, KEY_STATUS_HOLD,
    )

    /** The back gesture inside a screen previews where it leads. */
    fun predictiveBack(context: Context): Boolean =
        GlobalSettings.getBoolean(context, KEY_PREDICTIVE_BACK, true)

    fun setPredictiveBack(context: Context, on: Boolean) =
        GlobalSettings.setBoolean(context, KEY_PREDICTIVE_BACK, on)

    fun peerToEnd(context: Context): PeerSwipe =
        PeerSwipe.byId(GlobalSettings.getString(context, KEY_PEER_TO_END, "")) ?: PeerSwipe.DETAILS

    fun peerToStart(context: Context): PeerSwipe =
        PeerSwipe.byId(GlobalSettings.getString(context, KEY_PEER_TO_START, "")) ?: PeerSwipe.COPY_IP

    fun statusToEnd(context: Context): StatusSwipe =
        StatusSwipe.byId(GlobalSettings.getString(context, KEY_STATUS_TO_END, "")) ?: StatusSwipe.NEXT_ACCOUNT

    fun statusToStart(context: Context): StatusSwipe =
        StatusSwipe.byId(GlobalSettings.getString(context, KEY_STATUS_TO_START, "")) ?: StatusSwipe.OPEN_PEERS

    fun statusHold(context: Context): StatusHold =
        StatusHold.byId(GlobalSettings.getString(context, KEY_STATUS_HOLD, ""))

    fun set(context: Context, key: String, id: String) =
        GlobalSettings.setString(context, key, id)
}
