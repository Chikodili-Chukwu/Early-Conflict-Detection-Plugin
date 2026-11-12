package com.chikodili.earlyconflictdetection;

import java.io.File;
import java.util.*;

public class RemoteChangeRetriever {
    static String runGit(File repoFolder, String... args) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.addAll(List.of(args));

        Process process = new ProcessBuilder(command)
                .directory(repoFolder)
                .redirectErrorStream(true)
                .start();

        String output = new String(process.getInputStream().readAllBytes());
        process.waitFor();
        return output;

    }

    static Map<String, Set<Integer>> parseDiff(String diff) {
        Map<String, Set<Integer>> changedLines = new HashMap<>();
        String currentFile = null;

        for (String line : diff.split("\n")) {                    // go through line by line

            if (line.startsWith("+++ b/")) {                      // 1. a file name
                currentFile = line.substring(6);                  //    "+++ b/README.md" → "README.md"
                changedLines.put(currentFile, new TreeSet<>());   //    start an empty page for it

            } else if (line.startsWith("@@") && currentFile != null) {   // 2. changed lines
                String[] parts = line.split(" ");                 //    ["@@", "-50,3", "+50,4", "@@"]
                String[] numbers = parts[1].substring(1).split(","); //  "-50,3" → "50,3" → ["50", "3"]

                int start = Integer.parseInt(numbers[0]);                       // 50
                int count = numbers.length > 1 ? Integer.parseInt(numbers[1]) : 1; // 3, or 1 if no comma

                for (int i = 0; i < count; i++) {
                    changedLines.get(currentFile).add(start + i); // save 50, 51, 52
                }
            }
        }
        return changedLines;
    }
    public static void main(String[] args) throws Exception {
        File repo = new File("/Users/chikodilichukwu/Documents/GitHub/Early-Conflict-Detection-Plugin");
        System.out.println(runGit(repo, "fetch"));
        String diff = runGit(repo, "diff", "-U0", "HEAD...origin/main");
        System.out.println(parseDiff(diff));
    }
}