package bd.hvps.app

import android.system.Os
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.cos

typealias Point = WalkingMap.Point

data class RegionBounds(val south:Double,val west:Double,val north:Double,val east:Double) {
    val center get()=Point((south+north)/2,(west+east)/2)
    fun contains(q:Point)=q.lat in south..north && q.lon in west..east
}

class Regions(private val dir:File) {
    private val region=File(dir,"pilot.region")
    @Volatile var bounds:RegionBounds?=null
        private set
    fun bytes()=region.length()
    fun clear(){check(!region.exists() || region.delete()) { "Could not remove saved map" };bounds=null}

    fun restore():WalkingMap? {
        if(!region.isFile)return null
        return ZipFile(region).use { zip ->
            val metadata=zip.getInputStream(zip.getEntry("manifest.json")).bufferedReader().use{JSONObject(it.readText())}
            val b=RegionBounds(metadata.getDouble("south"),metadata.getDouble("west"),metadata.getDouble("north"),metadata.getDouble("east"))
            val graph=zip.getInputStream(zip.getEntry("streets.osm")).buffered().use{OsmStreets.read(it,b.south,b.west,b.north,b.east)}
            bounds=b
            graph
        }
    }

    /** One requested region. Network bytes and the previous region survive independently until atomic activation. */
    fun download(center:Point, progress:(Long)->Unit):WalkingMap {
        require(abs(center.lat)<84 && abs(center.lon)<179.98){"Region outside supported bounds"}
        val dy=0.0027
        val dx=dy/cos(Math.toRadians(center.lat))
        val b=RegionBounds(center.lat-dy,center.lon-dx,center.lat+dy,center.lon+dx)
        val bbox=String.format(Locale.US,"%.6f,%.6f,%.6f,%.6f",b.south,b.west,b.north,b.east)
        val query="[out:xml][timeout:15];way[highway]("+bbox+");(._;>;);out body;"
        val connection=URL("https://overpass-api.de/api/interpreter?data="+URLEncoder.encode(query,"UTF-8")).openConnection() as HttpURLConnection
        val raw=File(dir,"streets.partial")
        val partial=File(dir,"region.partial")
        try {
            connection.connectTimeout=10000
            connection.readTimeout=20000
            connection.setRequestProperty("User-Agent","HVPS-Pilot/0.1 (Android; selected OSM region)")
            require(connection.responseCode==200){"OSM returned HTTP "+connection.responseCode}
            var bytes=0L
            var lastReport=0L
            connection.inputStream.use { input ->
                raw.outputStream().use { out ->
                    val buffer=ByteArray(16384)
                    while(true){
                        val n=input.read(buffer)
                        if(n<0)break
                        bytes+=n
                        require(bytes<=8_000_000 && bytes*2+region.length()<50_000_000){"Region exceeds storage limit"}
                        out.write(buffer,0,n)
                        if(bytes-lastReport>=131072){progress(bytes);lastReport=bytes}
                    }
                }
            }
            val graph=raw.inputStream().buffered().use{OsmStreets.read(it,b.south,b.west,b.north,b.east)}
            require(graph.ways.isNotEmpty() && graph.points.isNotEmpty()){"No mapped streets in this region"}
            val meta=JSONObject().put("sourceId","osm-overpass").put("attribution","© OpenStreetMap contributors · ODbL")
                .put("south",b.south).put("west",b.west).put("north",b.north).put("east",b.east)
                .put("minZoom",1).put("maxZoom",19).put("bytes",bytes)
            partial.outputStream().use { file ->
                ZipOutputStream(file).use { zip ->
                    zip.putNextEntry(ZipEntry("manifest.json"))
                    zip.write(meta.toString().toByteArray(StandardCharsets.UTF_8));zip.closeEntry()
                    zip.putNextEntry(ZipEntry("streets.osm"))
                    raw.inputStream().use{it.copyTo(zip)};zip.closeEntry()
                    zip.finish();file.fd.sync()
                }
            }
            Os.rename(partial.absolutePath,region.absolutePath)
            bounds=b
            return graph
        } finally {
            connection.disconnect()
            partial.delete();raw.delete()
        }
    }
}
