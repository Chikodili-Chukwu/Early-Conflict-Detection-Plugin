package com.chikodili.earlyconflictdetection;

import java.util.*;

public class ConflictAnalyzer {

    enum Priority { HIGH, LOW }

    record Conflict(String file, Priority priority, Set<Integer> lines) {}

    static final int NEARBY_LINES = 1;

    static List<Conflict> analyze(Map<String, Set<Integer>> local, Map<String, Set<Integer>> remote) {
        List<Conflict> conflicts = new ArrayList<>();

        for (String file : local.keySet()) {
            Set<Integer> remoteLines = remote.get(file);
            if (remoteLines == null) {
                continue;
            }

            Set<Integer> risky = new TreeSet<>();
            for (int myLine : local.get(file)) {
                for (int theirLine : remoteLines) {
                    if (Math.abs(myLine - theirLine) <= NEARBY_LINES) {
                        risky.add(myLine);
                    }
                }
            }

            if (risky.isEmpty()) {
                conflicts.add(new Conflict(file, Priority.LOW, Set.of()));
            } else {
                conflicts.add(new Conflict(file, Priority.HIGH, risky));
            }
        }

        conflicts.sort(Comparator.comparing(Conflict::priority));
        return conflicts;
    }

    public static void main(String[] args) {
        Map<String, Set<Integer>> mine = Map.of("src/App.java", Set.of(56), "README.md", Set.of(1));
        Map<String, Set<Integer>> theirs = Map.of("src/App.java", Set.of(56), "README.md", Set.of(3));
        System.out.println(analyze(mine, theirs));
    }
}
