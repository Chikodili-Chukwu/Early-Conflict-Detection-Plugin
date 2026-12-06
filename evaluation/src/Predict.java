package com.chikodili.earlyconflictdetection;
import java.io.File; import java.util.*;
public class Predict {
  public static void main(String[] a) throws Exception {
    File repo = new File(a[0]);
    RemoteChangeRetriever.fetch(repo);
    String branch = RemoteChangeRetriever.remoteBranch(repo);
    var remote = RemoteChangeRetriever.getRemoteChanges(repo, branch);
    String base = RemoteChangeRetriever.runGit(repo, "merge-base", "HEAD", branch).trim();
    var local = RemoteChangeRetriever.parseDiff(RemoteChangeRetriever.diff(repo, base));
    var c = ConflictAnalyzer.analyze(local, remote);
    String verdict = c.isEmpty() ? "NONE" : c.get(0).priority().toString();
    System.out.println(verdict);
  }
}
