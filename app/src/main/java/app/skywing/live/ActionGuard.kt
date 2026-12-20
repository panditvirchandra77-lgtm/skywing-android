package app.skywing.live

/**
 * Enforces Skydive's two core safety & speed rules:
 * 1. Per-turn get_app_state precondition (no action before a fresh snapshot).
 * 2. Quiet-period input budgeting (prevents event spam and coalesces bursts).
 */
class ActionGuard(
    private val clickQuietPeriodMs: Long = 180L,
    private val keyboardQuietPeriodMs: Long = 80L,
    private val directInputFreeMsMax: Long = 1200L
) {
    private var hasFreshStateThisTurn: Boolean = false
    private var lastClickAtMs: Long = 0L
    private var lastKeyAtMs: Long = 0L
    private var burstStartAtMs: Long = 0L
    private var pausedByUser: Boolean = false

    fun onStateCaptured() {
        hasFreshStateThisTurn = true
    }

    fun onTurnEnded() {
        hasFreshStateThisTurn = false
        burstStartAtMs = 0L
    }

    fun pauseByUser() {
        pausedByUser = true
    }

    fun resume() {
        pausedByUser = false
    }

    fun isPaused(): Boolean = pausedByUser

    fun checkClickAllowed(requestedRev: Long, currentRev: Long): String? {
        if (pausedByUser) return "Paused by user touch. Wait for user instruction."
        if (!hasFreshStateThisTurn) return "Call get_app_state once before interacting."
        if (requestedRev != currentRev) return "Stale picture revision ($requestedRev != $currentRev). Refresh state before clicking."
        val now = System.currentTimeMillis()
        if (now - lastClickAtMs < clickQuietPeriodMs) return "Click quiet period active. Slow down."
        if (burstStartAtMs > 0 && now - burstStartAtMs > directInputFreeMsMax) {
            return "Direct input budget exceeded (${directInputFreeMsMax}ms). Capture fresh state."
        }
        if (burstStartAtMs == 0L) burstStartAtMs = now
        lastClickAtMs = now
        return null
    }

    fun checkTypeAllowed(): String? {
        if (pausedByUser) return "Paused by user touch."
        if (!hasFreshStateThisTurn) return "Call get_app_state once before typing."
        val now = System.currentTimeMillis()
        if (now - lastKeyAtMs < keyboardQuietPeriodMs) return "Keyboard quiet period active."
        lastKeyAtMs = now
        return null
    }
}
