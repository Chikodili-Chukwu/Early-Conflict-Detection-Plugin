package com.chikodili.earlyconflictdetection;

import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.project.Project;

import java.io.File;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ConflictResults {

    static final String GROUP_ID = "Early Conflict Detection";
    static final Duration WAIT_BETWEEN_WARNINGS = Duration.ofMinutes(5);
    static final Duration SNOOZE = Duration.ofMinutes(30);

    private final Project project;
    private final Map<String, Instant> quietUntil = new ConcurrentHashMap<>();

    public ConflictResults(Project project) {
        this.project = project;
    }

    void show(List<ConflictAnalyzer.Conflict> conflicts, File repo) {
        for (ConflictAnalyzer.Conflict conflict : conflicts) {
            String key = conflict.file() + "|" + conflict.priority();
            Instant now = Instant.now();
            Instant quiet = quietUntil.get(key);
            if (quiet != null && now.isBefore(quiet)) {
                continue;
            }
            quietUntil.put(key, now.plus(WAIT_BETWEEN_WARNINGS));

            String who;
            try {
                who = RemoteChangeRetriever.lastRemoteAuthor(repo, conflict.file());
            } catch (Exception e) {
                who = "a teammate";
            }

            String title;
            String message;
            NotificationType type;
            if (conflict.priority() == ConflictAnalyzer.Priority.HIGH) {
                title = "Likely merge conflict in " + conflict.file();
                message = who + " pushed changes to origin/main near line(s) " + conflict.lines()
                        + ", the same lines you're editing. Pull before you continue.";
                type = NotificationType.WARNING;
            } else {
                title = "Teammate changed " + conflict.file();
                message = who + " pushed changes to this file on origin/main. Different lines from yours.";
                type = NotificationType.INFORMATION;
            }

            Notification notification = NotificationGroupManager.getInstance()
                    .getNotificationGroup(GROUP_ID)
                    .createNotification(title, message, type);
            notification.addAction(NotificationAction.createSimpleExpiring(
                    "Snooze 30 min", () -> quietUntil.put(key, Instant.now().plus(SNOOZE))));
            System.out.println("[warning] " + title);
            notification.notify(project);
        }
    }
}
