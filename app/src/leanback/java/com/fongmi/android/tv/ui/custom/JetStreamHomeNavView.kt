package com.fongmi.android.tv.ui.custom

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fongmi.android.tv.ui.components.TvFocusableSurface
import com.fongmi.android.tv.ui.components.TvSelectionIndicator
import com.fongmi.android.tv.ui.theme.JetStreamAnimations
import com.fongmi.android.tv.ui.theme.JetStreamTheme

class JetStreamHomeNavView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AbstractComposeView(context, attrs, defStyleAttr) {

    interface Listener {
        fun onNavClick(key: String)
        fun onNavLongClick(key: String)
    }

    data class NavItem(val key: String, val text: String, val drawableRes: Int)

    var listener: Listener? = null
    private val items = mutableStateListOf<NavItem>()
    private val requesters = mutableMapOf<String, FocusRequester>()
    private var currentSelectedKey by mutableStateOf("")
    private var focusedKey by mutableStateOf("")
    private var pointerInputEnabled by mutableStateOf(true)

    init {
        // Retain the View focus entry used by HomeActivity and nextFocusUp. Once
        // entered, TV Material owns focus, D-pad/Enter and long press on each item.
        isFocusable = true
        isFocusableInTouchMode = true
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
    }

    fun setItems(newItems: List<NavItem>) {
        val keys = newItems.map { it.key }.toSet()
        requesters.keys.retainAll(keys)
        newItems.forEach { requesters.getOrPut(it.key) { FocusRequester() } }
        items.clear()
        items.addAll(newItems)
        if (focusedKey !in keys) focusedKey = newItems.firstOrNull()?.key.orEmpty()
    }

    fun setSelectedKey(key: String) {
        currentSelectedKey = key
        if (!hasFocus() && requesters.containsKey(key)) focusedKey = key
    }

    /** TV Material handles remote keys; optional poster-home categories also accept touch taps. */
    fun setTouchHandlingEnabled(enabled: Boolean) {
        pointerInputEnabled = enabled
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (gainFocus) post {
            // A delayed View/Compose hand-off must not reclaim focus after the
            // user has already moved elsewhere or entered a different child.
            if (isFocused && isAttachedToWindow && items.isNotEmpty()) {
                requesters[focusedKey]?.requestFocus()
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    override fun Content() {
        JetStreamTheme {
            val positions = remember { mutableStateMapOf<String, ComposeRect>() }
            val density = LocalDensity.current
            val edge = 4.dp
            val inset = with(density) { edge.toPx() }
            val focusScroll = remember(inset) {
                object : BringIntoViewSpec {
                    // Scroll only when a tab or its focus outline would be clipped.
                    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
                        super.calculateScrollDistance(offset - inset, size + 2 * inset, containerSize)
                }
            }
            val scrollState = rememberScrollState()
            CompositionLocalProvider(LocalBringIntoViewSpec provides focusScroll) {
                // LinearLayout with layout_weight runs an UNSPECIFIED width pass first;
                // only attach horizontalScroll when width is bounded.
                BoxWithConstraints(Modifier.fillMaxHeight()) {
                    val containerModifier = if (constraints.hasBoundedWidth) {
                        Modifier.fillMaxHeight().horizontalScroll(scrollState)
                    } else {
                        Modifier.fillMaxHeight()
                    }
                    // Keep every focus target measured, including tabs beyond the toolbar width.
                    // The indicator shares the row's scroll origin and travels with its tab.
                    Box(containerModifier.padding(horizontal = edge)) {
                        Row(
                            modifier = Modifier.fillMaxHeight().focusGroup(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items.forEach { item ->
                                key(item.key) {
                                    NavTab(item, Modifier.onPlaced { positions[item.key] = it.boundsInParent() })
                                }
                            }
                        }
                        positions[currentSelectedKey]?.let { bounds ->
                            TvSelectionIndicator(
                                left = with(density) { bounds.center.x.toDp() } - 8.dp,
                                top = with(density) { bounds.bottom.toDp() } - 6.dp
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun NavTab(item: NavItem, modifier: Modifier) {
        val isSelected = item.key == currentSelectedKey
        TvFocusableSurface(
            onClick = { listener?.onNavClick(item.key) },
            onLongClick = { listener?.onNavLongClick(item.key) },
            selected = isSelected,
            focusedScale = JetStreamAnimations.FocusScaleSmall,
            touchEnabled = pointerInputEnabled,
            containerColor = Color.Transparent,
            shape = RoundedCornerShape(21.dp),
            modifier = modifier.height(42.dp)
                .semantics { role = Role.Tab; selected = isSelected }
                .focusRequester(requesters.getValue(item.key))
                .onFocusChanged { if (it.isFocused) focusedKey = item.key }
        ) {
            // Keep the minimum width on the label box so short labels stay centered.
            Box(
                Modifier.fillMaxHeight().widthIn(min = 62.dp).padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = item.text,
                    fontSize = 15.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
