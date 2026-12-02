package com.chikodili.earlyconflictdetection;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class RemoteChangeRetriever {
    static String runGit(File repoFolder, String... args) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.addAll(List.of(args));

        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(repoFolder)
                .redirectErrorStream(true);
        builder.environment().put("GIT_TERMINAL_PROMPT", "0");
        Process process = builder.start();

        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            throw new Exception("git " + String.join(" ", args)
                    + " failed: " + output);
        }
        return output;

    }

    static Map<String, Set<Integer>> parseDiff(String diff) {
        Map<String, Set<Integer>> changedLines = new HashMap<>();
        String currentFile = null;

        for (String line : diff.split("\\R")) {           // go through line by line

            if (line.startsWith("diff --git ")) {
                currentFile = null;

            } else if (currentFile == null && line.startsWith("--- a/")) { // 1. a file name
                currentFile = line.substring(6).split("\t")[0]; //    "--- a/README.md" → "README.md"
                changedLines.put(currentFile, new TreeSet<>()); //    start an empty page for it

            } else if (currentFile == null && line.startsWith("+++ b/")) {
                currentFile = line.substring(6).split("\t")[0];
                changedLines.put(currentFile, new TreeSet<>());

            } else if (line.startsWith("@@") && currentFile != null) { // 2. changed lines
                String[] parts = line.split(" ");         //    ["@@", "-50,3", "+50,4", "@@"]
                String[] numbers = parts[1].substring(1).split(","); //  "-50,3" → "50,3" → ["50", "3"]

                int start = Integer.parseInt(numbers[0]); // 50
                int count = numbers.length > 1 ? Integer.parseInt(numbers[1]) : 1; // 3, or 1 if no comma

                if (count == 0) {
                    changedLines.get(currentFile).add(start);
                }
                for (int i = 0; i < count; i++) {
                    changedLines.get(currentFile).add(start + i); // save 50, 51, 52
                }
            }
        }
        return changedLines;
    }

    static String diff(File repo, String... revisions) throws Exception {
        List<String> args = new ArrayList<>(List.of(
                "-c", "core.quotePath=false", "diff",
                "--no-color", "--no-ext-diff",
                "--src-prefix=a/", "--dst-prefix=b/",
                "-U0"));
        args.addAll(List.of(revisions));
        return runGit(repo, args.toArray(new String[0]));
    }

    static Map<String, Set<Integer>> getRemoteChanges(File repo) throws Exception {
        runGit(repo, "fetch", "origin");
        return parseDiff(diff(repo, "HEAD...origin/main"));
    }

    static String lastRemoteAuthor(File repo, String file) throws Exception {
        String out = runGit(repo, "log", "-1", "--format=%an, %ar", "HEAD..origin/main", "--", file).trim();
        return out.isEmpty() ? "a teammate" : out;
    }

    public static void main(String[] args) throws Exception {
        File repo = new File("/Users/chikodilichukwu/Documents/GitHub/Early-Conflict-Detection-Plugin");
        System.out.println(getRemoteChanges(repo));
    }
}
