package com.fongmi.android.tv.ui.custom

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Rect
import android.util.AttributeSet
import android.widget.TextClock
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.isVisible
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.darkColorScheme
import com.fongmi.android.tv.R
import com.fongmi.android.tv.player.audio.AudioSpectrumSource
import com.fongmi.android.tv.setting.PlaybackClockMode
import com.fongmi.android.tv.setting.PlayerSetting
import com.fongmi.android.tv.ui.components.JetStreamControlScrim
import com.fongmi.android.tv.ui.components.JetStreamInfoScrim
import com.fongmi.android.tv.ui.components.MaterialSettingsButton
import com.fongmi.android.tv.ui.components.MaterialSettingsButtonStyle
import com.fongmi.android.tv.ui.components.tvContentFade
import com.fongmi.android.tv.ui.components.TvActionButton
import com.fongmi.android.tv.ui.components.TvFocusableSurface
import com.fongmi.android.tv.ui.components.tvTouchInput
import com.fongmi.android.tv.ui.theme.JetStreamAnimations
import com.fongmi.android.tv.ui.theme.JetStreamTheme
import com.github.catvod.utils.Prefers
import java.util.function.IntConsumer
import kotlin.math.roundToLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.tv.material3.Icon as TvIcon
import androidx.tv.material3.MaterialTheme as TvMaterialTheme

class JetStreamVodControlView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AbstractComposeView(context, attrs, defStyleAttr) {

    interface Listener {
        fun onPlayPause()
        fun onPrevious()
        fun onNext()
        fun onRepeat()
        fun onCommand(key: String)
        fun onCommandLongClick(key: String)
        fun onSeekTo(positionMs: Long)
        fun onShowControls()
    }

    private data class CommandState(
        val title: String,
        val label: String,
        val visible: Boolean,
        val selected: Boolean
    )

    private data class CommandGroupState(
        val key: String,
        @param:DrawableRes val icon: Int,
        @param:StringRes val labelRes: Int,
        val customLabel: String,
        val visible: Boolean,
        val commandKeys: List<String>
    )

    private data class PlayerEngineMenu(
        val engine: Int,
        val debugEnabled: Boolean,
        val selectEngine: IntConsumer,
        val openExternalPlayer: Runnable,
        val toggleDebug: Runnable
    )

    private val seekConfirmKeys = SeekConfirmKeySequence()

    // Called before Activity shortcuts, even if confirming a seek changes focus or hides us.
    fun consumeSeekConfirmKey(event: android.view.KeyEvent): Boolean =
        seekConfirmKeys.consume(event.keyCode, event.downTime, event.action == android.view.KeyEvent.ACTION_UP)

