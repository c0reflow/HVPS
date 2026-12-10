package bd.hvps.app

import android.system.Os
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.zip.ZipFile

typealias Point = WalkingMap.Point

class Regions(private val dir:File) {
    private val region=File(dir,"pilot.region")
    @Volatile var bounds:RegionBounds?=null
        private set
    fun bytes()=region.length()
    fun clear(){check(!region.exists() || region.delete()){"Could not remove saved map"};bounds=null}

    fun restore():WalkingMap? {
        if(!region.isFile)return null
        val modern=ZipFile(region).use{it.getEntry("bounds.properties")!=null}
        if(modern){
            val snapshot=RegionArchive.read(region)
            bounds=snapshot.bounds
            return snapshot.graph
        }
        // Preserve regions written by the previous verified APK.
        return ZipFile(region).use { zip ->
            val entry=zip.getEntry("manifest.json")?:error("Invalid legacy region")
            require(entry.size<=4096){"Invalid region metadata"}
            val meta=zip.getInputStream(entry).bufferedReader().use{JSONObject(it.readText())}
            val b=RegionBounds(meta.getDouble("south"),meta.getDouble("west"),meta.getDouble("north"),meta.getDouble("east"))
            val streets=zip.getEntry("streets.osm")?:error("Saved streets missing")
            require(streets.size in 1..RegionArchive.MAX_BYTES){"Invalid saved street size"}
            val graph=zip.getInputStream(streets).buffered().use{OsmStreets.read(it,b.south,b.west,b.north,b.east)}
            require(graph.points.isNotEmpty() && graph.ways.isNotEmpty()){"Saved streets unavailable"}
            bounds=b
            graph
        }
    }

    fun download(b:RegionBounds,cancellation:ScanCancellation,progress:(Long)->Unit):WalkingMap {
        val bbox=String.format(Locale.US,"%.6f,%.6f,%.6f,%.6f",b.south,b.west,b.north,b.east)
        val query="[out:xml][timeout:15];way[highway]("+bbox+");(._;>;);out body;"
        val connection=URL("https://overpass-api.de/api/interpreter?data="+URLEncoder.encode(query,"UTF-8")).openConnection() as HttpURLConnection
        val raw=File(dir,"streets.partial")
        val partial=File(dir,"region.partial")
        try {
            cancellation.attach(connection)
            connection.connectTimeout=10000;connection.readTimeout=20000
            connection.setRequestProperty("User-Agent","HVPS-Pilot/0.1.2 (Android; selected OSM region)")
            require(connection.responseCode==200){"Street service returned HTTP "+connection.responseCode}
            var bytes=0L;var lastReport=0L
            connection.inputStream.use{input->raw.outputStream().use{out->
                val buffer=ByteArray(16384)
                while(true){
                    cancellation.check()
                    val n=input.read(buffer);if(n<0)break
                    bytes+=n
                    require(bytes<=RegionArchive.MAX_BYTES && bytes*2+region.length()<40_000_000){"Select a smaller map area"}
                    out.write(buffer,0,n)
                    if(bytes-lastReport>=131072){progress(bytes);lastReport=bytes}
                }
            }}
            cancellation.check()
            val graph=raw.inputStream().buffered().use{OsmStreets.read(it,b.south,b.west,b.north,b.east)}
            require(graph.points.isNotEmpty() && graph.ways.isNotEmpty()){"No mapped streets in selected area"}
            RegionArchive.prepare(raw,partial,b)
            RegionArchive.read(partial)
            cancellation.check()
            Os.rename(partial.absolutePath,region.absolutePath)
            bounds=b
            return graph
        } finally {
            connection.disconnect();partial.delete();raw.delete()
        }
    }
}