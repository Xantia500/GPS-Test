package com.example.gpstest;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Properties;
public final class OfflineMapCrashWindowRepro {
  static byte[] header(long created) throws Exception {
    ByteArrayOutputStream b=new ByteArrayOutputStream(); DataOutputStream o=new DataOutputStream(b);
    o.write("mapsforge binary OSM".getBytes(StandardCharsets.US_ASCII));
    o.writeInt(42); o.writeInt(5); o.writeLong(62); o.writeLong(created);
    o.writeInt(0);o.writeInt(0);o.writeInt(90000000);o.writeInt(180000000);o.writeShort(256);o.flush();return b.toByteArray();
  }
  static String sha(byte[] b)throws Exception { byte[] d=MessageDigest.getInstance("SHA-256").digest(b); StringBuilder s=new StringBuilder();for(byte x:d)s.append(String.format(java.util.Locale.ROOT,"%02x",x&255));return s.toString();}
  public static void main(String[] args)throws Exception {
    File root=Files.createTempDirectory("map-crash-window-").toFile();
    OfflineMapRepository repo=new OfflineMapRepository(root);
    byte[] first=header(1800000000000L);
    OfflineMapRepository.InstalledMap old=repo.install("test-region","Test",new ByteArrayInputStream(first),first.length,sha(first),"test",null,null);
    byte[] second=header(1800000100000L); String secondHash=sha(second);
    File newMap=new File(new File(root,"maps"),"test-region-"+secondHash+".map"); Files.write(newMap.toPath(),second);
    File metadataDir=new File(root,"metadata");
    File target=new File(metadataDir,"test-region.properties");
    File backup=new File(metadataDir,"test-region.properties.bak");
    File part=new File(metadataDir,"test-region.properties.part");
    if(!target.renameTo(backup))throw new AssertionError("could not stage metadata backup");
    Properties p=new Properties();p.setProperty("regionId","test-region");p.setProperty("fileName",newMap.getName());p.setProperty("sizeBytes",Long.toString(second.length));p.setProperty("sha256",secondHash);
    try(FileOutputStream out=new FileOutputStream(part)){p.store(out,"interrupted metadata transaction");out.getFD().sync();}
    System.out.println("PRE: oldMap="+old.file.exists()+", newMap="+newMap.exists()+", .bak="+backup.exists()+", .part="+part.exists()+", .properties="+target.exists());
    OfflineMapRepository.CleanupResult result=repo.cleanupUnreferencedMapFiles();
    System.out.println("POST: deleted="+result.deletedFiles+", deferred="+result.deferredFiles+", uncertain="+result.skippedBecauseMetadataUncertain);
    System.out.println("DATA_LOSS: oldMap="+old.file.exists()+", newMap="+newMap.exists()+", backup="+backup.exists()+", listedMaps="+repo.listInstalledMaps().size());
  }
}
