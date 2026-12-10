import bd.hvps.app.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public final class RegionArchiveChecks {
    private static int count;
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);count++;System.out.println("PASS "+label);}
    public static void main(String[] args) throws Exception {
        Path dir=Files.createTempDirectory("hvps-region-check-");
        File raw=dir.resolve("streets.osm").toFile(),archive=dir.resolve("saved.region").toFile(),partial=dir.resolve("region.partial").toFile();
        String xml="<osm><node id='1' lat='23.73' lon='90.42'/><node id='2' lat='23.7301' lon='90.4201'/><way id='3'><nd ref='1'/><nd ref='2'/><tag k='highway' v='footway'/></way></osm>";
        Files.write(raw.toPath(),xml.getBytes("UTF-8"));
        RegionBounds bounds=RegionBounds.around(new WalkingMap.Point(23.73,90.42),300);
        RegionArchive.prepare(raw,archive,bounds);
        byte[] old=Files.readAllBytes(archive.toPath());
        RegionArchive.Snapshot saved=RegionArchive.read(archive);
        check(saved.bounds.contains(new WalkingMap.Point(23.73,90.42)),"saved bounds survive archive restart");
        check(saved.graph.route(saved.graph.points.get(1L),saved.graph.points.get(2L)).size()==2,"offline graph routes after reopening without network");
        check(RegionBounds.around(new WalkingMap.Point(84,179.99),1000).east<=180,"region selection clips safely at world bounds");
        boolean rejected=false;try{new RegionBounds(24,90,23,91);}catch(IllegalArgumentException expected){rejected=true;}
        check(rejected,"invalid region bounds rejected");
        RegionArchive.prepare(raw,partial,bounds);
        check(Arrays.equals(old,Files.readAllBytes(archive.toPath())),"preparing a replacement preserves active archive");
        Properties properties=new Properties();
        try(ZipFile zip=new ZipFile(archive);InputStream in=zip.getInputStream(zip.getEntry("bounds.properties"))){properties.load(in);}
        try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(partial))){
            zip.putNextEntry(new ZipEntry("bounds.properties"));properties.store(zip,"test");zip.closeEntry();
            zip.putNextEntry(new ZipEntry("streets.osm"));zip.write(xml.replace("footway","service").getBytes("UTF-8"));zip.closeEntry();
        }
        rejected=false;try{RegionArchive.read(partial);}catch(IOException expected){rejected=true;}
        check(rejected,"corrupt street content rejected by SHA-256");
        check(Arrays.equals(old,Files.readAllBytes(archive.toPath())),"failed replacement leaves previous region intact");
        for(File file:Objects.requireNonNull(dir.toFile().listFiles()))if(!file.delete())throw new IOException("Test cleanup failed");
        if(!dir.toFile().delete())throw new IOException("Test cleanup failed");
        System.out.println(count+" offline persistence checks passed");
    }
}