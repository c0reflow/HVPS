package bd.hvps.app;

import java.io.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;

/** Verified region container. Activation is performed atomically by the Android adapter. */
public final class RegionArchive {
    public static final long MAX_BYTES=8_000_000;
    public static final class Snapshot {
        public final RegionBounds bounds;
        public final WalkingMap graph;
        public final long bytes;
        Snapshot(RegionBounds bounds,WalkingMap graph,long bytes){this.bounds=bounds;this.graph=graph;this.bytes=bytes;}
    }
    private static String digest(InputStream in) throws Exception {
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        byte[] buffer=new byte[16384];long count=0;int n;
        while((n=in.read(buffer))!=-1){count+=n;if(count>MAX_BYTES)throw new IOException("Region exceeds storage limit");sha.update(buffer,0,n);}
        StringBuilder result=new StringBuilder();
        for(byte b:sha.digest())result.append(String.format(Locale.US,"%02x",b&255));
        return result.toString();
    }
    public static void prepare(File raw,File target,RegionBounds bounds) throws Exception {
        if(raw.length()>MAX_BYTES)throw new IOException("Region exceeds storage limit");
        String sha;
        try(InputStream in=new FileInputStream(raw)){sha=digest(in);}
        Properties p=new Properties();
        p.setProperty("version","2");
        p.setProperty("south",Double.toString(bounds.south));p.setProperty("west",Double.toString(bounds.west));
        p.setProperty("north",Double.toString(bounds.north));p.setProperty("east",Double.toString(bounds.east));
        p.setProperty("sha256",sha);p.setProperty("source","OpenStreetMap / Overpass");
        try(FileOutputStream file=new FileOutputStream(target);ZipOutputStream out=new ZipOutputStream(file)){
            out.putNextEntry(new ZipEntry("bounds.properties"));p.store(out,"HVPS streets");out.closeEntry();
            out.putNextEntry(new ZipEntry("streets.osm"));
            try(InputStream in=new FileInputStream(raw)){byte[] buffer=new byte[16384];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);}
            out.closeEntry();out.finish();out.flush();file.getFD().sync();
        }
    }
    public static Snapshot read(File archive) throws Exception {
        try(ZipFile zip=new ZipFile(archive)){
            ZipEntry metadata=zip.getEntry("bounds.properties"),streets=zip.getEntry("streets.osm");
            if(metadata==null||streets==null||metadata.getSize()>4096||streets.getSize()>MAX_BYTES)
                throw new IOException("Invalid saved region");
            Properties p=new Properties();
            try(InputStream in=zip.getInputStream(metadata)){p.load(in);}
            if(!"2".equals(p.getProperty("version")))throw new IOException("Unsupported region version");
            RegionBounds bounds=new RegionBounds(Double.parseDouble(p.getProperty("south")),Double.parseDouble(p.getProperty("west")),
                Double.parseDouble(p.getProperty("north")),Double.parseDouble(p.getProperty("east")));
            String actual;
            try(InputStream in=zip.getInputStream(streets)){actual=digest(in);}
            if(!actual.equals(p.getProperty("sha256")))throw new IOException("Saved street data failed integrity verification");
            WalkingMap graph;
            try(InputStream in=new BufferedInputStream(zip.getInputStream(streets))){graph=OsmStreets.read(in,bounds.south,bounds.west,bounds.north,bounds.east);}
            if(graph.ways.isEmpty()||graph.points.isEmpty())throw new IOException("Region contains no mapped streets");
            return new Snapshot(bounds,graph,archive.length());
        }
    }
}
