package com.example.file_sync_client.file_service;
import java.util.*;
/** A local transient projection of confirmed bytes; no fabricated progress. */
public final class UploadProgress {
 public record Snapshot(String file,long totalBytes,long confirmedBytes,int completedParts,int activeParts,int totalParts,String phase,List<String> parts){}
 private final String file;private final long total;private final long[] sizes;private final String[] states;private String phase="UPLOADING";
 public UploadProgress(String file,List<byte[]> parts){this.file=file;this.sizes=new long[parts.size()];this.states=new String[parts.size()];long sum=0;for(int i=0;i<parts.size();i++){sizes[i]=parts.get(i).length;sum+=sizes[i];states[i]="queued";}this.total=sum;}
 public synchronized void mark(int part,String state){states[part-1]=state;}
 public synchronized void verifying(){phase="VERIFYING";}
 public synchronized Snapshot snapshot(){int completed=0,active=0;long confirmed=0;for(int i=0;i<states.length;i++){if(states[i].equals("done")){completed++;confirmed+=sizes[i];}else if(states[i].equals("active"))active++;}return new Snapshot(file,total,confirmed,completed,active,states.length,phase,List.copyOf(Arrays.asList(states.clone())));}
}
