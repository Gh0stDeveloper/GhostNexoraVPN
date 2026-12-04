package com.ghostnexora.vpn.service

import androidx.compose.ui.res.stringResource
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.graphics.PixelFormat
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.ghostnexora.vpn.GhostNexoraApp
import com.ghostnexora.vpn.R
import com.ghostnexora.vpn.data.model.VpnConnectionState
import com.ghostnexora.vpn.data.repository.ProfileRepository
import com.ghostnexora.vpn.ui.MainActivity
import com.ghostnexora.vpn.ui.theme.*
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import javax.inject.Inject

@AndroidEntryPoint
class FloatingWindowService : android.app.Service(),
    LifecycleOwner, SavedStateRegistryOwner {

    @Inject
    lateinit var repository: ProfileRepository

    private lateinit var windowManager: WindowManager
    private var bubbleView: ComposeView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private val _vpnState    = mutableStateOf<VpnConnectionState>(VpnConnectionState.Disconnected)
    private val _profileName = mutableStateOf("")
    private val _panelExpanded = mutableStateOf(false)

    private val lifecycleRegistry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry

    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    // ══════════════════════════════════════════════════════════════════════
    // CICLO DE VIDA
    // ══════════════════════════════════════════════════════════════════════

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(GhostNexoraApp.NOTIF_ID_FLOATING, buildNotification())
        lifecycleRegistry.currentState = Lifecycle.State.STARTED
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        showBubble()
        observeVpnState()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        removeBubble()
        serviceScope.cancel()
        super.onDestroy()
    }

    // ══════════════════════════════════════════════════════════════════════
    // BURBUJA FLOTANTE
    // ══════════════════════════════════════════════════════════════════════

    @SuppressLint("ClickableViewAccessibility")
    private fun showBubble() {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 16
            y = 200
        }
        bubbleParams = params

        val composeView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@FloatingWindowService)
            setViewTreeSavedStateRegistryOwner(this@FloatingWindowService)

            setContent {
                val vpnState    by _vpnState
                val profileName by _profileName
                val expanded    by _panelExpanded

                FloatingBubbleContent(
                    vpnState     = vpnState,
                    profileName  = profileName,
                    expanded     = expanded,
                    onToggle     = { _panelExpanded.value = !_panelExpanded.value },
                    onConnect    = { sendConnectAction() },
                    onDisconnect = { sendDisconnectAction() },
                    onOpen       = { openMainApp() },
                    onClose      = { stopSelf() }
                )
            }
        }

        var initialX = 0; var initialY = 0
        var touchX   = 0f; var touchY   = 0f

        composeView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x; initialY = params.y
                    touchX = event.rawX; touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchX).toInt()
                    params.y = initialY + (event.rawY - touchY).toInt()
                    windowManager.updateViewLayout(composeView, params)
                    true
                }
                else -> false
            }
        }

        bubbleView = composeView
        windowManager.addView(composeView, params)
    }

    private fun removeBubble() {
        bubbleView?.let {
            runCatching { windowManager.removeView(it) }
            bubbleView = null
        }
    }

    // ══════════════════════════════════════════════════════════════════════
    // OBSERVAR ESTADO VPN
    // ══════════════════════════════════════════════════════════════════════

    private fun observeVpnState() {
        serviceScope.launch {
            GhostVpnService.connectionState.collectLatest { state ->
                _vpnState.value = state
                _profileName.value = when (state) {
                    is VpnConnectionState.Connected  -> state.profileName
                    is VpnConnectionState.Connecting -> state.profileName
                    else -> ""
                }
            }
        }
    }

    // ══════════════════════════════════════════════════════════════════════
    // ACCIONES — corregidas sin ambigüedad de putExtra
    // ══════════════════════════════════════════════════════════════════════

    private fun sendConnectAction() {
        serviceScope.launch {
            val profileId: String = repository.activeProfileId.first()
            if (profileId.isNotEmpty()) {
                val intent = Intent(this@FloatingWindowService, GhostVpnService::class.java)
                intent.action = GhostVpnService.ACTION_CONNECT
                // Cast explícito a String para resolver ambigüedad de putExtra
                intent.putExtra(GhostVpnService.EXTRA_PROFILE_ID, profileId as String)
                startService(intent)
            }
        }
    }

    private fun sendDisconnectAction() {
        val intent = Intent(this, GhostVpnService::class.java)
        intent.action = GhostVpnService.ACTION_DISCONNECT
        intent.putExtra(GhostVpnService.EXTRA_DISCONNECT_SOURCE, "control flotante")
        startService(intent)
    }

    private fun openMainApp() {
        val intent = Intent(this, MainActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        startActivity(intent)
    }

    // ══════════════════════════════════════════════════════════════════════
    // NOTIFICACIÓN
    // ══════════════════════════════════════════════════════════════════════

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, GhostNexoraApp.CHANNEL_FLOATING_WINDOW)
            .setSmallIcon(R.drawable.ic_vpn_notification)
            .setContentTitle(getString(R.string.floating_notification_title))
            .setContentText(getString(R.string.floating_notification_text))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }
}

