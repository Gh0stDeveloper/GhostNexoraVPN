package com.ghostnexora.vpn.service;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import androidx.core.app.NotificationCompat;

import com.ghostnexora.vpn.GhostNexoraApp;
import com.ghostnexora.vpn.R;
import com.ghostnexora.vpn.data.model.VpnConnectionState;
import com.ghostnexora.vpn.ui.MainActivity;

/** Notification rendering for the Java VPN service layer. */
public final class VpnNotificationHelper {
    private VpnNotificationHelper() {
    }

    /** Accent used for the notification icon and actions (tonal blue). */
    private static final int ACCENT = 0xFFAFC6FF;
    private static final int ACCENT_CONNECTED = 0xFF7FD99A;
    private static final int ACCENT_WARNING = 0xFFF5C26B;
    private static final int ACCENT_ERROR = 0xFFFF8A80;

    public static Notification build(Context context, VpnConnectionState state) {
        return build(context, state, -1L, -1L);
    }

    /**
     * @param downBps download speed in bytes per second, or negative to hide it
     * @param upBps   upload speed in bytes per second, or negative to hide it
     */
    public static Notification build(Context context, VpnConnectionState state, long downBps, long upBps) {
        NotificationCompat.Builder builder = new NotificationCompat.Builder(
                context,
                GhostNexoraApp.CHANNEL_VPN_STATUS
        )
                .setSmallIcon(R.drawable.ic_vpn_notification)
                .setContentIntent(openAppIntent(context))
                .setOngoing(!(state instanceof VpnConnectionState.Disconnected))
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setSubText(context.getString(R.string.app_name));

        String title;
        String body;
        String details;
        int color = ACCENT;
        if (state instanceof VpnConnectionState.Connected) {
            VpnConnectionState.Connected connected = (VpnConnectionState.Connected) state;
            title = context.getString(R.string.notif_connected_title);
            body = connected.getProfileName();
            details = context.getString(
                    R.string.notif_connected_details,
                    connected.getProfileName(),
                    connected.getServerIp()
            );
            color = ACCENT_CONNECTED;
            if (downBps >= 0L || upBps >= 0L) {
                String speed = context.getString(
                        R.string.notif_speed,
                        formatRate(context, Math.max(0L, downBps)),
                        formatRate(context, Math.max(0L, upBps))
                );
                body = speed;
                details = details + "\n" + speed;
            }
            builder.setShowWhen(true)
                    .setWhen(connected.getConnectedSince())
                    .setUsesChronometer(true);
        } else if (state instanceof VpnConnectionState.Connecting) {
            title = context.getString(R.string.notif_connecting_title);
            body = ((VpnConnectionState.Connecting) state).getProfileName();
            details = context.getString(R.string.notif_connecting_details, body);
            builder.setShowWhen(false);
        } else if (state instanceof VpnConnectionState.Reconnecting) {
            VpnConnectionState.Reconnecting reconnecting = (VpnConnectionState.Reconnecting) state;
            title = context.getString(R.string.notif_reconnecting_title);
            body = context.getString(R.string.notif_reconnecting_body, reconnecting.getAttempt());
            details = body;
            color = ACCENT_WARNING;
            builder.setShowWhen(false);
        } else if (state instanceof VpnConnectionState.Disconnecting) {
            title = context.getString(R.string.notif_disconnecting_title);
            body = context.getString(R.string.notif_disconnecting_body);
            details = body;
            builder.setShowWhen(false);
        } else if (state instanceof VpnConnectionState.Error) {
            title = context.getString(R.string.notif_error_title);
            String message = ((VpnConnectionState.Error) state).getMessage();
            body = message == null || message.isEmpty() ? context.getString(R.string.notif_error_body) : message;
            details = body;
            color = ACCENT_ERROR;
            builder.setShowWhen(false);
        } else {
            title = context.getString(R.string.app_name);
            body = context.getString(R.string.notif_idle_body);
            details = body;
            builder.setShowWhen(false);
        }

        builder.setContentTitle(title)
                .setContentText(body)
                .setColor(color)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(details));

        if (state instanceof VpnConnectionState.Connected
                || state instanceof VpnConnectionState.Reconnecting
                || state instanceof VpnConnectionState.Error) {
            builder.addAction(new NotificationCompat.Action.Builder(
                    R.drawable.ic_vpn_notification,
                    context.getString(R.string.btn_disconnect),
                    disconnectIntent(context)
            ).build());
        }
        builder.addAction(new NotificationCompat.Action.Builder(
                R.drawable.ic_vpn_notification,
                context.getString(R.string.notif_open),
                openAppIntent(context)
        ).build());
        if (state instanceof VpnConnectionState.Connecting
                || state instanceof VpnConnectionState.Reconnecting
                || state instanceof VpnConnectionState.Disconnecting) {
            builder.setProgress(0, 0, true);
        }
        return builder.build();
    }

    public static void update(Context context, VpnConnectionState state) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        manager.notify(GhostNexoraApp.NOTIF_ID_VPN, build(context, state));
    }

    /** Refreshes the ongoing notification with the current download/upload speed. */
    public static void updateSpeed(Context context, VpnConnectionState state, long downBps, long upBps) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        manager.notify(GhostNexoraApp.NOTIF_ID_VPN, build(context, state, downBps, upBps));
    }

    /** Human-readable transfer rate, e.g. "1.4 MB/s". */
    private static String formatRate(Context context, long bytesPerSecond) {
        double value = bytesPerSecond;
        String[] units = {"B/s", "KB/s", "MB/s", "GB/s"};
        int unit = 0;
        while (value >= 1024.0 && unit < units.length - 1) {
            value /= 1024.0;
            unit++;
        }
        String number = unit == 0
                ? String.valueOf((long) value)
                : String.format(java.util.Locale.US, value >= 100 ? "%.0f" : "%.1f", value);
        return number + " " + units[unit];
    }

    private static PendingIntent openAppIntent(Context context) {
        Intent intent = new Intent(context, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    private static PendingIntent disconnectIntent(Context context) {
        Intent intent = new Intent(context, GhostVpnService.class);
        intent.setAction(GhostVpnService.ACTION_DISCONNECT);
        intent.putExtra(GhostVpnService.EXTRA_DISCONNECT_SOURCE, "notificación");
        return PendingIntent.getService(
                context,
                1,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }
}
