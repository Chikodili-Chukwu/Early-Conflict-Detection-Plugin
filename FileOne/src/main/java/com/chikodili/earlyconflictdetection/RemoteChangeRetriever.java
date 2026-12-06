package com.chikodili.earlyconflictdetection;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class RemoteChangeRetriever {

    record PushSummary(int commits, Map<String, Set<String>> filesByAuthor) {}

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

    static void fetch(File repo) throws Exception {
        runGit(repo, "fetch", "origin");
    }

    static String remoteBranch(File repo) throws Exception {
        try {
            return runGit(repo, "symbolic-ref", "--short", "refs/remotes/origin/HEAD").trim();
        } catch (Exception notSet) {
            for (String candidate : List.of("origin/main", "origin/master")) {
                try {
                    runGit(repo, "rev-parse", "--verify", "--quiet", candidate);
                    return candidate;
                } catch (Exception notFound) {
                }
            }
            throw new Exception("no origin/main or origin/master branch to watch");
        }
    }

    static Map<String, Set<Integer>> getRemoteChanges(File repo, String branch) throws Exception {
        return parseDiff(diff(repo, "HEAD..." + branch));
    }

    static String latestCommit(File repo, String branch) throws Exception {
        return runGit(repo, "rev-parse", branch).trim();
    }

    static String latestCommitFor(File repo, String branch, String file) throws Exception {
        return runGit(repo, "log", "-1", "--format=%H", "HEAD.." + branch, "--", file).trim();
    }

    static String remoteAuthors(File repo, String branch, String file) throws Exception {
        String out = runGit(repo, "log", "--format=%an|%ar", "HEAD.." + branch, "--", file).trim();
        if (out.isEmpty()) {
            return "A teammate";
        }
        Set<String> names = new LinkedHashSet<>();
        String latest = null;
        for (String line : out.split("\\R")) {
            String[] parts = line.split("\\|", 2);
            names.add(parts[0]);
            if (latest == null && parts.length > 1) {
                latest = parts[1];
            }
        }
        return String.join(", ", names) + " (" + latest + ")";
    }

    static PushSummary newPushes(File repo, String sinceCommit, String branch) throws Exception {
        String range = (sinceCommit == null ? "HEAD" : sinceCommit) + ".." + branch;
        String me = myName(repo);
        String out = runGit(repo, "-c", "core.quotePath=false", "log", "--format=@@%an", "--name-only", range);

        Map<String, Set<String>> filesByAuthor = new LinkedHashMap<>();
        int commits = 0;
        String author = null;
        for (String line : out.split("\\R")) {
            if (line.startsWith("@@")) {
                author = line.substring(2);
                if (author.equals(me)) {
                    author = null;
                    continue;
                }
                filesByAuthor.computeIfAbsent(author, a -> new TreeSet<>());
                commits++;
            } else if (author != null && !line.isBlank()) {
                filesByAuthor.get(author).add(line);
            }
        }
        return new PushSummary(commits, filesByAuthor);
    }

    static String fileAt(File repo, String branch, String file) {
        try {
            return runGit(repo, "show", branch + ":" + file);
        } catch (Exception notThere) {
            return "";
        }
    }

    private static String myName(File repo) {
        try {
            return runGit(repo, "config", "user.name").trim();
        } catch (Exception notSet) {
            return "";
        }
    }

    public static void main(String[] args) throws Exception {
        File repo = new File(args.length > 0 ? args[0]
                : "/Users/chikodilichukwu/Documents/GitHub/Early-Conflict-Detection-Plugin");
        fetch(repo);
        String branch = remoteBranch(repo);
        System.out.println("branch: " + branch);
        System.out.println("remote changes: " + getRemoteChanges(repo, branch));
        System.out.println("new pushes: " + newPushes(repo, null, branch));
    }
}
