package bd.hvps.app

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.*
import android.location.*
import android.os.*
import android.view.*
import android.widget.*
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.*

class MainActivity:Activity(),LocationListener,SensorEventListener {
    private val prefs by lazy {getSharedPreferences("pilot",MODE_PRIVATE)}
    private val locations by lazy {getSystemService(LOCATION_SERVICE) as LocationManager}
    private val sensors by lazy {getSystemService(SENSOR_SERVICE) as SensorManager}
    private val regions by lazy {Regions(filesDir)}
    private val worker=Executors.newSingleThreadExecutor()
    private val dataWorker=Executors.newSingleThreadExecutor()
    private val scanWorker=Executors.newSingleThreadExecutor()
    private val trackingWorker=Executors.newSingleThreadExecutor()
    private val handler=Handler(Looper.getMainLooper())
    private lateinit var root:FrameLayout
    private lateinit var map:StreetView
    private lateinit var bar:LinearLayout
    private lateinit var notice:TextView
    private lateinit var detail:TextView
    private lateinit var arrow:TextView
    private lateinit var panel:LinearLayout
    private lateinit var visualLine:TextView
    private var scanButton:Button?=null
    private var camera:CameraPreview?=null
    private var full=false;@Volatile private var active=false
    private var fix:Point?=null;private var accuracy:Double?=null
    private var lastGps:Location?=null
    private var elapsed=0L;private var utc=0L;private var source="gps"
    private var destination:Point?=null;private var route:List<Point> = emptyList();private var next=0
    private var anchorAt=0L
    private var lowPower=false
    private var heading:Double?=null;private var headingAt=0L
    private var alert="";private var alertUntil=0L
    private var address="";private var scanning=false;private var loading=false
    private var share:JSONObject?=null;private var sending=false;private var lastSent=0L;private var creating=false
    private var gpsAssisted=true
    private var visual:VisualResult?=null
    private var visualStatus="Ready to scan"
    private var scanStarted=0L
    private var scanGeneration=0
    private var scanCancellation:ScanCancellation?=null
    private var scanFuture:Future<*>?=null
    private val tracker=RelativeTracker()
    private val trackingBusy=AtomicBoolean(false)
    private var trackingGeneration=0
    private var processedGeneration=-1
    private var relative:RelativeTracker.Estimate?=null
    private var gyroAt=0L
    private var orientationMatrix=FloatArray(9)
    private var acceleration=0.0
    private var accelerationAt=0L
    private var stepAt=0L
    private var cornerX=0;private var cornerY=1
    private val cyan=0xff67f5e5.toInt()
    private val tick=object:Runnable{override fun run(){if(active){render();publishPosition();handler.postDelayed(this,1000)}}}
    private fun dp(n:Int)=(n*resources.displayMetrics.density).roundToInt()
    private fun now()=SystemClock.elapsedRealtime()
    private fun has(p:String)=checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED
    private fun bg(color:Int)=GradientDrawable().apply{setColor(color);cornerRadius=dp(14).toFloat()}
    private fun label(size:Int)=TextView(this).apply{setTextColor(Color.WHITE);textSize=size.toFloat();setPadding(dp(9),dp(3),dp(9),dp(3))}
    private fun button(name:String,click:()->Unit)=Button(this).apply{text=name;isAllCaps=false;setTextColor(Color.WHITE);textSize=14f;minHeight=dp(48);minimumHeight=dp(48);setOnClickListener{click()}}
    private fun speak(msg:String){alert=msg;alertUntil=now()+6000;render()}
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        root=FrameLayout(this);root.setBackgroundColor(0xff101921.toInt());setContentView(root)
        root.setOnApplyWindowInsetsListener{v,i->v.setPadding(i.systemWindowInsetLeft,i.systemWindowInsetTop,i.systemWindowInsetRight,i.systemWindowInsetBottom);i}
        map=StreetView(this);map.contentDescription="Minimap. Tap to expand or drag to a corner."
        cornerX=prefs.getInt("cornerX",0);cornerY=prefs.getInt("cornerY",1)
        val latitude=prefs.getString("destLat",null)?.toDoubleOrNull()
        val longitude=prefs.getString("destLon",null)?.toDoubleOrNull()
        if(latitude!=null && longitude!=null)destination=Point(latitude,longitude)
        prefs.getString("share",null)?.let{runCatching{share=JSONObject(it)}}
        lowPower=prefs.getBoolean("lowPower",false)
        gpsAssisted=prefs.getBoolean("gpsAssisted",true)
        val savedLat=prefs.getString("regionLat",null)?.toDoubleOrNull()
        val savedLon=prefs.getString("regionLon",null)?.toDoubleOrNull()
        if(savedLat!=null && savedLon!=null)map.center=Point(savedLat,savedLon)
        full=state?.getBoolean("full")?:false
        showLayout()
        dataWorker.execute{runCatching{regions.restore()}.onSuccess{g->runOnUiThread{if(!isDestroyed&&g!=null){map.graph=g;map.regionBounds=regions.bounds;if(fix==null)regions.bounds?.let{map.center=it.center};recalculate();map.invalidate()}}}.onFailure{runOnUiThread{speak("Saved map could not be opened")}}}
        if(!prefs.getBoolean("asked",false)){prefs.edit().putBoolean("asked",true).apply();permissions()}
    }
    private fun permissions(){requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.CAMERA),10)}
    override fun onRequestPermissionsResult(code:Int,p:Array<out String>,g:IntArray){super.onRequestPermissionsResult(code,p,g);if(!has(Manifest.permission.CAMERA))full=true;showLayout();if(active)listen()}
    override fun onSaveInstanceState(b:Bundle){super.onSaveInstanceState(b);b.putBoolean("full",full)}
    override fun onResume(){super.onResume();active=true;if(!has(Manifest.permission.ACCESS_COARSE_LOCATION)){lastGps=null;if(source!="visual_vicinity"){fix=null;map.fix=null}};if(!has(Manifest.permission.CAMERA))full=true;showLayout();listen();handler.post(tick)}
    override fun onPause(){active=false;cancelScan(false);trackingGeneration++;relative=null;handler.removeCallbacks(tick);locations.removeUpdates(this);sensors.unregisterListener(this);camera?.release();super.onPause()}
    override fun onDestroy(){map.close();worker.shutdown();dataWorker.shutdown();scanWorker.shutdownNow();trackingWorker.shutdownNow();super.onDestroy()}
    @Suppress("DEPRECATION")
    override fun onBackPressed(){if(full && has(Manifest.permission.CAMERA)){full=false;showLayout()}else super.onBackPressed()}
    private fun listen(){
        locations.removeUpdates(this);sensors.unregisterListener(this)
        for(provider in listOf(LocationManager.NETWORK_PROVIDER,LocationManager.GPS_PROVIDER)){
            try{if(locations.isProviderEnabled(provider))locations.requestLocationUpdates(provider,if(lowPower)4000L else 1500L,1f,this)}catch(_:SecurityException){}catch(_:IllegalArgumentException){}
        }
        listOf(Sensor.TYPE_GYROSCOPE,Sensor.TYPE_ACCELEROMETER).forEach{type->
            sensors.getDefaultSensor(type)?.let{sensors.registerListener(this,it,SensorManager.SENSOR_DELAY_GAME)}
        }
        sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let{sensors.registerListener(this,it,if(lowPower)SensorManager.SENSOR_DELAY_NORMAL else SensorManager.SENSOR_DELAY_UI)}
        if(Build.VERSION.SDK_INT<29 || has(Manifest.permission.ACTIVITY_RECOGNITION)){
            sensors.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)?.let{sensors.registerListener(this,it,SensorManager.SENSOR_DELAY_NORMAL)}
        }
    }
    override fun onLocationChanged(l:Location){
        if(!active || !has(Manifest.permission.ACCESS_COARSE_LOCATION))return
        val age=now()-l.elapsedRealtimeNanos/1000000
        if(age !in 0..30000 || (lastGps?.elapsedRealtimeNanos ?: 0)>l.elapsedRealtimeNanos)return
        val previous=lastGps
        if(previous!=null && l.hasAccuracy() && l.accuracy>20){
            val dt=(l.elapsedRealtimeNanos-previous.elapsedRealtimeNanos)/1e9
            if(dt>0 && dt<30 && previous.distanceTo(l)>15*dt+previous.accuracy+l.accuracy){speak("GPS jump rejected. Waiting for a stable fix.");return}
        }
        lastGps=l
        if(source=="visual_vicinity" && now()-elapsed<12000 && (accuracy?:1e6)<(if(l.hasAccuracy())l.accuracy.toDouble() else 1e6))return
        position(Point(l.latitude,l.longitude),if(l.hasAccuracy())l.accuracy.toDouble() else null,"gps",l.time,l.elapsedRealtimeNanos/1000000)
    }
    override fun onProviderDisabled(p:String){render()}
    override fun onProviderEnabled(p:String){}
    @Deprecated("Platform legacy") override fun onStatusChanged(p:String?,s:Int,b:Bundle?){}
    override fun onAccuracyChanged(s:Sensor?,a:Int){if(s?.type==Sensor.TYPE_ROTATION_VECTOR && a==SensorManager.SENSOR_STATUS_UNRELIABLE){heading=null;render()}}
    override fun onSensorChanged(e:SensorEvent){
        if(!active)return
        if(e.sensor.type==Sensor.TYPE_ACCELEROMETER){
            acceleration=sqrt(e.values.sumOf{it.toDouble()*it})
            accelerationAt=e.timestamp
            return
        }
        if(e.sensor.type==Sensor.TYPE_GYROSCOPE){
            val dt=(e.timestamp-gyroAt)/1e9
            if(gyroAt>0 && dt>0 && dt<0.15 && heading!=null && now()-headingAt<2500){
                val worldYaw=orientationMatrix[6]*e.values[0]+orientationMatrix[7]*e.values[1]+orientationMatrix[8]*e.values[2]
                heading=(heading!!-Math.toDegrees(worldYaw*dt)+360)%360
                drawArrow()
            }
            gyroAt=e.timestamp
            return
        }
        if(e.sensor.type==Sensor.TYPE_STEP_DETECTOR){
            val sensorTime=e.timestamp/1000000
            if(sensorTime<=stepAt || now()-sensorTime !in 0..2000)return
            stepAt=sensorTime
            if(e.timestamp-accelerationAt in 0..1000000000 && (!acceleration.isFinite() || acceleration>40))return
            val q=fix?:return;val h=heading?:return;val t=now()
            if(relative?.quality=="lost")return
            if(t-anchorAt !in 5000..90000 || t-headingAt>2500 || (accuracy?:1000.0)>100 || e.values[0]<1)return
            val radians=Math.toRadians(h);val lat=q.lat+0.7*cos(radians)/111195
            val lon=q.lon+0.7*sin(radians)/(111195*cos(Math.toRadians(q.lat)).coerceAtLeast(0.02))
            position(Point(lat.coerceIn(-90.0,90.0),(lon+540)%360-180),(accuracy?:15.0)+0.7,"dead_reckoning",System.currentTimeMillis(),t)
            return
        }
        if(e.accuracy==SensorManager.SENSOR_STATUS_UNRELIABLE){heading=null;return}
        val r=FloatArray(9);SensorManager.getRotationMatrixFromVector(r,e.values)
        orientationMatrix=r
        val upright=hypot(r[2],r[5])>0.5
        val magnetic=Math.toDegrees(if(upright)atan2(-r[2].toDouble(),-r[5].toDouble()) else atan2(r[1].toDouble(),r[4].toDouble()))
        val loc=lastGps
        val decl=if(loc!=null)GeomagneticField(loc.latitude.toFloat(),loc.longitude.toFloat(),loc.altitude.toFloat(),System.currentTimeMillis()).declination else 0f
        val dir=(magnetic+decl+360)%360
        heading=heading?.let{(it+WalkingMap.relative(dir,it)*0.1+360)%360}?:dir
        headingAt=now();drawArrow()
    }
    private fun position(q:Point,acc:Double?,src:String,time:Long,mono:Long){
        if(src!="dead_reckoning")anchorAt=mono
        val first=fix==null;fix=q;accuracy=acc;source=src;utc=time;elapsed=mono
        if(!full || first && !prefs.contains("regionLat"))map.center=q
        if(route.isEmpty() && first)recalculate()
        if(next in 1 until route.size && WalkingMap.distance(q,route[next])+WalkingMap.distance(q,route[next-1])>
            WalkingMap.distance(route[next-1],route[next])+60)recalculate()
        while(next<route.size && WalkingMap.distance(q,route[next])<12)next++
        map.fix=q;map.invalidate();render()
    }
    private fun showLayout(){
        trackingGeneration++;relative=null
        camera?.release();camera=null;root.removeAllViews();map.translationX=0f;map.translationY=0f
        if(!full && active && has(Manifest.permission.CAMERA)){
            camera=CameraPreview(this,{msg->speak(msg)},::trackingFrame).apply{frameIntervalMs=if(lowPower)350 else 150}
            root.addView(camera,FrameLayout.LayoutParams(-1,-1))
        }
        map.full=full;map.destination=destination;map.route=route;map.fix=fix
        if(!full)fix?.let{map.center=it}
        map.onPick={select(it)}
        map.onExpand={full=true;showLayout()}
        map.onMove={dx,dy,done->
            map.translationX=dx;map.translationY=dy
            if(done){cornerX=if(map.x+map.width/2>root.width/2)1 else 0;cornerY=if(map.y+map.height/2>root.height/2)1 else 0
                prefs.edit().putInt("cornerX",cornerX).putInt("cornerY",cornerY).apply()
                map.translationX=0f;map.translationY=0f;map.layoutParams=miniParams()}
        }
        root.addView(map,if(full)FrameLayout.LayoutParams(-1,-1) else miniParams())
        arrow=label(56).apply{text="↑";gravity=Gravity.CENTER;setTextColor(cyan);typeface=Typeface.DEFAULT_BOLD;setShadowLayer(6f,0f,2f,Color.BLACK)}
        root.addView(arrow,FrameLayout.LayoutParams(dp(100),dp(100),Gravity.CENTER))
        bar=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;background=bg(0xeb15232b.toInt());setPadding(dp(6),dp(5),dp(6),dp(5))}
        notice=label(19).apply{typeface=Typeface.DEFAULT_BOLD};detail=label(12).apply{setTextColor(cyan)}
        visualLine=label(12).apply{setTextColor(0xffffc379.toInt());setOnClickListener{visualDetails()}}
        bar.addView(notice);bar.addView(detail);bar.addView(visualLine);root.addView(bar,FrameLayout.LayoutParams(-1,-2,Gravity.TOP).apply{setMargins(dp(10),dp(8),dp(10),0)})
        panel=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.END;background=bg(0xe51b2932.toInt())}
        if(full){panel.addView(button("Locate"){fix?.let{map.center=it;map.invalidate()}?:speak("Waiting for location")})
            panel.addView(button("Camera"){if(has(Manifest.permission.CAMERA)){full=false;showLayout()}else permissions()})}
        else {scanButton=button("Scan"){if(scanning)cancelScan(true) else scan()};panel.addView(scanButton)}
        panel.addView(button("Menu"){menu()})
        root.addView(panel,FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.RIGHT).apply{setMargins(0,0,dp(8),dp(8))})
        render()
    }
    private fun miniParams()=FrameLayout.LayoutParams(dp(164),dp(126),(if(cornerX==0)Gravity.LEFT else Gravity.RIGHT) or (if(cornerY==0)Gravity.TOP else Gravity.BOTTOM)).apply{
        setMargins(dp(10),dp(184),dp(10),dp(76))}
    private fun drawArrow(){
        if(!::arrow.isInitialized)return
        val q=fix;val target=route.getOrNull(next)?:destination;val h=heading
        val show=!full && q!=null && target!=null && h!=null && now()-headingAt<3000 && now()-elapsed<30000
        arrow.visibility=if(show)View.VISIBLE else View.GONE
        if(show)arrow.rotation=WalkingMap.relative(WalkingMap.bearing(q,target),h!!).toFloat()
    }
    private fun render(){
        if(!::notice.isInitialized || isDestroyed)return
        scanButton?.text=if(scanning)"Cancel scan" else "Scan"
        val q=fix;val dest=destination
        val meters=if(q!=null && dest!=null)remaining(q,dest).roundToInt() else null
        notice.text=when{
            now()<alertUntil->alert
            !has(Manifest.permission.ACCESS_COARSE_LOCATION) && gpsAssisted->"GPS permission unavailable"
            scanning->"Recognizing landmark · "+((now()-scanStarted)/1000)+"s"
            q==null && !gpsAssisted->"Visual-only positioning"
            q==null->"Finding location"
            now()-elapsed>30000->"Last known position"
            dest!=null && meters!=null && meters<=8->"Near destination · "+meters+" m"
            dest!=null->maneuver(q)?:(if(next>=route.size)"Direct bearing" else "Walking route")+" · "+meters+" m"
            full->"Hold map to mark destination"
            else->"Ready to navigate"
        }
        val age=if(q==null)"" else " · "+((now()-elapsed)/1000)+"s"
        val status=if(q==null)"No fix" else (when(source){"gps"->"GPS / network";"dead_reckoning"->"Step estimate (0.7 m stride)";else->"Visual vicinity"})+(accuracy?.let{" ±"+it.roundToInt()+" m"}?:"")+age
        val connected=(getSystemService(CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).activeNetwork!=null
        detail.text=listOf(status,if(!connected)"Offline" else "",if(share!=null)"Sharing" else "",address,if(destination!=null && (heading==null || now()-headingAt>3000))"Heading unavailable" else "").filter{it.isNotBlank()}.joinToString("  ·  ")
        val gps=freshGps()
        val gpsAccuracy=gps?.takeIf{it.hasAccuracy()}?.accuracy?.toDouble()
        val search=if(gpsAssisted && gps!=null)"GPS ±"+(gpsAccuracy?.roundToInt()?.toString()?:"?")+"m · start R="+VisualResult.radius(gpsAccuracy).roundToInt()+"m"
            else if(gpsAssisted)"GPS assist waiting" else "Visual only"
        val tracking=when{
            full->"Camera paused"
            relative==null->"Relative tracking initializing"
            now()-relative!!.timestamp>2000->"Relative tracking stale"
            relative!!.quality=="lost"->"Relative tracking lost"
            relative!!.quality=="initializing"->"Relative tracking initializing"
            else->"Relative flow "+relative!!.features+" points · scale unknown"
        }
        val serverReport=visual?.let{result->
            val values=ArrayList<String>()
            result.searchRadiusM?.let{values.add("R="+it.roundToInt()+" m")}
            result.candidateCount?.let{values.add(it.toString()+" candidates")}
            if(result.algorithmsExecuted.isNotEmpty()){
                val names=result.algorithmsExecuted.take(5).map{when(it){
                    "gps_adaptive_filter"->"GPS"
                    "sift_bfmatcher"->"SIFT/BF"
                    "geometric_verification"->"RANSAC"
                    "xfeat"->"XFeat"
                    "mixvpr"->"MixVPR"
                    else->it.take(20)
                }}
                values.add(names.joinToString(" + "))
            }
            if(values.isEmpty())"" else "\nLast result · "+values.joinToString(" · ")
        }.orEmpty()
        visualLine.text=search+"\n"+(if(scanning)"Matching · "+((now()-scanStarted)/1000)+"s" else visualStatus)+serverReport+"\n"+tracking
        drawArrow()
    }
    private fun maneuver(q:Point):String?{
        if(next<1 || next>=route.lastIndex || (accuracy?:1000.0)>30)return null
        val distance=WalkingMap.distance(q,route[next]);if(distance>55)return null
        val incoming=WalkingMap.bearing(route[next-1],route[next])
        val outgoing=WalkingMap.bearing(route[next],route[next+1])
        val angle=WalkingMap.relative(outgoing,incoming)
        if(abs(angle)<35 || abs(angle)>155)return null
        return (if(angle>0)"Bear right" else "Bear left")+" in "+distance.roundToInt()+" m"
    }
    private fun remaining(q:Point,d:Point):Double{
        if(next>=route.size)return WalkingMap.distance(q,d)
        var total=WalkingMap.distance(q,route[next]);for(i in next until route.lastIndex)total+=WalkingMap.distance(route[i],route[i+1])
        return total+WalkingMap.distance(route.last(),d)
    }
    private fun recalculate(){val q=fix;val d=destination
        route=if(q!=null && d!=null)map.graph?.route(q,d)?:emptyList() else emptyList()
        next=if(route.size>1 && q!=null && WalkingMap.distance(q,route[0])<12)1 else 0;map.route=route;map.invalidate()
    }
    private fun select(p:Point){destination=p;map.destination=p;address=""
        prefs.edit().putString("destLat",p.lat.toString()).putString("destLon",p.lon.toString()).apply()
        recalculate();speak(if(route.isEmpty())"Destination marked · direct bearing" else "Walking route ready")}
    private fun menu(){
        val actions=linkedMapOf<String,()->Unit>(
            "Online street map · MapLibre" to {onlineMap()},
            "Preload area around map center" to {preload()},
            "Manage offline region" to {offlineRegion()},
            "Set destination by coordinates" to {input("Destination","Latitude, longitude",""){s->val v=s.split(',');require(v.size==2);select(Point(v[0].trim().toDouble(),v[1].trim().toDouble()))}},
            "Clear destination" to {destination=null;map.destination=null;address="";prefs.edit().remove("destLat").remove("destLon").apply();recalculate();render()},
            "Look up landmark address" to {lookup()},
            "Localization settings" to {localizationSettings()},
            "Last visual result" to {visualDetails()},
            "Backend address" to {input("Backend address","HTTPS origin or LAN http://192.168.x.x:port",prefs.getString("api","").orEmpty()){s->
                require(share==null && !creating && !scanning){"Stop sharing and finish the scan before changing server"};PilotApi(s);prefs.edit().putString("api",s.trim().trimEnd('/')).apply();speak("Backend saved")}},
            (if(share==null)"Start live sharing" else "Manage live sharing") to {sharing()},
            (if(lowPower)"Low power · on" else "Low power · off") to {lowPower=!lowPower;prefs.edit().putBoolean("lowPower",lowPower).apply();listen();speak(if(lowPower)"Low power enabled" else "Standard performance")},
            "Enable step tracking" to {if(sensors.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)==null)speak("Step detector unavailable")
                else if(Build.VERSION.SDK_INT>=29 && !has(Manifest.permission.ACTIVITY_RECOGNITION))requestPermissions(arrayOf(Manifest.permission.ACTIVITY_RECOGNITION),11)
                else speak("Step tracking available · assumed stride 0.7 m")},
            "Permissions" to {permissions()},
            "Check backend connection" to {checkBackend()},
            "Compass guidance" to {speak("Move phone in a figure eight away from metal")})
        AlertDialog.Builder(this).setTitle("Navigation menu").setItems(actions.keys.toTypedArray()){_,i->actions.values.elementAt(i)()}.show()
    }
    private fun input(title:String,hint:String,value:String,save:(String)->Unit){
        val field=EditText(this).apply{this.hint=hint;setSingleLine();setText(value)}
        AlertDialog.Builder(this).setTitle(title).setView(field).setNegativeButton("Cancel",null).setPositiveButton("Save"){_,_->runCatching{save(field.text.toString())}.onFailure{speak(it.message?:"Invalid input")}}.show()
    }
    private fun api():PilotApi?{val s=prefs.getString("api","").orEmpty();if(s.isBlank()){speak("Set backend address in Menu");return null};return PilotApi(s)}
    private fun <T> job(task:()->T,done:(Result<T>)->Unit){
        worker.execute{val result=runCatching(task);runOnUiThread{if(!isDestroyed)runCatching{done(result)}.onFailure{speak(it.message?:"Service error")}}}
    }
    private fun offlineRegion(){
        val size=regions.bytes()/1024
        AlertDialog.Builder(this).setTitle("Saved street region").setMessage("$size KB stored. Streets and walking graph remain available offline within the selected bounds.")
            .setNegativeButton("Close",null).setPositiveButton("Remove"){_,_->
                if(loading)speak("Wait for the current download") else dataWorker.execute{
                    val result=runCatching{regions.clear()}
                    runOnUiThread{if(!isDestroyed)result.onSuccess{
                        map.graph=null;map.regionBounds=null
                        prefs.edit().remove("regionLat").remove("regionLon").apply()
                        recalculate();speak("Saved region removed")
                    }.onFailure{speak("Could not remove saved region")}}
                }
            }.show()
    }
    private fun preload(){
        if(loading){speak("Map download in progress");return}
        val center=map.center
        AlertDialog.Builder(this).setTitle("Save this region?").setMessage("Download streets within roughly 300 m of the map center from OpenStreetMap. Replaces the saved region ("+regions.bytes()/1024+" KB). Includes offline walking routes.")
            .setNegativeButton("Cancel",null).setPositiveButton("Download"){_,_->loading=true;speak("Downloading streets…")
                dataWorker.execute{val result=runCatching{regions.download(center){bytes->runOnUiThread{speak("Downloading · "+bytes/1024+" KB")}}}
                    runOnUiThread{loading=false;if(!isDestroyed)result.onSuccess{map.graph=it;map.regionBounds=regions.bounds;prefs.edit().putString("regionLat",center.lat.toString()).putString("regionLon",center.lon.toString()).apply();recalculate();speak("Region ready · "+regions.bytes()/1024+" KB")}.onFailure{speak(it.message?:"Download failed")}}}
            }.show()
    }
    private fun checkBackend(){
        val api=runCatching{api()}.getOrElse{speak(it.message?:"Invalid server");null}?:return
        speak("Connecting to recognition service")
        job({api.request("/health")}){r->r.onSuccess{j->
            speak(if(j.optBoolean("datasetReady",false))"Backend connected. Reference dataset ready."
                else "Backend connected. Reference coverage may be unavailable.")
        }.onFailure{speak("Backend unavailable. Check the address and Wi-Fi.")}}
    }

    private fun freshGps():Location? = lastGps?.takeIf{
        has(Manifest.permission.ACCESS_COARSE_LOCATION) &&
            now()-it.elapsedRealtimeNanos/1000000 in 0..30000
    }

    private fun localizationSettings(){
        val content=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(8))}
        val toggle=Switch(this).apply{
            text="GPS-assisted recognition"
            isChecked=gpsAssisted
            minHeight=dp(48)
            setOnCheckedChangeListener{_,value->
                cancelScan(false)
                gpsAssisted=value
                prefs.edit().putBoolean("gpsAssisted",value).apply()
                visualStatus=if(value)"GPS assistance enabled" else "Visual-only mode"
                render()
            }
        }
        content.addView(toggle)
        content.addView(label(14).apply{
            text="Search radius starts at max(100 m, twice GPS accuracy). The server may expand the search. Visual-only mode sends no GPS coordinates."
        })
        AlertDialog.Builder(this).setTitle("Recognition settings").setView(content).setPositiveButton("Done",null).show()
    }

    private fun visualDetails(){
        val result=visual
        val text=if(result==null)visualStatus else buildString{
            append(result.decision.name).append("\n").append(result.summary)
            append("\nAlgorithms executed: ").append(if(result.algorithmsExecuted.isEmpty())"Not reported by server" else result.algorithmsExecuted.joinToString(", "))
            result.landmarkId?.let{append("\nLandmark: ").append(result.label?:it).append(" (").append(it).append(")")}
            result.latencyMs?.let{append("\nServer processing: ").append(it.roundToInt()).append(" ms")}
            if(result.unavailableModels.isNotEmpty())append("\nUnavailable models: ").append(result.unavailableModels.joinToString(", "))
            result.rejectionReason?.let{append("\nReason: ").append(it)}
            result.vicinity?.let{append("\nReference vicinity: ").append(String.format(Locale.US,"%.6f, %.6f",it.lat,it.lon))}
            result.uncertaintyM?.let{append("\nEstimated vicinity uncertainty: ±").append(it.roundToInt()).append(" m")}
            result.candidateCount?.let{append("\nCandidates evaluated: ").append(it)}
            result.searchRadiusM?.let{append("\nServer search radius: ").append(it.roundToInt()).append(" m")}
            append("\nReference coordinates describe landmark vicinity. Camera pose and metric scale remain unverified.")
        }
        AlertDialog.Builder(this).setTitle("Visual positioning").setMessage(text)
            .setPositiveButton("Retry"){_,_->if(full){full=false;showLayout()};scan()}
            .setNegativeButton("Close",null).show()
    }

    private fun cancelScan(feedback:Boolean){
        if(!scanning)return
        scanGeneration++
        scanCancellation?.cancel()
        scanCancellation=null
        scanFuture?.cancel(true)
        scanFuture=null
        scanning=false
        visualStatus="Scan cancelled"
        if(feedback)speak("Scan cancelled") else render()
    }

    private fun scan(){
        if(scanning)return
        val api=runCatching{api()}.getOrElse{speak(it.message?:"Invalid backend address");null}?:return
        if(camera==null){speak("Open the camera before scanning");return}
        val generation=++scanGeneration
        val cancellation=ScanCancellation()
        scanCancellation=cancellation
        scanStarted=now()
        scanning=true
        visualStatus="Capturing image"
        render()
        val captured=camera?.capture{image->
            if(generation==scanGeneration && active){
                val gps=if(gpsAssisted)freshGps() else null
                val point=gps?.let{Point(it.latitude,it.longitude)}
                val gpsAccuracy=gps?.takeIf{it.hasAccuracy()}?.accuracy?.toDouble()
                val assisted=gpsAssisted
                val capturedAt=now()
                visualStatus="Uploading image"
                render()
                scanFuture=scanWorker.submit{
                    val response=runCatching{
                        cancellation.check()
                        val compressed=CameraPreview.compress(image)
                        api.localize(compressed,point,gpsAccuracy,assisted,cancellation)
                    }
                    runOnUiThread{
                        if(generation==scanGeneration && active && !isDestroyed){
                            scanning=false
                            scanCancellation=null
                            scanFuture=null
                            response.onSuccess{json->
                                runCatching{VisualResult.parse(json)}.onSuccess{parsed->
                                    val conflict=assisted && point!=null && parsed.vicinity!=null &&
                                        WalkingMap.distance(point,parsed.vicinity)>VisualResult.radius(gpsAccuracy)+(parsed.uncertaintyM?:0.0)
                                    val result=if(conflict)parsed.copy(decision=VisualDecision.GPS_CONFLICT,vicinity=null,
                                        summary="GPS conflicts with landmark vicinity. Position unchanged.") else parsed
                                    visual=result
                                    visualStatus=result.summary
                                    map.landmark=result.vicinity
                                    map.landmarkUncertainty=result.uncertaintyM
                                    map.invalidate()
                                    if(result.decision==VisualDecision.MATCHED){
                                        visualStatus="Recognized "+result.landmarkId+" · vicinity ±"+result.uncertaintyM?.roundToInt()+" m"
                                        // Keep the GPS estimate. A landmark coordinate cannot establish camera position.
                                        if(fix==null)result.vicinity?.let{map.center=it}
                                        address="Near "+(result.label?:result.landmarkId)+" (visual reference)"
                                    }
                                    speak(result.summary)
                                    if(now()-capturedAt>30000)visualStatus+=" · old capture"
                                }.onFailure{visualStatus="Invalid recognition response";speak(visualStatus)}
                            }.onFailure{e->
                                visualStatus=if(e is ServiceException)e.message.orEmpty() else "Backend unavailable. Check the connection and retry."
                                speak(visualStatus)
                            }
                            render()
                        }
                    }
                }
            }
        }?:false
        if(captured)handler.postDelayed({
            if(scanning && generation==scanGeneration && scanFuture==null){
                cancelScan(false);speak("Camera capture timed out. Retry.")
            }
        },8000)
        if(!captured){
            scanning=false
            scanCancellation=null
            visualStatus="Camera capture unavailable"
            speak(visualStatus)
        }
    }

    private fun trackingFrame(gray:ByteArray,width:Int,height:Int,timestamp:Long){
        if(!active || full || !trackingBusy.compareAndSet(false,true))return
        val generation=trackingGeneration
        trackingWorker.execute{
            try{
                if(processedGeneration!=generation){tracker.reset();processedGeneration=generation}
                val result=tracker.push(gray,width,height,timestamp)
                runOnUiThread{
                    if(active && generation==trackingGeneration && !isDestroyed)relative=result
                }
            } finally {trackingBusy.set(false)}
        }
    }
    private fun lookup(){val q=destination?:fix?:return speak("Select a destination or wait for GPS")
        val api=api()?:return
        val selected=destination
        job({api.request("/v1/address?lat="+q.lat+"&lon="+q.lon)}){r->if(destination===selected && (selected!=null || fix?.let{WalkingMap.distance(q,it)<25}==true)){val j=r.getOrThrow();address=if(j.optString("status")=="ok")"Approx. "+j.getString("label") else "No known landmark";render()}}
    }
    private fun sharing(){
        val api=api()?:return;val s=share
        if(s!=null){AlertDialog.Builder(this).setTitle("Live location").setMessage("Session expires "+s.optString("expiresAt"))
            .setPositiveButton("Send link"){_,_->val link=s.getString("viewerUrl")
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,link),"Share viewer link"))}
            .setNegativeButton("Revoke"){_,_->job({api.request("/v1/shares/"+android.net.Uri.encode(s.getString("id")),"DELETE",token=s.getString("writeToken"))}){r->r.getOrThrow();setShare(null);speak("Sharing stopped")}}.setNeutralButton("Close",null).show();return}
        if(creating)return
        AlertDialog.Builder(this).setTitle("Share live location?").setMessage("While HVPS is open, send your position and accuracy to the configured server. Anyone with the viewer link can follow until it expires or you revoke it.")
            .setNegativeButton("Cancel",null).setPositiveButton("Start"){_,_->creating=true
                job({api.request("/v1/shares","POST","{}".toByteArray())}){r->creating=false;val j=r.getOrThrow()
                    require(j.getString("writeToken").isNotBlank() && j.getString("id").isNotBlank())
                    val url=java.net.URI(api.base+"/").resolve(j.getString("viewerUrl"));val origin=java.net.URI(api.base)
                    require(url.scheme==origin.scheme && url.authority==origin.authority){"Unexpected viewer origin"}
                    j.put("viewerUrl",url.toString());setShare(j);speak("Sharing active · Menu to send link")}}
            .show()
    }
    private fun setShare(value:JSONObject?){share=value;prefs.edit().putString("share",value?.toString()).apply();render()}
    private fun publishPosition(){
        val session=share?:return
        val expiry=session.optString("expiresAt")

        // Parse in UTC on devices regardless of their local timezone.
        val parser=SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss",Locale.US).apply{timeZone=TimeZone.getTimeZone("UTC")}
        val end=runCatching{parser.parse(expiry.take(19))?.time}.getOrNull()
        if(end!=null && System.currentTimeMillis()>=end){setShare(null);speak("Sharing expired");return}
        val q=fix?:return;if(!active || sending || now()-lastSent<5000 || now()-elapsed>30000)return
        val api=api()?:return;val stamp=SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",Locale.US).apply{timeZone=TimeZone.getTimeZone("UTC")}.format(Date(utc))
        val body=JSONObject().put("lat",q.lat).put("lon",q.lon).put("source",source).put("timestamp",stamp).put("accuracyMeters",accuracy?:JSONObject.NULL).toString().toByteArray()
        lastSent=now();sending=true
        job({check(active){"App paused"};api.request("/v1/shares/"+android.net.Uri.encode(session.getString("id"))+"/position","PUT",body,token=session.getString("writeToken"))}){r->sending=false;if(share===session)r.exceptionOrNull()?.let{speak("Share update failed · check server")}}
    }
    private fun onlineMap(){OnlineMap.open(this,map.center,fix,destination,route){p->map.center=p;select(p)}}
}
