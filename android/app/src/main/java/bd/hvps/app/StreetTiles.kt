package bd.hvps.app

import android.content.Context
import android.graphics.*
import android.net.http.HttpResponseCache
import android.os.*
import android.util.LruCache
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.*

/** Standard OSM tiles are requested only for the visible viewport. Region downloads use raw OSM data. */
class StreetTiles(private val context:Context,private val redraw:()->Unit) {
    private val memory=object:LruCache<String,Bitmap>(16*1024*1024){override fun sizeOf(key:String,value:Bitmap)=value.byteCount}
    private val pending=mutableSetOf<String>()
    private val retry=android.util.LruCache<String,Long>(128)
    private val io=Executors.newFixedThreadPool(3)
    private val main=Handler(Looper.getMainLooper())
    private val paint=Paint(Paint.FILTER_BITMAP_FLAG)
    private var closed=false
    @Volatile private var visible:Set<String> = emptySet()
    init{runCatching{if(HttpResponseCache.getInstalled()==null)HttpResponseCache.install(File(context.cacheDir,"visible-streets"),8L*1024*1024)}}
    fun close(){closed=true;visible=emptySet();io.shutdownNow()}
    fun draw(canvas:Canvas,center:Point,metersPerPixel:Double,w:Int,h:Int):Boolean{
        if(closed || w==0 || h==0)return false
        val cosLat=cos(Math.toRadians(center.lat.coerceIn(-85.0,85.0)))
        val z=(ln(156543.034*cosLat/metersPerPixel)/ln(2.0)).roundToInt().coerceIn(1,19)
        val n=1 shl z
        val tile=40075016.686*cosLat/n/metersPerPixel
        val cx=(center.lon+180)/360*n
        val rad=Math.toRadians(center.lat.coerceIn(-85.0,85.0))
        val cy=(1-ln(tan(rad)+1/cos(rad))/Math.PI)/2*n
        val keys=mutableSetOf<String>();val missing=mutableListOf<String>()
        var drawn=false
        for(y in max(0,floor(cy-h/2/tile).toInt())..min(n-1,floor(cy+h/2/tile).toInt())){
            for(x in floor(cx-w/2/tile).toInt()..floor(cx+w/2/tile).toInt()){
                val key=z.toString()+"/"+((x%n+n)%n)+"/"+y
                keys.add(key)
                val bitmap=memory.get(key)
                if(bitmap==null){missing.add(key);continue}
                val left=(w/2+(x-cx)*tile).toFloat();val top=(h/2+(y-cy)*tile).toFloat()
                canvas.drawBitmap(bitmap,null,RectF(left,top,left+tile.toFloat()+0.5f,top+tile.toFloat()+0.5f),paint);drawn=true
            }
        }
        visible=keys
        for(key in missing){if(pending.size>=8)break
            if(key in pending || (retry.get(key)?:0)>SystemClock.elapsedRealtime())continue
            pending.add(key)
            io.execute{
                val image=if(key !in visible)null else try{
                    val conn=URL("https://tile.openstreetmap.org/"+key+".png").openConnection() as HttpURLConnection
                    try{conn.setRequestProperty("User-Agent","HVPS-Pilot/0.1 (bd.hvps.app; Android)")
                        conn.connectTimeout=4000;conn.readTimeout=5000
                        val code=conn.responseCode
                        if(code==200)conn.inputStream.use{BitmapFactory.decodeStream(it)}
                        else{DebugLog.add("TILE","HTTP $code for $key");null}
                    }finally{conn.disconnect()}
                }catch(e:Exception){DebugLog.error("TILE","Failed $key",e);null}
                main.post{pending.remove(key);if(!closed){
                    if(image!=null)memory.put(key,image) else if(key in visible)retry.put(key,SystemClock.elapsedRealtime()+60000)
                    redraw()
                }}
            }
        }
        return drawn
    }
}
