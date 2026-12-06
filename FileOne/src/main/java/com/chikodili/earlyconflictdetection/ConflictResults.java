package com.chikodili.earlyconflictdetection;

import com.intellij.diff.DiffContentFactory;
import com.intellij.diff.DiffManager;
import com.intellij.diff.contents.DiffContent;
import com.intellij.diff.requests.SimpleDiffRequest;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;

import java.io.File;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class ConflictResults {

    static final String GROUP_ID = "Early Conflict Detection";
    static final Duration SNOOZE = Duration.ofMinutes(30);
    static final int MAX_AUTHORS_IN_SUMMARY = 5;
    static final int MAX_FILES_PER_AUTHOR = 4;

    private final Project project;
    private final Map<String, String> lastShown = new ConcurrentHashMap<>();
    private final Map<String, Instant> snoozedUntil = new ConcurrentHashMap<>();

    public ConflictResults(Project project) {
        this.project = project;
    }

    void show(List<ConflictAnalyzer.Conflict> conflicts, File repo, String branch) {
        Set<String> stillConflicting = new HashSet<>();
        for (ConflictAnalyzer.Conflict conflict : conflicts) {
            String file = conflict.file();
            stillConflicting.add(file);
            Instant now = Instant.now();
            Instant snoozed = snoozedUntil.get(file);
            if (snoozed != null && now.isBefore(snoozed)) {
                continue;
            }

            String latestPush;
            try {
                latestPush = RemoteChangeRetriever.latestCommitFor(repo, branch, file);
            } catch (Exception e) {
                latestPush = "";
            }
            String situation = conflict.priority() + "|" + latestPush;
            if (situation.equals(lastShown.get(file))) {
                continue;
            }
            lastShown.put(file, situation);

            String who;
            try {
                who = RemoteChangeRetriever.remoteAuthors(repo, branch, conflict.file());
            } catch (Exception e) {
                who = "A teammate";
            }

            String title;
            String message;
            NotificationType type;
            if (conflict.priority() == ConflictAnalyzer.Priority.HIGH) {
                title = "Likely merge conflict in " + conflict.file();
                message = who + " pushed changes to " + branch + " near line(s) " + conflict.lines()
                        + ", the same lines you're editing. Pull before you continue.";
                type = NotificationType.WARNING;
            } else {
                title = "Teammate changed " + conflict.file();
                message = who + " pushed changes to this file on " + branch + ". Different lines from yours.";
                type = NotificationType.INFORMATION;
            }

            Notification notification = NotificationGroupManager.getInstance()
                    .getNotificationGroup(GROUP_ID)
                    .createNotification(title, StringUtil.escapeXmlEntities(message), type);
            notification.addAction(NotificationAction.createSimple(
                    "Show diff", () -> showDiff(repo, branch, file)));
            notification.addAction(NotificationAction.createSimpleExpiring(
                    "Snooze 30 min", () -> snoozedUntil.put(file, Instant.now().plus(SNOOZE))));
            System.out.println("[warning] " + title);
            notification.notify(project);
        }
        lastShown.keySet().retainAll(stillConflicting);
    }

    void showSummary(RemoteChangeRetriever.PushSummary summary, String title) {
        if (summary.commits() == 0) {
            return;
        }
        List<String> lines = new ArrayList<>();
        for (Map.Entry<String, Set<String>> entry : summary.filesByAuthor().entrySet()) {
            if (lines.size() == MAX_AUTHORS_IN_SUMMARY) {
                lines.add("…and others");
                break;
            }
            lines.add(StringUtil.escapeXmlEntities(entry.getKey() + ": " + shortList(entry.getValue())));
        }

        Notification notification = NotificationGroupManager.getInstance()
                .getNotificationGroup(GROUP_ID)
                .createNotification(title, String.join("<br>", lines), NotificationType.INFORMATION);
        System.out.println("[summary] " + title + " " + summary.filesByAuthor());
        notification.notify(project);
    }

    private static String shortList(Set<String> files) {
        if (files.isEmpty()) {
            return "(no file changes)";
        }
        List<String> names = new ArrayList<>(files);
        if (names.size() <= MAX_FILES_PER_AUTHOR) {
            return String.join(", ", names);
        }
        return String.join(", ", names.subList(0, MAX_FILES_PER_AUTHOR))
                + " +" + (names.size() - MAX_FILES_PER_AUTHOR) + " more";
    }

    private void showDiff(File repo, String branch, String file) {
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            String theirs = RemoteChangeRetriever.fileAt(repo, branch, file);
            ApplicationManager.getApplication().invokeLater(() -> {
                DiffContentFactory contents = DiffContentFactory.getInstance();
                VirtualFile local = LocalFileSystem.getInstance().findFileByIoFile(new File(repo, file));
                DiffContent mine = local != null ? contents.create(project, local) : contents.create(project, "");
                DiffContent remote = local != null
                        ? contents.create(project, theirs, local.getFileType())
                        : contents.create(project, theirs);
                DiffManager.getInstance().showDiff(project, new SimpleDiffRequest(
                        file + ": your version vs " + branch,
                        mine, remote,
                        "Your version", "Teammate's version (" + branch + ")"));
            });
        });
    }
}
