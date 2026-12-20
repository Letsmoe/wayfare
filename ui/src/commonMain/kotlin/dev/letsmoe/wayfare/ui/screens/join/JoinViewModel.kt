package dev.letsmoe.wayfare.ui.screens.join

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.letsmoe.wayfare.session.InvalidInviteException
import dev.letsmoe.wayfare.session.Wayfare
import dev.letsmoe.wayfare.ui.platform.Platform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class JoinState(
    val text: String = "",
    val joining: Boolean = false,
    val error: String? = null,
)

/** Joining a game from pasted text or a scanned QR code. */
class JoinViewModel(
    private val wayfare: Wayfare,
    private val platform: Platform,
    initialInvite: String?,
) : ViewModel() {
    private val mutableState = MutableStateFlow(JoinState(text = initialInvite.orEmpty()))
    val state: StateFlow<JoinState> = mutableState

    fun setText(text: String) = mutableState.update { it.copy(text = text, error = null) }

    /** Asks the platform to scan a QR code, then joins with what it read. */
    fun scan(onJoined: (String) -> Unit) {
        viewModelScope.launch {
            val scanned = platform.scanQrCode() ?: return@launch
            mutableState.update { it.copy(text = scanned) }
            join(onJoined)
        }
    }

    fun join(onJoined: (String) -> Unit) {
        val text = extractInvite(mutableState.value.text)
        if (text.isEmpty() || mutableState.value.joining) return
        mutableState.update { it.copy(joining = true, error = null) }
        viewModelScope.launch {
            try {
                val id = wayfare.joinGame(text)
                mutableState.update { it.copy(joining = false) }
                onJoined(id)
            } catch (e: InvalidInviteException) {
                mutableState.update { it.copy(joining = false, error = e.message ?: "This is not a valid invite.") }
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                mutableState.update { it.copy(joining = false, error = "Could not join: ${e.message ?: "unknown error"}") }
            }
        }
    }
}