// ══════════════════════════════════════════════════════════════════════════
// COMPOSABLES
// ══════════════════════════════════════════════════════════════════════════

@Composable
private fun FloatingBubbleContent(
    vpnState: VpnConnectionState,
    profileName: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onOpen: () -> Unit,
    onClose: () -> Unit
) {
    val color = stateColor(vpnState)

    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AnimatedVisibility(
            visible = expanded,
            enter   = fadeIn() + slideInHorizontally { it / 2 } + expandVertically(),
            exit    = fadeOut() + slideOutHorizontally { it / 2 } + shrinkVertically()
        ) {
            FloatingPanel(
                vpnState     = vpnState,
                profileName  = profileName,
                stateColor   = color,
                onConnect    = onConnect,
                onDisconnect = onDisconnect,
                onOpen       = onOpen,
                onClose      = onClose
            )
        }

        // Collapsed handle: a clean tonal circle with a soft ring in the
        // current state colour. No neon glow; it reads as a Material 3 chip.
        Box(
            modifier = Modifier
                .size(Dimens.BubbleSize)
                .shadow(10.dp, CircleShape, clip = false)
                .clip(CircleShape)
                .background(SurfaceElevated)
                .border(3.dp, color.copy(alpha = 0.85f), CircleShape)
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = when (vpnState) {
                    is VpnConnectionState.Connected  -> Icons.Filled.Shield
                    is VpnConnectionState.Connecting,
                    is VpnConnectionState.Reconnecting,
                    is VpnConnectionState.Disconnecting -> Icons.Filled.Sync
                    is VpnConnectionState.Error      -> Icons.Filled.ErrorOutline
                    else                             -> Icons.Outlined.Shield
                },
                contentDescription = null,
                tint     = color,
                modifier = Modifier.size(Dimens.BubbleIconSize)
            )
        }
    }
}

@Composable
private fun FloatingPanel(
    vpnState: VpnConnectionState,
    profileName: String,
    stateColor: Color,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onOpen: () -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(Dimens.FloatingPanelWidth)
            .shadow(16.dp, BubbleShape, clip = false)
            .clip(BubbleShape)
            .background(SurfaceVariant)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(stateColor)
                )
                Text(
                    text  = vpnState.label(),
                    style = TextStyle(
                        fontSize   = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color      = TextPrimary
                    ),
                    maxLines = 1
                )
            }
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(SurfaceDim)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.btn_close),
                    tint = TextSecondary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        if (profileName.isNotEmpty()) {
            Text(
                text  = profileName,
                style = TextStyle(fontSize = 12.sp, color = TextSecondary),
                maxLines = 1
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (vpnState.isConnected) {
                FloatingActionBtn(
                    Icons.Filled.PowerSettingsNew,
                    stringResource(R.string.btn_disconnect),
                    Danger,
                    Modifier.weight(1f),
                    onDisconnect
                )
            } else if (vpnState.isDisconnected || vpnState.hasError) {
                FloatingActionBtn(
                    Icons.Filled.PlayArrow,
                    stringResource(R.string.btn_connect),
                    Success,
                    Modifier.weight(1f),
                    onConnect
                )
            }
            FloatingActionBtn(
                Icons.AutoMirrored.Filled.OpenInNew,
                stringResource(R.string.notif_open),
                OnPrimaryContainer,
                Modifier.weight(1f),
                onOpen,
                container = PrimaryContainer
            )
        }
    }
}

@Composable
private fun FloatingActionBtn(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    container: Color = color.copy(alpha = 0.16f)
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
            .clip(BubbleActionShape)
            .background(container)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp)
    ) {
        Icon(icon, label, tint = color, modifier = Modifier.size(20.dp))
        Text(
            label,
            style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium, color = color),
            maxLines = 1
        )
    }
}

private val BubbleActionShape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
