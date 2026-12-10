package cl.benjamin.jarvis.notifications;

import android.app.Notification;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.List;

public class JarvisNotificationService extends NotificationListenerService {
    private static JarvisNotificationService instance;

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        instance = this;
    }

    @Override
    public void onListenerDisconnected() {
        if (instance == this) instance = null;
        super.onListenerDisconnected();
    }

    public static boolean isConnected() {
        return instance != null;
    }

    public static List<String> summaries(int maximum) {
        List<String> result = new ArrayList<>();
        JarvisNotificationService service = instance;
        if (service == null) return result;
        StatusBarNotification[] notifications;
        try {
            notifications = service.getActiveNotifications();
        } catch (Exception exception) {
            return result;
        }
        if (notifications == null) return result;

        for (int i = notifications.length - 1; i >= 0 && result.size() < maximum; i--) {
            StatusBarNotification item = notifications[i];
            if (item.getPackageName().equals(service.getPackageName())) continue;
            Notification notification = item.getNotification();
            CharSequence title = notification.extras.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence text = notification.extras.getCharSequence(Notification.EXTRA_TEXT);
            if (text == null || text.toString().trim().isEmpty()) continue;
            String app;
            try {
                app = service.getPackageManager().getApplicationLabel(
                        service.getPackageManager().getApplicationInfo(item.getPackageName(), 0))
                        .toString();
            } catch (Exception ignored) {
                app = "una aplicación";
            }
            StringBuilder summary = new StringBuilder(app).append(": ");
            if (title != null && !title.toString().trim().isEmpty()) {
                summary.append(title).append(", ");
            }
            summary.append(text);
            result.add(summary.toString());
        }
        return result;
    }
}
