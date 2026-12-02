package com.clocks.share

import android.content.Context
import android.content.Intent
import io.livekit.android.AudioOptions
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.audio.NoAudioHandler
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import io.livekit.android.room.track.screencapture.ScreenCaptureParams
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ShareState {
    /** No link yet. */
    data object Idle : ShareState

    /** A link was opened; waiting for the user to agree to share. */
    data class Ready(val link: JoinLink) : ShareState

    data object Connecting : ShareState

    data object Sharing : ShareState

    data class Ended(val message: String) : ShareState
}

/**
 * Process-wide screen share session, so it survives activity recreation while
 * LiveKit's foreground service keeps the capture running in the background.
 */
object ShareSession {
    /** Must match DESKTOP_IDENTITY in src-tauri/src/mobile_share.rs. */
    private const val DESKTOP_IDENTITY = "clocks-desktop"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow<ShareState>(ShareState.Idle)
    val state: StateFlow<ShareState> = mutableState.asStateFlow()

    private var room: Room? = null
    private var job: Job? = null

    private val isActive: Boolean
        get() = state.value is ShareState.Connecting || state.value is ShareState.Sharing

    /** Shows the consent screen for [link]. Returns false while already sharing. */
    fun offer(link: JoinLink): Boolean {
        if (isActive) return false
        mutableState.value = ShareState.Ready(link)
        return true
    }

    fun cancel() {
        if (state.value is ShareState.Ready) mutableState.value = ShareState.Idle
    }

    /** Starts sharing. [projectionData] is the result of the system consent dialog. */
    fun start(context: Context, link: JoinLink, projectionData: Intent) {
        if (isActive) return
        mutableState.value = ShareState.Connecting

        val room = LiveKit.create(
            appContext = context.applicationContext,
            // Video only: leave the phone's audio routing alone.
            overrides = LiveKitOverrides(audioOptions = AudioOptions(audioHandler = NoAudioHandler())),
        )
        this.room = room

        job = scope.launch {
            launch {
                room.events.collect { event ->
                    when (event) {
                        is RoomEvent.ParticipantDisconnected ->
                            if (event.participant.identity?.value == DESKTOP_IDENTITY) {
                                stop("The computer ended the session.")
                            }
                        is RoomEvent.Disconnected -> stop("Disconnected from the session.")
                        else -> Unit
                    }
                }
            }

            try {
                room.connect(link.serverUrl, link.token)

                // Don't share into a room the desktop has already left.
                val desktopPresent = room.remoteParticipants.values.any {
                    it.identity?.value == DESKTOP_IDENTITY
                }
                if (!desktopPresent) {
                    stop("This link is no longer active. Generate a new one in Clocks.")
                    return@launch
                }

                val started = withContext(Dispatchers.IO) {
                    room.localParticipant.setScreenShareEnabled(
                        true,
                        ScreenCaptureParams(
                            mediaProjectionPermissionResultData = projectionData,
                            // Called when the system stops the capture, e.g. from the status bar.
                            onStop = { scope.launch { stop("Screen sharing was stopped.") } },
                        ),
                    )
                }
                if (!started) {
                    stop("Could not start screen capture.")
                    return@launch
                }
                mutableState.value = ShareState.Sharing
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                stop(e.message ?: "Could not connect.")
            }
        }
    }

    /** Stops capture and leaves the room. Safe to call more than once. */
    fun stop(message: String = "You stopped sharing.") {
        val room = room ?: return
        this.room = null
        job?.cancel()
        job = null
        mutableState.value = ShareState.Ended(message)

        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    room.localParticipant.setScreenShareEnabled(false)
                }
            }
            room.release()
        }
    }
}
