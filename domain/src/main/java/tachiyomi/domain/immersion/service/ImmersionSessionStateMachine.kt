package tachiyomi.domain.immersion.service

enum class ImmersionSessionState {
    NOT_STARTED,
    STARTING,
    ACTIVE,
    PAUSED,
    IDLE,
    BACKGROUND,
    FINALIZING,
    FINALIZED,
    FAILED,
    SUPPRESSED,
}

enum class SessionTransition {
    BEGIN_START,
    START,
    SUPPRESS,
    PAUSE,
    RESUME,
    IDLE_TIMEOUT,
    FOREGROUND_LOST,
    FOREGROUND_RESTORED,
    BEGIN_FINALIZE,
    FINALIZE,
    FAIL,
    RESET,
}

class IllegalSessionTransition(
    state: ImmersionSessionState,
    transition: SessionTransition,
) : IllegalStateException("Cannot apply $transition while session is $state")
