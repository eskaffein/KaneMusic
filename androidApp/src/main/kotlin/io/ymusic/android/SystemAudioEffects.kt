package io.ymusic.android

import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import io.ymusic.player.Player
import io.ymusic.settings.AppSettings
import io.ymusic.settings.SettingsStore
import io.ymusic.settings.flow
import java.util.concurrent.atomic.AtomicBoolean
import kmpcommon.log.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * [AppSettings.systemAudioEffects]: while on, the playing engine's audio session is announced to
 * equalizer apps (AudioEffect control-session open/close broadcasts) and the in-app effects are bypassed.
 */
class SystemAudioEffects(
    private val context: Context,
    private val player: Player,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val log: Logger,
) {
    private val started = AtomicBoolean(false)
    private var openSession = 0

    fun start() {
        if (!started.compareAndSet(false, true)) return
        val enabled = settings.flow(AppSettings.systemAudioEffects)
        val hasActiveItem = player.queue.map { it.currentItem != null }.distinctUntilChanged()
        scope.launch {
            var inAppFxEnabled: Boolean? = null
            try {
                combine(enabled, player.audioSessionId, hasActiveItem) { on, session, hasItem ->
                    on to (if (on && hasItem && session > 0) session else 0)
                }
                    .distinctUntilChanged()
                    .collect { (on, targetSession) ->
                        if (on) {
                            if (inAppFxEnabled != false) {
                                player.setInAppAudioFx(false)
                                inAppFxEnabled = false
                            }
                            if (openSession > 0 && openSession != targetSession) {
                                broadcast(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION, openSession)
                                openSession = 0
                            }
                            if (targetSession > 0 && openSession != targetSession) {
                                openSession = targetSession
                                broadcast(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION, targetSession)
                            }
                        } else {
                            if (openSession > 0) {
                                broadcast(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION, openSession)
                                openSession = 0
                            }
                            if (inAppFxEnabled != true) {
                                player.setInAppAudioFx(true)
                                inAppFxEnabled = true
                            }
                        }
                    }
            } finally {
                if (openSession > 0) {
                    broadcast(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION, openSession)
                    openSession = 0
                }
            }
        }
    }

    private fun broadcast(action: String, session: Int) {
        log.log(Logger.Level.INFO, "$action session=$session")
        context.sendBroadcast(
            Intent(action)
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, session)
                .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
                .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC),
        )
    }
}
