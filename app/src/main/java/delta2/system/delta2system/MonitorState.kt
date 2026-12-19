package delta2.system.delta2system

enum class MonitorState { STARTING, LIVE, STOP }

fun monitorState(now: Long, started: Long, frame: Long, failed: Boolean): MonitorState = when {
    now - maxOf(started, frame) >= 15_000L -> MonitorState.STOP
    failed || frame == 0L || now - frame >= 5_000L -> MonitorState.STARTING
    else -> MonitorState.LIVE
}
