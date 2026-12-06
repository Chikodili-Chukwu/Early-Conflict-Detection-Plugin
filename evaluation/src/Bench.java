package com.chikodili.earlyconflictdetection;
import java.io.File; import java.util.*;
public class Bench { public static void main(String[] a) throws Exception {
  File repo = new File(a[0]); int n = Integer.parseInt(a[1]); List<Double> full = new ArrayList<>(), local = new ArrayList<>();
  for (int i = 0; i < n; i++) {
    long t0 = System.nanoTime();
    RemoteChangeRetriever.fetch(repo);
    String branch = RemoteChangeRetriever.remoteBranch(repo);
    var remote = RemoteChangeRetriever.getRemoteChanges(repo, branch);
    String newest = RemoteChangeRetriever.latestCommit(repo, branch);
    RemoteChangeRetriever.newPushes(repo, null, branch);
    long t1 = System.nanoTime();
    String base = RemoteChangeRetriever.runGit(repo, "merge-base", "HEAD", branch).trim();
    RemoteChangeRetriever.runGit(repo, "rev-parse", "HEAD");
    RemoteChangeRetriever.runGit(repo, "status", "--porcelain", "-z", "--untracked-files=no");
    var loc = RemoteChangeRetriever.parseDiff(RemoteChangeRetriever.diff(repo, base));
    ConflictAnalyzer.analyze(loc, remote);
    long t2 = System.nanoTime();
    full.add((t2 - t0) / 1e6); local.add((t2 - t1) / 1e6);
  }
  Collections.sort(full); Collections.sort(local);
  System.out.printf("remote+local check: median %.0f ms, p95 %.0f ms, max %.0f ms (n=%d)%n", full.get(n/2), full.get((int)(n*0.95)), full.get(n-1), n);
  System.out.printf("local-only check:   median %.0f ms, p95 %.0f ms, max %.0f ms%n", local.get(n/2), local.get((int)(n*0.95)), local.get(n-1));
}}
