package com.chikodili.earlyconflictdetection;
import java.io.File; import java.util.*; import java.util.concurrent.*;
public class Latency { public static void main(String[] a) throws Exception {
  File b = new File(a[0]), aRepo = new File(a[1]); int pushes = Integer.parseInt(a[2]);
  Map<String, Long> pushedAt = new ConcurrentHashMap<>(); List<Double> lat = Collections.synchronizedList(new ArrayList<>());
  long[] lastFetch = {0}; String[] seen = {""};
  ScheduledExecutorService ex = Executors.newSingleThreadScheduledExecutor();
  ex.scheduleWithFixedDelay(() -> { try {
      long now = System.currentTimeMillis();
      if (now - lastFetch[0] >= 10000) { lastFetch[0] = now;
        RemoteChangeRetriever.fetch(b); String br = RemoteChangeRetriever.remoteBranch(b);
        RemoteChangeRetriever.getRemoteChanges(b, br);
        String newest = RemoteChangeRetriever.latestCommit(b, br);
        if (!newest.equals(seen[0])) { seen[0] = newest; Long p = pushedAt.get(newest);
          if (p != null) lat.add((System.currentTimeMillis() - p) / 1000.0); } }
    } catch (Exception e) { System.out.println(e); } }, 0, 2, TimeUnit.SECONDS);
  Thread.sleep(3000); Random r = new Random(42);
  for (int i = 0; i < pushes; i++) {
    Thread.sleep(10500 + r.nextInt(6000));
    RemoteChangeRetriever.runGit(aRepo, "commit", "-q", "--allow-empty", "-m", "p" + i);
    String h = RemoteChangeRetriever.runGit(aRepo, "rev-parse", "HEAD").trim();
    pushedAt.put(h, System.currentTimeMillis());
    RemoteChangeRetriever.runGit(aRepo, "push", "-q", "origin", "main");
  }
  Thread.sleep(12000); ex.shutdownNow();
  List<Double> s = new ArrayList<>(lat); Collections.sort(s);
  System.out.println("latencies (s): " + s);
  double mean = s.stream().mapToDouble(x -> x).average().orElse(0);
  System.out.printf("n=%d  min %.1f s  median %.1f s  mean %.1f s  max %.1f s  within 10 s: %d/%d%n", s.size(), s.get(0), s.get(s.size()/2), mean, s.get(s.size()-1), s.stream().filter(x -> x <= 10).count(), s.size());
}}