    private var listener: Listener? = null
    private var mediaPlayer by mutableStateOf<Player?>(null)
    private var mediaSpectrum by mutableStateOf<AudioSpectrumSource?>(null)
    private var spectrumVisible by mutableStateOf(PlayerSetting.isPlaybackSpectrum())
    private val spectrumPreferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == PlayerSetting.KEY_PLAYBACK_SPECTRUM) {
            spectrumVisible = PlayerSetting.isPlaybackSpectrum()
        }
    }
    private var mediaTitle by mutableStateOf("")
    private var secondaryText by mutableStateOf("")
    private var tertiaryText by mutableStateOf("")
    private var playing by mutableStateOf(false)
    private var livePlayback by mutableStateOf(false)
    private var timeshiftAvailable by mutableStateOf(false)
    private var repeating by mutableStateOf(false)
    private var previousVisible by mutableStateOf(true)
    private var nextVisible by mutableStateOf(true)
    private var repeatVisible by mutableStateOf(true)
    private var episodePickerVisible by mutableStateOf(false)
    private var preferredControl by mutableStateOf<String?>(null)
    private var danmakuToggleVisible by mutableStateOf(false)
    private var danmakuEnabled by mutableStateOf(false)
    private var controlPanelVisible by mutableStateOf(false)
    private var topInfoVisible by mutableStateOf(false)
    private var centerInfoVisible by mutableStateOf(false)
    private var showTopInfoSubtitle by mutableStateOf(false)
    private var infoSize by mutableStateOf("")
    private var playbackClock: TextClock? = null
    private var playbackClockMode by mutableStateOf(PlaybackClockMode.OFF)
    private val playbackClockVisible get() = playbackClockMode.shouldShow(controlPanelVisible)
    private var infoAction by mutableStateOf(ACTION_PLAY)
    private var infoPosition by mutableStateOf("")
    private var infoDuration by mutableStateOf("")
    private var activeGroup by mutableStateOf<String?>(null)
    private var playerEngineMenu by mutableStateOf<PlayerEngineMenu?>(null)
    private var controlFocused by mutableStateOf(false)
    private var settingsCloseFocus by mutableLongStateOf(0L)
    private var drawerFocusKey by mutableStateOf<String?>(null)
    private val commandGroups = mutableStateListOf(
        CommandGroupState(GROUP_PLAYLIST, R.drawable.msr_auto_awesome_motion, R.string.vod_control_group_playlist, "", true, PLAYLIST_COMMANDS),
        CommandGroupState(GROUP_CAPTIONS, R.drawable.msr_subtitles, R.string.vod_control_group_captions, "", true, CAPTION_COMMANDS),
        CommandGroupState(GROUP_SETTINGS, R.drawable.msr_settings, R.string.vod_control_group_settings, "", true, SETTINGS_COMMANDS)
    )
    private val commands = mutableStateMapOf<String, CommandState>()

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
    }

    @Composable
    override fun Content() {
        JetStreamControls()
    }

    override fun onAttachedToWindow() {
        spectrumVisible = PlayerSetting.isPlaybackSpectrum()
        Prefers.getPrefers().registerOnSharedPreferenceChangeListener(spectrumPreferenceListener)
        super.onAttachedToWindow()
    }

    override fun onDetachedFromWindow() {
        Prefers.getPrefers().unregisterOnSharedPreferenceChangeListener(spectrumPreferenceListener)
        super.onDetachedFromWindow()
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        controlFocused = gainFocus
    }

    fun setListener(listener: Listener?) {
        this.listener = listener
    }

    fun setPlayer(player: Player?) {
        mediaPlayer = player
    }

    /** MediaController forwards transport commands; the local engine owns PCM analysis. */
    fun setSpectrumSource(source: AudioSpectrumSource?) {
        if (mediaSpectrum !== source) mediaSpectrum?.setSpectrumEnabled(false)
        mediaSpectrum = source
    }

    fun setMediaTitle(title: CharSequence?, secondary: CharSequence?, tertiary: CharSequence?) {
        mediaTitle = title?.toString().orEmpty()
        secondaryText = secondary?.toString().orEmpty()
        tertiaryText = tertiary?.toString().orEmpty()
    }

    fun setLiveMode(live: Boolean) {
        livePlayback = live
    }

    fun setTimeshiftEnabled(enabled: Boolean) {
        timeshiftAvailable = enabled
    }

    fun setPlaybackState(isPlaying: Boolean, isRepeating: Boolean) {
        playing = isPlaying
        repeating = isRepeating
    }

    fun setTransportActions(previous: Boolean, next: Boolean, repeat: Boolean) {
        previousVisible = previous
        nextVisible = next
        repeatVisible = repeat
    }

    fun setDanmakuToggle(visible: Boolean, enabled: Boolean) {
        danmakuToggleVisible = visible
        danmakuEnabled = enabled
    }

    fun setTopActions(playlist: Boolean, captions: Boolean, settings: Boolean) {
        setCommandGroupVisibility(GROUP_PLAYLIST, playlist)
        setCommandGroupVisibility(GROUP_CAPTIONS, captions)
        setCommandGroupVisibility(GROUP_SETTINGS, settings)
    }

    fun setTopInfoSubtitleVisible(visible: Boolean) {
        showTopInfoSubtitle = visible
    }

    fun setControlsVisible(visible: Boolean) {
        controlPanelVisible = visible
        updatePlaybackClock()
        if (!visible) {
            preferredControl = null
            playerEngineMenu = null
        }
    }

    fun setEpisodeSelectionVisible(visible: Boolean) {
        episodePickerVisible = visible
    }

    fun restoreEpisodeSelectionFocus() {
        showGroup(null)
        preferredControl = if (episodePickerVisible) "episodes" else null
    }

    fun isSettingsDrawerOpen(): Boolean = activeGroup != null

    fun isControlsVisible(): Boolean {
        return controlPanelVisible
    }

    fun setPlaybackClock(clock: TextClock, mode: PlaybackClockMode) {
        playbackClock = clock
        playbackClockMode = mode
        updatePlaybackClock()
    }

    private fun updatePlaybackClock() {
        playbackClock?.isVisible = playbackClockVisible
    }

    fun setInfoState(
        topVisible: Boolean,
        centerVisible: Boolean,
        size: CharSequence?,
        action: String,
        position: CharSequence?,
        duration: CharSequence?
    ) {
        topInfoVisible = topVisible
        centerInfoVisible = centerVisible
        infoSize = size?.toString().orEmpty()
        infoAction = action
        infoPosition = position?.toString().orEmpty()
        infoDuration = duration?.toString().orEmpty()
    }

    fun isInfoVisible(): Boolean {
        return topInfoVisible || centerInfoVisible
    }

    /** The action the visible info layer stands for, so callers can tell the paused card from a seek hint. */
    fun currentInfoAction(): String {
        return infoAction
    }

    fun isCenterInfoVisible(): Boolean {
        return centerInfoVisible
    }

    fun setCommand(key: String, label: CharSequence?, visible: Boolean, selected: Boolean) {
        setCommand(key, null, label, visible, selected)
    }

    fun setCommand(key: String, title: CharSequence?, label: CharSequence?, visible: Boolean, selected: Boolean) {
        commands[key] = CommandState(title?.toString().orEmpty(), label?.toString().orEmpty(), visible, selected)
        validateActiveGroup()
    }

    fun setCommandGroup(key: String, @DrawableRes icon: Int, label: CharSequence?, visible: Boolean, vararg commandKeys: String) {
        val group = CommandGroupState(key, icon, 0, label?.toString().orEmpty(), visible, commandKeys.toList())
        val index = commandGroups.indexOfFirst { it.key == key }
        if (index >= 0) commandGroups[index] = group else commandGroups.add(group)
        if (activeGroup == key) validateActiveGroup()
    }

    @JvmOverloads
    fun showGroup(group: String?, focusKey: String? = null) {
        playerEngineMenu = null
        drawerFocusKey = focusKey
        activeGroup = group?.takeIf { hasVisibleCommands(it) }
    }

    fun showPlayerEngineMenu(
        engine: Int,
        debugEnabled: Boolean,
        selectEngine: IntConsumer,
        openExternalPlayer: Runnable,
        toggleDebug: Runnable
    ) {
        if (!hasVisibleCommands(GROUP_SETTINGS)) return
        activeGroup = GROUP_SETTINGS
        drawerFocusKey = null
        playerEngineMenu = PlayerEngineMenu(engine, debugEnabled, selectEngine, openExternalPlayer, toggleDebug)
        listener?.onShowControls()
    }

    fun updatePlayerEngine(engine: Int) {
        val menu = playerEngineMenu ?: return
        if (menu.engine != engine) playerEngineMenu = menu.copy(engine = engine)
    }

    fun dismissPlayerEngineMenu(): Boolean {
        if (playerEngineMenu == null) return false
        showGroup(GROUP_SETTINGS, PLAYER_COMMAND)
        listener?.onShowControls()
        return true
    }

    fun isPlayerEngineMenuOpen(): Boolean = playerEngineMenu != null

    fun groupForCommand(key: String): String? = commandGroups.firstOrNull { key in it.commandKeys }?.key

    private fun triggerCommand(key: String, longClick: Boolean) {
        if (!canTriggerCommand(key)) return
        if (longClick) listener?.onCommandLongClick(key) else listener?.onCommand(key)
    }

    private fun canTriggerCommand(key: String): Boolean {
        val group = activeGroup ?: return false
        val groupState = commandGroups.firstOrNull { it.key == group && it.visible && key in it.commandKeys } ?: return false
        val command = commands[key] ?: return false
        return groupState.commandKeys.contains(key) && command.visible && command.label.isNotEmpty()
    }

    @Composable
    private fun JetStreamControls() {
        val player = mediaPlayer
        var positionMs by remember(player) { mutableLongStateOf(normalize(player?.currentPosition)) }
        var durationMs by remember(player) { mutableLongStateOf(normalize(player?.duration)) }
        var polledPlaying by remember(player, playing) { mutableStateOf(playing) }

        // 仅在控制条或信息层可见时轮询，隐藏后停表避免常驻唤醒
        LaunchedEffect(player, controlPanelVisible, topInfoVisible, centerInfoVisible) {
            if (!controlPanelVisible && !isInfoVisible()) return@LaunchedEffect
            while (isActive) {
                positionMs = normalize(player?.currentPosition)
                durationMs = normalize(player?.duration)
                polledPlaying = player?.isPlaying ?: playing
                delay(300)
            }
        }

        JetStreamTheme {
            Box(Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible = controlPanelVisible,
                    enter = fadeIn(tween(JetStreamAnimations.DurationPanel)) + slideInVertically(
                        animationSpec = tween(JetStreamAnimations.DurationPanel),
                        initialOffsetY = { it / 5 }
                    ),
                    exit = fadeOut(tween(JetStreamAnimations.DurationExit)) + slideOutVertically(
                        animationSpec = tween(JetStreamAnimations.DurationExit),
                        targetOffsetY = { it / 6 }
                    )
                ) {
                    JetStreamControlScrim(modifier = Modifier.fillMaxSize()) {
                        InfoOverlay()
                        ControlPanel(polledPlaying, positionMs, durationMs)
                    }
                }
                AnimatedVisibility(
                    visible = !controlPanelVisible && isInfoVisible(),
                    enter = fadeIn(tween(JetStreamAnimations.DurationShort)) + scaleIn(
                        animationSpec = tween(JetStreamAnimations.DurationShort),
                        initialScale = 0.98f
                    ),
                    exit = fadeOut(tween(JetStreamAnimations.DurationExit)) + scaleOut(
                        animationSpec = tween(JetStreamAnimations.DurationExit),
                        targetScale = 0.98f
                    )
                ) {
                    JetStreamInfoScrim(modifier = Modifier.fillMaxSize()) {
                        InfoOverlay()
                    }
                }
                SettingsDrawer()
            }
        }
    }

    @Composable
    private fun BoxScope.ControlPanel(isPlaying: Boolean, positionMs: Long, durationMs: Long) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 48.dp)
                .padding(top = 8.dp, bottom = 36.dp)
        ) {
            MediaTitle(Modifier.fillMaxWidth(), isPlaying)
            Spacer(Modifier.height(16.dp))
            SeekerRow(
                isPlaying = isPlaying,
                positionMs = positionMs,
                durationMs = durationMs
            )
            Spacer(Modifier.height(8.dp))
            HeaderRow(isPlaying)
        }
    }

    @Composable
    private fun BoxScope.InfoOverlay() {
        if (topInfoVisible) TopInfo()
        if (centerInfoVisible) CenterInfo()
    }

    @Composable
    private fun BoxScope.TopInfo() {
        val colorScheme = MaterialTheme.colorScheme
        val subtitle = subtitleText()
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 48.dp, vertical = 28.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 32.dp)
            ) {
                Text(
                    text = mediaTitle,
                    color = colorScheme.onSurface,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (showTopInfoSubtitle && subtitle.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = subtitle,
                        color = colorScheme.onSurfaceVariant,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (infoSize.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = infoSize,
                        color = colorScheme.onSurfaceVariant,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (playbackClockVisible) {
                Spacer(Modifier.width(88.dp))
            }
        }
    }

    @Composable
    private fun BoxScope.CenterInfo() {
        val colorScheme = MaterialTheme.colorScheme
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .clip(RoundedCornerShape(16.dp))
                .background(colorScheme.surface.copy(alpha = 0.88f))
                .padding(horizontal = 32.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(id = centerInfoIcon()),
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                    tint = colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = infoPosition,
                    color = colorScheme.onSurface,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
                Text(
                    text = " / ",
                    color = colorScheme.onSurfaceVariant.copy(alpha = 0.70f),
                    fontSize = 18.sp,
                    maxLines = 1
                )
                Text(
                    text = infoDuration,
                    color = colorScheme.onSurfaceVariant,
                    fontSize = 18.sp,
                    maxLines = 1
                )
            }
        }
    }

    @DrawableRes
    private fun centerInfoIcon(): Int {
        return when (infoAction) {
            ACTION_FORWARD -> R.drawable.msr_fast_forward
            ACTION_REWIND -> R.drawable.msr_fast_rewind
            else -> R.drawable.msr_play_arrow
        }
    }

    @Composable
    private fun HeaderRow(isPlaying: Boolean) {
        val episodeFocusRequester = remember { FocusRequester() }
        LaunchedEffect(controlPanelVisible, controlFocused, preferredControl, episodePickerVisible) {
            if (controlPanelVisible && controlFocused && preferredControl == "episodes" && episodePickerVisible) {
                runCatching { episodeFocusRequester.requestFocus() }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (previousVisible) {
                    ControlIcon(R.drawable.msr_skip_previous, isPlaying, true, false, stringResource(R.string.play_prev)) {
                        listener?.onPrevious()
                    }
                }
                if (nextVisible) {
                    ControlIcon(R.drawable.msr_skip_next, isPlaying, true, false, stringResource(R.string.play_next)) {
                        listener?.onNext()
                    }
                }
                if (repeatVisible) {
                    ControlIcon(
                        icon = if (repeating) R.drawable.msr_repeat_one else R.drawable.msr_repeat,
                        isPlaying = isPlaying,
                        enabled = true,
                        selected = repeating,
                        contentDescription = stringResource(R.string.play_repeat)
                    ) {
                        listener?.onRepeat()
                    }
                }
                commands["speed"]?.takeIf { it.visible && it.label.isNotBlank() }?.let { speed ->
                    val speedLabel = "${speed.label}×"
                    ControlIcon(
                        icon = R.drawable.msr_speed,
                        isPlaying = isPlaying,
                        enabled = true,
                        selected = false,
                        contentDescription = "${stringResource(R.string.playback_command_speed)} $speedLabel",
                        showLabel = true,
                        label = speedLabel
                    ) { listener?.onCommand("speed") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (episodePickerVisible) {
                    ControlIcon(
                        R.drawable.msr_auto_awesome_motion, isPlaying, true, false,
                        stringResource(R.string.vod_control_episodes), episodeFocusRequester, showLabel = true
                    ) { listener?.onCommand("episodes") }
                }
                if (danmakuToggleVisible) {
                    ControlIcon(
                        icon = if (danmakuEnabled) R.drawable.ic_control_danmaku_on else R.drawable.ic_control_danmaku_off,
                        isPlaying = isPlaying,
                        enabled = true,
                        selected = danmakuEnabled,
                        contentDescription = stringResource(if (danmakuEnabled) R.string.danmaku_on else R.string.danmaku_off),
                        showLabel = true
                    ) {
                        listener?.onCommand("danmaku_toggle")
                    }
                }
                commandGroups.filter { hasVisibleCommands(it.key) }.forEach { group ->
                    ControlIcon(group.icon, isPlaying, true, activeGroup == group.key, groupLabel(group), showLabel = true) {
                        toggleGroup(group.key)
                    }
                }
            }
        }
    }

    @Composable
    private fun MediaTitle(modifier: Modifier, isPlaying: Boolean) {
        val colorScheme = MaterialTheme.colorScheme
        val subtitle = subtitleText()
        Column(modifier = modifier.padding(end = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val spectrum = mediaSpectrum ?: (mediaPlayer as? AudioSpectrumSource)
                // Removing the native View also stops its source and frame callbacks.
                if (spectrumVisible && spectrum != null) {
                    AndroidView(
                        factory = { PlaybackSpectrumView(it) },
                        modifier = Modifier.size(width = 28.dp, height = 24.dp),
                        update = { it.bind(spectrum, controlPanelVisible && isPlaying,
                            colorScheme.onSurface.copy(alpha = 0.85f).toArgb()) }
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = mediaTitle,
                    color = colorScheme.onSurface,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    color = colorScheme.onSurfaceVariant,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    @Composable
    private fun SeekerRow(isPlaying: Boolean, positionMs: Long, durationMs: Long) {
        val playFocusRequester = remember { FocusRequester() }
        var seekActive by remember { mutableStateOf(false) }
        var seekFraction by remember { mutableStateOf(0f) }
        LaunchedEffect(controlPanelVisible, controlFocused, activeGroup) {
            if (controlPanelVisible && controlFocused && activeGroup == null && preferredControl != "episodes") runCatching { playFocusRequester.requestFocus() }
        }
        LaunchedEffect(settingsCloseFocus) {
            if (settingsCloseFocus > 0L) runCatching { playFocusRequester.requestFocus() }
        }
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ControlIcon(
                    icon = if (isPlaying) R.drawable.msr_pause else R.drawable.msr_play_arrow,
                    isPlaying = isPlaying,
                    enabled = true,
                    selected = false,
                    contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                    focusRequester = playFocusRequester
                ) { listener?.onPlayPause() }
                Spacer(Modifier.width(12.dp))
                if (livePlayback && durationMs <= 0) {
                    Text(
                        text = stringResource(R.string.playback_live_now),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(5.dp))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                    Spacer(Modifier.weight(1f))
                } else {
                    ControllerText(formatTime(if (seekActive) (durationMs * seekFraction).roundToLong() else positionMs))
                    ControllerIndicator(
                        progress = progress(positionMs, durationMs),
                        durationMs = durationMs,
                        selected = seekActive,
                        seekProgress = seekFraction,
                        onSelectedChange = { seekActive = it },
                        onSeekProgressChange = { seekFraction = it },
                        modifier = Modifier.weight(1f)
                    )
                    ControllerText(formatTime(durationMs))
                }
                if (timeshiftAvailable) {
                    Spacer(Modifier.width(10.dp))
                    ControlIcon(
                        icon = R.drawable.msr_live_tv,
                        isPlaying = isPlaying,
                        enabled = true,
                        selected = durationMs > 0 && durationMs - positionMs <= 2000,
                        showLabel = true,
                        contentDescription = stringResource(R.string.timeshift_return_live)
                    ) { listener?.onCommand("timeshift_live") }
                }
            }
            // Hidden seek guidance must not reserve an empty row between controls.
            // Let visible text measure its full line height (including translations).
            if (seekActive) {
                Text(
                    text = stringResource(R.string.playback_seek_hint),
                    modifier = Modifier.padding(start = 56.dp, top = 4.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.sp,
                        lineHeight = 20.sp,
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    )
                )
            }
        }
    }

    @Composable
    private fun BoxScope.SettingsDrawer() {
        val group = activeGroup
        val groupState = commandGroups.firstOrNull { it.key == group && it.visible }
        val engineMenu = playerEngineMenu
        val enginePage = engineMenu != null
        val groupCommands = groupState?.commandKeys?.mapNotNull { key ->
            commands[key]?.takeIf { it.visible && it.label.isNotEmpty() }?.let { key to it }
        }.orEmpty()
        val visibleCommands = if (engineMenu != null) listOf(
            ENGINE_EXO_COMMAND to CommandState("", stringResource(R.string.play_exo), true, engineMenu.engine == PlayerSetting.ENGINE_EXO),
            ENGINE_MPV_COMMAND to CommandState("", stringResource(R.string.play_mpv), true, engineMenu.engine == PlayerSetting.ENGINE_MPV),
            EXTERNAL_PLAYER_COMMAND to CommandState("", stringResource(R.string.playback_external_player), true, false)
        ) else groupCommands
        val open = group != null && groupCommands.isNotEmpty()
        var focusedIndex by remember(group, enginePage) { mutableStateOf(0) }
        var debugFocused by remember(enginePage) { mutableStateOf(false) }
        // Keep the last content for the exit transition. Clearing activeGroup used to
        // remove the title/actions immediately and slide out an empty drawer.
        var lastGroupState by remember { mutableStateOf(groupState) }
        var lastCommands by remember { mutableStateOf(visibleCommands) }
        var lastEnginePage by remember { mutableStateOf(enginePage) }
        SideEffect {
            if (open) {
                lastGroupState = groupState
                lastCommands = visibleCommands
                lastEnginePage = enginePage
            }
        }
        val displayedGroup = if (open) groupState else lastGroupState
        val displayedCommands = if (open) visibleCommands else lastCommands
        val displayedEnginePage = if (open) enginePage else lastEnginePage

        AnimatedVisibility(
            visible = open,
            enter = fadeIn(tween(JetStreamAnimations.DurationPanel)) + slideInHorizontally(
                animationSpec = tween(JetStreamAnimations.DurationPanel),
                initialOffsetX = { it / 4 }
            ),
            exit = fadeOut(tween(JetStreamAnimations.DurationExit)) + slideOutHorizontally(
                animationSpec = tween(JetStreamAnimations.DurationExit),
                targetOffsetX = { it / 5 }
            ),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            val colorScheme = MaterialTheme.colorScheme
            val keys = displayedCommands.map { it.first }
            val requesters = remember(keys) { List(keys.size) { FocusRequester() } }
            val debugRequester = remember { FocusRequester() }
            val groupListState = rememberLazyListState()
            val engineListState = rememberLazyListState()
            val listState = if (displayedEnginePage) engineListState else groupListState
            LaunchedEffect(group, keys, open) {
                if (open && keys.isNotEmpty()) {
                    val requested = keys.indexOf(drawerFocusKey)
                    val selected = visibleCommands.indexOfFirst { it.second.selected }
                    focusedIndex = when {
                        requested >= 0 -> requested
                        selected >= 0 -> selected
                        else -> 0
                    }
                    drawerFocusKey = null
                    if (listState.layoutInfo.visibleItemsInfo.any { it.key == keys[focusedIndex] }) {
                        listState.scrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
                    } else {
                        listState.scrollToItem(focusedIndex)
                    }
                    requesters[focusedIndex].requestFocus()
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(368.dp)
                    .padding(vertical = 48.dp, horizontal = 24.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(colorScheme.surface.copy(alpha = 0.96f))
                    .onPreviewKeyEvent { event ->
                        if (!open) return@onPreviewKeyEvent false
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionLeft -> {
                                if (event.nativeKeyEvent.repeatCount == 0 && !dismissPlayerEngineMenu()) closeSettingsDrawer()
                                true
                            }
                            Key.Back -> {
                                if (enginePage) return@onPreviewKeyEvent false
                                closeSettingsDrawer()
                                true
                            }
                            Key.DirectionUp -> debugFocused || (!enginePage && focusedIndex == 0)
                            Key.DirectionDown -> !debugFocused && focusedIndex == visibleCommands.lastIndex
                            Key.DirectionRight -> true
                            else -> false
                        }
                    }
                    .padding(vertical = 18.dp)
            ) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                    Text(
                        text = if (displayedEnginePage) stringResource(R.string.player_engine)
                            else displayedGroup?.let { groupLabel(it, panelTitle = true) }.orEmpty(),
                        color = colorScheme.onSurface,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.CenterStart)
                            .padding(end = if (displayedEnginePage) 48.dp else 0.dp, top = 6.dp, bottom = 6.dp)
                    )
                    if (displayedEnginePage) PlayerEngineDebugButton(
                        enabled = open,
                        selected = engineMenu?.debugEnabled == true,
                        modifier = Modifier.align(Alignment.CenterEnd).focusRequester(debugRequester)
                            .onFocusChanged { debugFocused = it.isFocused }
                            .focusProperties { down = requesters.first() },
                        onClick = {
                            playerEngineMenu?.let {
                                dismissPlayerEngineMenu()
                                it.toggleDebug.run()
                            }
                        }
                    )
                }
                Spacer(Modifier.height(6.dp))
                LazyColumn(
                    state = listState,
                    modifier = Modifier.tvContentFade(if (displayedEnginePage) PLAYER_COMMAND else displayedGroup?.key),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(displayedCommands, key = { _, item -> item.first }) { index, item ->
                        val isSyncplaySwitch = item.first == "syncplay_toggle"
                        MaterialSettingsButton(
                            enabled = open,
                            onClick = {
                                if (displayedEnginePage) selectPlayerEngineCommand(item.first)
                                else triggerCommand(item.first, false)
                            },
                            onLongClick = if (displayedEnginePage) null else { { triggerCommand(item.first, true) } },
                            selected = item.second.selected,
                            selectionRow = displayedEnginePage,
                            style = MaterialSettingsButtonStyle.Tonal,
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp).focusRequester(requesters[index])
                                .onFocusChanged { if (it.isFocused) focusedIndex = index }
                                .then(if (displayedEnginePage && index == 0) Modifier.focusProperties { up = debugRequester } else Modifier)
                                .then(if (isSyncplaySwitch) Modifier.semantics {
                                    role = Role.Switch
                                    toggleableState = if (item.second.selected) ToggleableState.On else ToggleableState.Off
                                } else Modifier)
                        ) {
                            val title = commandTitle(item.first, item.second)
                            val value = item.second.label.trim()
                            val placeholder = when (item.first) {
                                "opening" -> stringResource(R.string.play_op)
                                "ending" -> stringResource(R.string.play_ed)
                                else -> ""
                            }
                            val showValue = title.isNotEmpty() && value != title && value != placeholder
                            Column(
                                modifier = if (isSyncplaySwitch || displayedEnginePage) Modifier.weight(1f) else Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = title.ifEmpty { value },
                                    fontSize = 15.sp,
                                    lineHeight = 20.sp,
                                    fontWeight = if (item.second.selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = if (showValue) 1 else 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (showValue) Text(
                                    text = value,
                                    color = LocalContentColor.current.copy(alpha = 0.8f),
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isSyncplaySwitch) {
                                // The existing TV button owns remote input: one row, one focus target.
                                Switch(
                                    checked = item.second.selected,
                                    onCheckedChange = null,
                                    enabled = open,
                                    modifier = Modifier.padding(start = 12.dp).clearAndSetSemantics { }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun PlayerEngineDebugButton(enabled: Boolean, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
        TvFocusableSurface(
            onClick = onClick,
            modifier = modifier.size(40.dp),
            enabled = enabled,
            selected = selected,
            shape = CircleShape,
            containerColor = Color.Transparent
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_action_debug),
                contentDescription = stringResource(R.string.player_debug),
                modifier = Modifier.align(Alignment.Center).size(20.dp)
            )
        }
    }

    private fun selectPlayerEngineCommand(command: String) {
        val menu = playerEngineMenu ?: return
        dismissPlayerEngineMenu()
        when (command) {
            ENGINE_EXO_COMMAND -> menu.selectEngine.accept(PlayerSetting.ENGINE_EXO)
            ENGINE_MPV_COMMAND -> menu.selectEngine.accept(PlayerSetting.ENGINE_MPV)
            EXTERNAL_PLAYER_COMMAND -> menu.openExternalPlayer.run()
        }
    }

    @Composable
    private fun commandTitle(key: String, command: CommandState): String {
        if (command.title.isNotBlank()) return command.title.trim()
        val titleRes = when (key) {
            "speed" -> R.string.playback_command_speed
            "scale" -> R.string.playback_command_scale
            PLAYER_COMMAND -> R.string.playback_command_player
            "decode" -> R.string.playback_command_decode
            "opening" -> R.string.playback_command_opening
            "ending" -> R.string.playback_command_ending
            "edition" -> R.string.play_edition
            "chapter" -> R.string.play_chapter
            "syncplay" -> R.string.syncplay_connection_settings
            "syncplay_toggle" -> R.string.setting_syncplay
            "text" -> R.string.play_track_text
            "audio" -> R.string.play_track_audio
            "video" -> R.string.play_track_video
            "parse" -> R.string.parse
            else -> return ""
        }
        return stringResource(titleRes)
    }

    private fun closeSettingsDrawer() {
        showGroup(null)
        settingsCloseFocus++
        listener?.onShowControls()
    }

    @Composable
    private fun groupLabel(group: CommandGroupState, panelTitle: Boolean = false): String {
        if (panelTitle && group.labelRes == R.string.vod_control_group_captions) {
            return stringResource(R.string.vod_control_group_captions_title)
        }
        return if (group.labelRes != 0) stringResource(group.labelRes) else group.customLabel
    }

    @Composable
    private fun ControlIcon(
        @DrawableRes icon: Int,
        isPlaying: Boolean,
        enabled: Boolean,
        selected: Boolean,
        contentDescription: String,
        focusRequester: FocusRequester? = null,
        showLabel: Boolean = false,
        label: String = contentDescription,
        onClick: () -> Unit
    ) {
        val interactionSource = remember { MutableInteractionSource() }
        val focused by interactionSource.collectIsFocusedAsState()
        val focusModifier = focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier
        if (showLabel) {
            TvActionButton(
                onClick = { listener?.onShowControls(); onClick() },
                enabled = enabled,
                selected = selected,
                interactionSource = interactionSource,
                modifier = focusModifier.height(40.dp)
                    .then(if (label != contentDescription) Modifier.semantics {
                        this.contentDescription = contentDescription
                    } else Modifier),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(
                    painter = painterResource(id = icon),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            val colors = MaterialTheme.colorScheme
            TvMaterialTheme(
                colorScheme = darkColorScheme(
                    onSurface = colors.onSurface,
                    surfaceVariant = if (selected) colors.secondaryContainer else colors.surfaceVariant,
                    inverseOnSurface = colors.inverseOnSurface
                )
            ) {
                // IconButton centers its icon in the complete circular surface. A text
                // Button's minimum row size and padding offset it inside a fixed square.
                IconButton(
                    onClick = { listener?.onShowControls(); onClick() },
                    modifier = focusModifier.size(44.dp)
                        .tvTouchInput(enabled, { listener?.onShowControls(); onClick() }, interactionSource = interactionSource)
                        .semantics { this.selected = selected },
                    enabled = enabled,
                    scale = IconButtonDefaults.scale(focusedScale = JetStreamAnimations.FocusScaleMedium),
                    interactionSource = interactionSource
                ) {
                    TvIcon(
                        painter = painterResource(id = icon),
                        contentDescription = contentDescription,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
        LaunchedEffect(focused, isPlaying) {
            if (focused && isPlaying) listener?.onShowControls()
        }
    }

    @Composable
    private fun ControllerText(text: String, color: Color? = null) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp),
            color = color ?: MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            maxLines = 1
        )
    }

    @Composable
    private fun ControllerIndicator(
        progress: Float,
        durationMs: Long,
        selected: Boolean,
        seekProgress: Float,
        onSelectedChange: (Boolean) -> Unit,
        onSeekProgressChange: (Float) -> Unit,
        modifier: Modifier
    ) {
        val interactionSource = remember { MutableInteractionSource() }
        val focused by interactionSource.collectIsFocusedAsState()
        val touchFocusRequester = remember { FocusRequester() }
        val currentProgress by rememberUpdatedState(progress)
        val height by animateDpAsState(if (focused) 8.dp else 4.dp, animationSpec = tween(JetStreamAnimations.DurationFocus), label = "indicatorHeight")
        val colorScheme = MaterialTheme.colorScheme
        val progressColor = if (selected) colorScheme.primary else colorScheme.onSurface.copy(alpha = 0.92f)
        val trackColor = colorScheme.outlineVariant.copy(alpha = 0.72f)
        val displayProgress = if (selected) seekProgress else progress

        LaunchedEffect(progress, selected) {
            if (!selected) onSeekProgressChange(progress)
        }
        LaunchedEffect(selected) {
            if (selected) listener?.onShowControls()
        }
        // 焦点移开时丢弃未确认的拖动值，避免进度条冻结在待定位置
        LaunchedEffect(focused) {
            if (!focused && selected) {
                onSelectedChange(false)
                onSeekProgressChange(progress)
            }
        }

        Canvas(
            modifier = modifier
                .height(32.dp)
                .padding(horizontal = 4.dp)
                .focusRequester(touchFocusRequester)
                .pointerInput(durationMs) {
                    if (durationMs <= 0L) return@pointerInput
                    detectTapGestures(onTap = { offset ->
                        touchFocusRequester.requestFocus()
                        val fraction = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        onSeekProgressChange(fraction)
                        onSelectedChange(false)
                        listener?.onSeekTo((durationMs * fraction).roundToLong())
                        listener?.onShowControls()
                    })
                }
                .pointerInput(durationMs) {
                    if (durationMs <= 0L) return@pointerInput
                    var fraction = currentProgress
                    detectDragGestures(
                        onDragStart = { offset ->
                            touchFocusRequester.requestFocus()
                            fraction = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            onSeekProgressChange(fraction)
                            onSelectedChange(true)
                            listener?.onShowControls()
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            fraction = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            onSeekProgressChange(fraction)
                            listener?.onShowControls()
                        },
                        onDragEnd = {
                            onSelectedChange(false)
                            listener?.onSeekTo((durationMs * fraction).roundToLong())
                            listener?.onShowControls()
                        },
                        onDragCancel = {
                            onSelectedChange(false)
                            onSeekProgressChange(currentProgress)
                        }
                    )
                }
                .onPreviewKeyEvent { event ->
                    if (consumeSeekConfirmKey(event.nativeKeyEvent)) return@onPreviewKeyEvent true
                    if (event.type != KeyEventType.KeyDown || durationMs <= 0) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                            seekConfirmKeys.claim(event.nativeKeyEvent.keyCode, event.nativeKeyEvent.downTime)
                            if (event.nativeKeyEvent.repeatCount != 0) return@onPreviewKeyEvent true
                            if (selected) listener?.onSeekTo((durationMs * seekProgress).roundToLong())
                            else onSeekProgressChange(progress)
                            onSelectedChange(!selected)
                            listener?.onShowControls()
                            true
                        }

                        Key.DirectionLeft -> {
                            onSelectedChange(true)
                            onSeekProgressChange((seekProgress - seekStepFraction(event, durationMs)).coerceAtLeast(0f))
                            listener?.onShowControls()
                            true
                        }

                        Key.DirectionRight -> {
                            onSelectedChange(true)
                            onSeekProgressChange((seekProgress + seekStepFraction(event, durationMs)).coerceAtMost(1f))
                            listener?.onShowControls()
                            true
                        }

                        Key.Back -> {
                            // 拖动中按返回：只取消待定 seek，不关闭控制条
                            if (selected) {
                                onSelectedChange(false)
                                onSeekProgressChange(progress)
                                true
                            } else {
                                false
                            }
                        }

                        else -> false
                    }
                }
                .focusable(interactionSource = interactionSource)
        ) {
            val y = size.height / 2f
            drawLine(
                color = trackColor,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = height.roundToPx().toFloat(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = progressColor,
                start = Offset(0f, y),
                end = Offset(size.width * displayProgress.coerceIn(0f, 1f), y),
                strokeWidth = height.roundToPx().toFloat(),
                cap = StrokeCap.Round
            )
        }
    }

    private fun toggleGroup(group: String) {
        showGroup(group.takeUnless { it == activeGroup })
        listener?.onShowControls()
    }

    /**
     * 进度条步进：单击跳转 10 秒，按住连发后跳转 30 秒。
     */
    private fun seekStepFraction(event: androidx.compose.ui.input.key.KeyEvent, durationMs: Long): Float {
        if (durationMs <= 0) return 0f
        val stepMs = if (event.nativeKeyEvent.repeatCount < 5) 10_000L else 30_000L
        return stepMs.toFloat() / durationMs.toFloat()
    }

    private fun setCommandGroupVisibility(key: String, visible: Boolean) {
        val index = commandGroups.indexOfFirst { it.key == key }
        if (index < 0) return
        val group = commandGroups[index]
        commandGroups[index] = group.copy(visible = visible)
        if (activeGroup == key) validateActiveGroup()
    }

    private fun validateActiveGroup() {
        val group = activeGroup ?: return
        if (hasVisibleCommands(group)) return
        showGroup(null)
        settingsCloseFocus++
    }

    private fun hasVisibleCommands(group: String): Boolean {
        val groupState = commandGroups.firstOrNull { it.key == group && it.visible } ?: return false
        return groupState.commandKeys.any { key ->
            commands[key]?.let { it.visible && it.label.isNotEmpty() } == true
        }
    }

    private fun subtitleText(): String {
        return buildString {
            append(secondaryText)
            if (secondaryText.isNotEmpty() && tertiaryText.isNotEmpty()) append(" • ")
            append(tertiaryText)
        }
    }

    private fun normalize(value: Long?): Long {
        val time = value ?: 0L
        return if (time == C.TIME_UNSET || time < 0L) 0L else time
    }

    private fun progress(positionMs: Long, durationMs: Long): Float {
        if (durationMs <= 0L) return 0f
        return (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    private fun formatTime(timeMs: Long): String {
        val totalSeconds = timeMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%02d:%02d".format(minutes, seconds)
        }
    }

    companion object {
        const val GROUP_PLAYLIST = "playlist"
        const val GROUP_CAPTIONS = "captions"
        const val GROUP_SETTINGS = "settings"
        const val ACTION_PLAY = "play"
        const val ACTION_FORWARD = "forward"
        const val ACTION_REWIND = "rewind"

        private val PLAYLIST_COMMANDS = listOf("episodes", "line", "quality", "prev", "next", "change", "parse", "replay", "reset")
        private val CAPTION_COMMANDS = listOf("subtitle", "text", "audio", "video", "ai", "ai_language", "danmaku")
        private const val PLAYER_COMMAND = "player"
        private const val ENGINE_EXO_COMMAND = "player_exo"
        private const val ENGINE_MPV_COMMAND = "player_mpv"
        private const val EXTERNAL_PLAYER_COMMAND = "player_external"
        private val SETTINGS_COMMANDS = listOf("syncplay_toggle", "syncplay", "scale", PLAYER_COMMAND, "decode", "opening", "ending", "edition", "chapter")
    }
}
