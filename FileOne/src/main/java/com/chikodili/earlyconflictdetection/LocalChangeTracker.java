package com.chikodili.earlyconflictdetection;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class LocalChangeTracker implements DocumentListener {

    private static final Map<String, Set<Integer>> editedLines = new ConcurrentHashMap<>();

    @Override
    public void documentChanged(@NotNull DocumentEvent event) {
        Document document = event.getDocument();
        VirtualFile file = FileDocumentManager.getInstance().getFile(document);
        if (file == null || !file.isInLocalFileSystem()) {
            return;
        }
        int offset = event.getOffset();
        int line = document.getLineNumber(offset) + 1;
        int lastLine = document.getLineNumber(offset + event.getNewLength()) + 1;
        String path = file.getPath();

        Set<Integer> lines = editedLines.get(path);
        if (lines == null) {
            lines = Collections.synchronizedSet(new TreeSet<>());
            editedLines.put(path, lines);
        }
        for (int l = line; l <= lastLine; l++) {
            lines.add(l);
        }

        System.out.println("Edited lines in " + file.getName() + ": " + lines);

    }

    static Set<String> takeEditedFiles(String folder) {
        Set<String> files = new HashSet<>();
        for (String path : editedLines.keySet()) {
            if (path.startsWith(folder)) {
                files.add(path);
                editedLines.remove(path);
            }
        }
        return files;
    }

    static Map<String, Set<Integer>> getLocalChanges(File repo, String branch) throws Exception {
        String mergeBase = RemoteChangeRetriever.runGit(repo, "merge-base", "HEAD", branch).trim();
        return RemoteChangeRetriever.parseDiff(RemoteChangeRetriever.diff(repo, mergeBase));
    }
}
