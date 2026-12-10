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
    private lateinit var arrow:DirectionView
    private lateinit var panel:LinearLayout
    private lateinit var visualLine:TextView
    private var scanButton:Button?=null
    private var zoomControls:LinearLayout?=null
    private lateinit var trackingLabel:TextView
    private lateinit var progress:ProgressBar
    private lateinit var retryButton:Button
    private lateinit var navCard:LinearLayout
    private lateinit var destinationTitle:TextView
    private lateinit var destinationDetail:TextView
    private lateinit var navAction:Button
    private var navigating=false
    private var lastRouteAt=0L
    private var lastRouteOrigin:Point?=null
    private var downloadCancellation:ScanCancellation?=null
    private var downloadBytes=0L
    private var downloadWasCancelled=false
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
    @Volatile private var share:JSONObject?=null;private var sending=false;private var lastSent=0L;private var creating=false
    private var gpsAssisted=true
    private var searchRadiusM=100.0
    private var adaptiveRadius=true
    private var altRoutes:List<List<Point>> = emptyList()
    private var altRouteIndex=0
    private var visual:VisualResult?=null
    private var visualStatus="Ready to scan"
    private var recognitionNeedsRetry=false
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
    private fun button(name:String,click:()->Unit)=Button(this).apply{
        text=name;isAllCaps=false;setTextColor(Color.WHITE);textSize=13f
        minHeight=dp(48);minimumHeight=dp(48);minWidth=0;minimumWidth=0
        typeface=Typeface.DEFAULT_BOLD;stateListAnimator=null
        background=android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x4464f4dd),
            bg(0xf0243540.toInt()),null)
        setPadding(dp(8),dp(4),dp(8),dp(4));setOnClickListener{click()}
    }
    private fun speak(msg:String){alert=msg;alertUntil=now()+6000;render()}
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        root=FrameLayout(this);root.setBackgroundColor(0xff101921.toInt());setContentView(root)
        root.setOnApplyWindowInsetsListener{v,i->v.setPadding(i.systemWindowInsetLeft,i.systemWindowInsetTop,i.systemWindowInsetRight,i.systemWindowInsetBottom);i}
        map=StreetView(this);map.contentDescription="Minimap. Tap to expand or drag to a corner."
        cornerX=prefs.getInt("cornerX",0);cornerY=prefs.getInt("cornerY",1)
        val latitude=prefs.getString("destLat",null)?.toDoubleOrNull()
        val longitude=prefs.getString("destLon",null)?.toDoubleOrNull()
        if(latitude!=null && longitude!=null)destination=runCatching{Point(latitude,longitude)}.getOrNull()
        navigating=destination!=null && prefs.getBoolean("navigating",false)
        prefs.getString("share",null)?.let{runCatching{share=JSONObject(it)}}
        lowPower=prefs.getBoolean("lowPower",false)
        gpsAssisted=prefs.getBoolean("gpsAssisted",true)
        searchRadiusM=prefs.getFloat("searchRadiusM",100f).toDouble()
        adaptiveRadius=prefs.getBoolean("adaptiveRadius",true)
        val savedLat=prefs.getString("regionLat",null)?.toDoubleOrNull()
        val savedLon=prefs.getString("regionLon",null)?.toDoubleOrNull()
        if(savedLat!=null && savedLon!=null)map.center=Point(savedLat,savedLon)
        full=state?.getBoolean("full")?:false
        showLayout()
        dataWorker.execute{runCatching{regions.restore()}.onSuccess{g->runOnUiThread{if(!isDestroyed&&g!=null){map.graph=g;map.regionBounds=regions.bounds;if(fix==null)regions.bounds?.let{map.center=it.center};recalculate();map.invalidate()}}}.onFailure{runOnUiThread{speak("Saved map could not be opened")}}}
        if(!prefs.getBoolean("asked",false))permissions()
    }
    private fun permissions(){
        val required=arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.CAMERA)
        val missing=required.filter{!has(it)}
        if(missing.isEmpty()){speak("Camera and location permissions are enabled");return}
        val previous=prefs.getBoolean("asked",false)
        prefs.edit().putBoolean("asked",true).apply()
        if(previous && missing.all{!shouldShowRequestPermissionRationale(it)}){
            AlertDialog.Builder(this).setTitle("App permissions")
                .setMessage("Enable camera and location in Android app settings to use the complete camera navigation view.")
                .setNegativeButton("Keep current access",null)
                .setPositiveButton("Open settings"){_,_->startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:$packageName")))}
                .show()
        }else requestPermissions(required,10)
    }
    override fun onRequestPermissionsResult(code:Int,p:Array<out String>,g:IntArray){super.onRequestPermissionsResult(code,p,g);if(!has(Manifest.permission.CAMERA))full=true;showLayout();if(active)listen()}
    override fun onSaveInstanceState(b:Bundle){super.onSaveInstanceState(b);b.putBoolean("full",full)}
    override fun onResume(){super.onResume();active=true;if(!has(Manifest.permission.ACCESS_COARSE_LOCATION)){lastGps=null;if(source!="visual_vicinity"){fix=null;map.fix=null}};if(!has(Manifest.permission.CAMERA))full=true;showLayout();listen();handler.post(tick)}
    override fun onPause(){active=false;cancelScan(false);if(loading)downloadWasCancelled=true;downloadCancellation?.cancel();trackingGeneration++;relative=null;handler.removeCallbacks(tick);locations.removeUpdates(this);sensors.unregisterListener(this);camera?.release();super.onPause()}
    override fun onDestroy(){map.close();worker.shutdown();dataWorker.shutdown();scanWorker.shutdownNow();trackingWorker.shutdownNow();super.onDestroy()}
    @Suppress("DEPRECATION")
    override fun onBackPressed(){if(full && has(Manifest.permission.CAMERA)){full=false;showLayout()}else super.onBackPressed()}
    private fun listen(){
        locations.removeUpdates(this);sensors.unregisterListener(this)
        for(provider in listOf(LocationManager.NETWORK_PROVIDER,LocationManager.GPS_PROVIDER)){
            try{if(locations.isProviderEnabled(provider))locations.requestLocationUpdates(provider,if(lowPower)4000L else 1500L,1f,this)}catch(_:SecurityException){}catch(_:IllegalArgumentException){}
        }
        listOf(Sensor.TYPE_GYROSCOPE,Sensor.TYPE_ACCELEROMETER).forEach{type->
            sensors.getDefaultSensor(type)?.let{sensors.registerListener(this,it,if(lowPower)SensorManager.SENSOR_DELAY_UI else SensorManager.SENSOR_DELAY_GAME)}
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
            if(t-anchorAt !in 5000..90000 || t-headingAt>2500 || (accuracy?:1000.0)>100 || e.values[0]<1)return
            val radians=Math.toRadians(h);val lat=q.lat+0.7*cos(radians)/111195
            val lon=q.lon+0.7*sin(radians)/(111195*cos(Math.toRadians(q.lat)).coerceAtLeast(0.02))
            position(Point(lat.coerceIn(-90.0,90.0),(lon+540)%360-180),(accuracy?:15.0)+(if(relative?.quality=="lost")1.0 else 0.7),"dead_reckoning",System.currentTimeMillis(),t)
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
        if((acc?:1000.0)<=50 && now()-lastRouteAt>5000 && next in 1 until route.size && WalkingMap.distance(q,route[next])+WalkingMap.distance(q,route[next-1])>
            WalkingMap.distance(route[next-1],route[next])+60)recalculate()
        next=Guidance.advance(q,route,next,acc)
        if(navigating && route.isEmpty() && now()-lastRouteAt>5000 && (lastRouteOrigin?.let{WalkingMap.distance(q,it)>25}?:true))recalculate()
        map.fix=q;map.invalidate();render()
    }
    private fun showLayout(){
        trackingGeneration++
        relative=null
        scanButton=null
        zoomControls=null
        camera?.release()
        camera=null
        root.removeAllViews()
        map.translationX=0f
        map.translationY=0f
        if(!full && active && has(Manifest.permission.CAMERA)){
            camera=CameraPreview(this,{msg->speak(msg)},::trackingFrame).apply{
                frameIntervalMs=if(lowPower)350 else 150
            }
            root.addView(camera,FrameLayout.LayoutParams(-1,-1))
        }
        map.full=full
        map.destination=destination
        map.route=route
        map.fix=fix
        map.background=bg(0xff14222c.toInt())
        map.clipToOutline=!full
        if(!full)fix?.let{map.center=it}
        map.onPick={select(it)}
        map.onExpand={full=true;showLayout()}
        map.onMove={dx,dy,done->
            map.translationX=dx
            map.translationY=dy
            if(done){
                cornerX=if(map.x+map.width/2>root.width/2)1 else 0
                cornerY=if(map.y+map.height/2>root.height/2)1 else 0
                prefs.edit().putInt("cornerX",cornerX).putInt("cornerY",cornerY).apply()
                map.translationX=0f
                map.translationY=0f
                map.layoutParams=miniParams()
            }
        }
        root.addView(map,if(full)FrameLayout.LayoutParams(-1,-1) else miniParams())
        arrow=DirectionView(this).apply{contentDescription="Heading-relative direction to next target"}
        root.addView(arrow,FrameLayout.LayoutParams(dp(110),dp(110),Gravity.CENTER))

        bar=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            background=bg(0xed12212a.toInt())
            setPadding(dp(8),dp(7),dp(8),dp(7))
        }
        notice=label(16).apply{typeface=Typeface.DEFAULT_BOLD;maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END}
        detail=label(11).apply{setTextColor(cyan);maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END}
        visualLine=label(11).apply{
            setTextColor(0xffc5d4db.toInt())
            maxLines=2
            ellipsize=android.text.TextUtils.TruncateAt.END
            setOnClickListener{visualDetails()}
            contentDescription="Recognition status. Tap for full result."
        }
        trackingLabel=label(11).apply{setTextColor(0xffa6bfc9.toInt())}
        progress=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{
            isIndeterminate=true
            indeterminateTintList=android.content.res.ColorStateList.valueOf(cyan)
        }
        retryButton=button("Retry recognition"){scan()}.apply{visibility=View.GONE}
        bar.addView(notice)
        bar.addView(detail)
        bar.addView(visualLine)
        bar.addView(trackingLabel)
        bar.addView(progress,LinearLayout.LayoutParams(-1,dp(4)))
        bar.addView(retryButton,LinearLayout.LayoutParams(-1,dp(48)))
        root.addView(bar,FrameLayout.LayoutParams(-1,-2,Gravity.TOP).apply{
            setMargins(dp(12),dp(10),dp(12),0)
        })

        navCard=LinearLayout(this).apply{
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER_VERTICAL
            background=bg(0xf012222c.toInt())
            setPadding(dp(8),dp(8),dp(8),dp(8))
        }
        val description=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        destinationTitle=label(16).apply{typeface=Typeface.DEFAULT_BOLD;setTextColor(Color.WHITE)}
        destinationDetail=label(12).apply{setTextColor(cyan)}
        description.addView(destinationTitle)
        description.addView(destinationDetail)
        navCard.addView(description,LinearLayout.LayoutParams(0,-2,1f))
        navAction=button("Start"){
            if(destination==null){full=true;showLayout()}
            else{
                navigating=!navigating
                prefs.edit().putBoolean("navigating",navigating).apply()
                if(navigating){
                    recalculate()
                    full=!has(Manifest.permission.CAMERA)
                    root.keepScreenOn=true
                    showLayout()
                }else{
                    root.keepScreenOn=false
                    render()
                }
            }
        }
        navCard.addView(navAction,LinearLayout.LayoutParams(dp(72),dp(52)))
        root.addView(navCard,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply{
            setMargins(dp(12),0,dp(12),dp(78))
        })

        panel=LinearLayout(this).apply{
            orientation=LinearLayout.HORIZONTAL
            background=bg(0xf012222c.toInt())
            setPadding(dp(4),dp(4),dp(4),dp(4))
        }
        fun dock(name:String,action:()->Unit):Button{
            val view=button(name,action)
            panel.addView(view,LinearLayout.LayoutParams(0,dp(52),1f).apply{setMargins(dp(2),0,dp(2),0)})
            return view
        }
        if(full){
            dock("Camera"){
                if(has(Manifest.permission.CAMERA)){full=false;showLayout()}else permissions()
            }
            dock("GPS"){fix?.let{map.center=it;map.invalidate()}?:speak("Waiting for a real location fix")}
            dock("Save"){preload()}
            zoomControls=LinearLayout(this).apply{
                orientation=LinearLayout.VERTICAL
                addView(button("+"){map.zoom(0.65)},LinearLayout.LayoutParams(dp(52),dp(52)))
                addView(button("-"){map.zoom(1.5)},LinearLayout.LayoutParams(dp(52),dp(52)).apply{topMargin=dp(4)})
            }
            root.addView(zoomControls,FrameLayout.LayoutParams(dp(52),dp(108),Gravity.TOP or Gravity.RIGHT).apply{setMargins(0,dp(160),dp(12),0)})
        }else{
            dock("Map"){full=true;showLayout()}
            scanButton=dock(if(scanning)"Cancel" else "Scan"){if(scanning)cancelScan(true) else scan()}
        }
        dock("Menu"){menu()}
        root.addView(panel,FrameLayout.LayoutParams(-1,dp(60),Gravity.BOTTOM).apply{
            setMargins(dp(12),0,dp(12),dp(10))
        })
        bar.addOnLayoutChangeListener{_,_,_,_,_,_,_,_,_->positionMinimap()}
        navCard.addOnLayoutChangeListener{_,_,_,_,_,_,_,_,_->positionMinimap()}
        root.keepScreenOn=navigating
        render()
    }

    private fun positionMinimap(){
        if(!full && ::map.isInitialized)map.layoutParams=miniParams()
        if(full && ::bar.isInitialized)zoomControls?.let{controls->
            val params=controls.layoutParams as FrameLayout.LayoutParams
            val wanted=bar.height+dp(22)
            if(params.topMargin!=wanted){params.topMargin=wanted;controls.layoutParams=params}
        }
    }

    private fun miniParams()=FrameLayout.LayoutParams(
        dp(164),dp(126),
        (if(cornerX==0)Gravity.LEFT else Gravity.RIGHT) or
            (if(cornerY==0)Gravity.TOP else Gravity.BOTTOM)
    ).apply{
        val top=if(::bar.isInitialized)bar.height+dp(22) else dp(186)
        val bottom=if(::navCard.isInitialized)navCard.height+dp(92) else dp(174)
        setMargins(dp(12),top,dp(12),bottom)
    }

    private fun drawArrow(){
        if(!::arrow.isInitialized)return
        val q=fix;val target=route.getOrNull(next)?:destination;val h=heading
        val show=navigating && !full && q!=null && target!=null && Guidance.canGuide(now(),elapsed,headingAt,h!=null)
        arrow.visibility=if(show)View.VISIBLE else View.GONE
        if(show){arrow.rotation=WalkingMap.relative(WalkingMap.bearing(q,target),h!!).toFloat();arrow.warning=accuracy==null || accuracy!!>30 || freshGps()==null}
    }
    private fun render(){
        if(!::notice.isInitialized || isDestroyed)return
        scanButton?.text=if(scanning)"Cancel scan" else "Scan"
        val q=fix;val dest=destination
        val meters=if(q!=null && dest!=null)remaining(q,dest).roundToInt() else null
        val locationEnabled=runCatching{locations.isProviderEnabled(LocationManager.GPS_PROVIDER)||locations.isProviderEnabled(LocationManager.NETWORK_PROVIDER)}.getOrDefault(false)
        notice.text=when{
            now()<alertUntil->alert
            !has(Manifest.permission.ACCESS_COARSE_LOCATION) && gpsAssisted->"GPS permission unavailable"
            scanning->"Recognizing landmark · "+((now()-scanStarted)/1000)+"s"
            q==null && !gpsAssisted->"Visual-only positioning"
            q==null && !locationEnabled->"Turn on device location"
            q==null->"Finding location"
            now()-elapsed>30000->"Last known position"
            navigating && dest!=null && meters!=null && meters<=8 && (accuracy?:1000.0)<=20->"Near destination · "+meters+" m"
            navigating && dest!=null->maneuver(q)?:(if(next>=route.size)"Direct bearing" else "Walking route")+" · "+meters+" m"
            dest!=null->"Destination marked"
            full->"Choose your destination"
            else->"Ready to navigate"
        }
        val age=if(q==null)"" else " · "+((now()-elapsed)/1000)+"s"
        val status=if(q==null)"No fix" else (when(source){"gps"->"GPS / network";"dead_reckoning"->"Step estimate (0.7 m stride)";else->"Visual vicinity"})+(accuracy?.let{" ±"+it.roundToInt()+" m"}?:"")+age
        val connected=(getSystemService(CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).activeNetwork!=null
        detail.text=listOf(status,if(!connected)"Offline" else "",if(share!=null)"Sharing" else "",if(navigating && (heading==null || now()-headingAt>3000))"Calibrate compass" else "").filter{it.isNotBlank()}.joinToString("  /  ")
        val gps=freshGps()
        val gpsAccuracy=gps?.takeIf{it.hasAccuracy()}?.accuracy?.toDouble()
        val search=if(gpsAssisted && gps!=null)"GPS ±"+(gpsAccuracy?.roundToInt()?.toString()?:"?")+"m · start R="+VisualResult.radius(gpsAccuracy).roundToInt()+"m"
            else if(gpsAssisted)"GPS assist waiting" else "Visual only"
        val tracking=when{
            full->"Camera paused"
            relative==null->"Relative tracking initializing"
            now()-relative!!.timestamp>2000->"Relative tracking stale"
            relative!!.quality=="lost"->"Relative tracking lost / find a textured view"
            relative!!.quality=="initializing"->"Relative tracking initializing"
            else->"Relative flow "+relative!!.features+" points · scale unknown"
        }
        val serverReport=visual?.let{result->
            val values=ArrayList<String>()
            result.searchRadiusM?.let{values.add("R="+it.roundToInt()+"m")}
            result.candidateCount?.let{values.add(it.toString()+" cand")}
            if(result.algorithmsExecuted.isNotEmpty()){
                val names=result.algorithmsExecuted.take(4).map{when(it){
                    "gps_adaptive_filter"->"GPS"
                    "sift_bfmatcher"->"SIFT"
                    "geometric_verification"->"RANSAC"
                    "xfeat"->"XFeat"
                    "mixvpr"->"MixVPR"
                    else->it.take(12)
                }}
                values.add(names.joinToString("+"))
            }
            if(values.isEmpty())"" else " · "+values.joinToString(" · ")
        }.orEmpty()
        val locLabel=visual?.label?:visual?.possibleLabel
        val plrNote=locLabel?.let{
            val pct=visual?.rankingScore?.let{" · ${(it*100).roundToInt()}%"}.orEmpty()
            val ver=if(visual?.positionVerified==true)"Verified" else "Estimated"
            " · Your Current Location: $it$pct ($ver)"
        }.orEmpty()
        visualLine.text=if(loading)"Saving offline streets · "+downloadBytes/1024+" KB" else
            (if(scanning)"Matching · "+((now()-scanStarted)/1000)+"s" else visualStatus)+plrNote+serverReport
        visualLine.visibility=if(full && !loading && !scanning)View.GONE else View.VISIBLE
        trackingLabel.visibility=if(!full && relative?.quality=="lost")View.VISIBLE else View.GONE
        trackingLabel.text=tracking
        trackingLabel.setTextColor(0xffffc174.toInt())
        progress.visibility=if(scanning || loading)View.VISIBLE else View.GONE
        retryButton.visibility=if(recognitionNeedsRetry && !scanning && !full)View.VISIBLE else View.GONE
        destinationTitle.text=if(destination==null)"Choose a destination" else if(navigating)"Navigation active" else "Destination selected"
        destinationDetail.text=when{
            destination==null->if(full)"Hold the map to place a pin" else "Open the map to plan your walk"
            fix==null->"Waiting for GPS position"
            route.isEmpty() || next>=route.size->"Direct bearing (no street path) · "+meters+" m"
            else->{
                val mins=maxOf(1,((meters?:0)/80.0).roundToInt())
                "Walking route · "+meters+" m · ~"+mins+" min"
            }
        }
        navAction.text=if(destination==null)"Map" else if(navigating)"Pause" else "Start"
        val newHeading=heading?.takeIf{now()-headingAt<3000}
        val headingChanged=newHeading==null && map.heading!=null || newHeading!=null && (map.heading==null || kotlin.math.abs(WalkingMap.relative(newHeading,map.heading!!))>=1.0)
        if(headingChanged || map.accuracyMeters!=accuracy){
            map.heading=newHeading
            map.accuracyMeters=accuracy
            map.invalidate()
        }
        drawArrow()
    }
    private fun maneuver(q:Point):String?=Guidance.turn(q,route,next,accuracy)

    private fun remaining(q:Point,d:Point):Double=Guidance.remaining(q,d,route,next)

    private fun recalculate(){
        val q=fix
        val d=destination
        lastRouteAt=now()
        lastRouteOrigin=q
        val local=if(q!=null && d!=null)map.graph?.route(q,d)?:emptyList() else emptyList()
        if(local.isNotEmpty()){
            route=local
            next=if(q!=null)Guidance.advance(q,route,0,accuracy) else 0
            map.route=route
            map.invalidate()
            DebugLog.add("ROUTE","Offline OSM graph route: ${route.size} pts")
            return
        }
        route=emptyList()
        next=0
        map.route=route
        map.invalidate()
        if(q!=null && d!=null){
            DebugLog.add("ROUTE","Offline graph unavailable/disconnected; requesting OSRM pedestrian route")
            dataWorker.execute{
                try{
                    val url="https://router.project-osrm.org/route/v1/foot/${q.lon},${q.lat};${d.lon},${d.lat}?alternatives=true&overview=full&geometries=geojson"
                    val conn=java.net.URL(url).openConnection() as java.net.HttpURLConnection
                    conn.setRequestProperty("User-Agent","HVPS-Pilot/0.1 (bd.hvps.app; Android)")
                    conn.connectTimeout=5000;conn.readTimeout=6000
                    val code=conn.responseCode
                    val body=conn.inputStream.bufferedReader().readText()
                    conn.disconnect()
                    val json=JSONObject(body)
                    val routesArr=json.getJSONArray("routes")
                    val parsedAlts=ArrayList<List<Point>>()
                    for(rIdx in 0 until routesArr.length()){
                        val coords=routesArr.getJSONObject(rIdx).getJSONObject("geometry").getJSONArray("coordinates")
                        val pts=ArrayList<Point>(coords.length())
                        for(i in 0 until coords.length()){
                            val c=coords.getJSONArray(i)
                            pts.add(Point(c.getDouble(1),c.getDouble(0)))
                        }
                        if(pts.isNotEmpty())parsedAlts.add(pts)
                    }
                    runOnUiThread{
                        if(!isDestroyed && destination==d && parsedAlts.isNotEmpty()){
                            altRoutes=parsedAlts
                            altRouteIndex=0
                            route=parsedAlts[0]
                            next=Guidance.advance(q,route,0,accuracy)
                            map.route=route
                            map.invalidate()
                            render()
                            DebugLog.add("ROUTE","OSRM pedestrian routes: ${parsedAlts.size} alt(s), primary=${route.size} pts (HTTP $code)")
                        }
                    }
                }catch(e:Exception){
                    DebugLog.error("ROUTE","OSRM pedestrian routing failed",e)
                }
            }
        }
    }

    private fun clearDestination(){
        destination=null
        navigating=false
        map.destination=null
        address=""
        root.keepScreenOn=false
        prefs.edit().remove("destLat").remove("destLon").putBoolean("navigating",false).apply()
        recalculate()
        render()
    }

    private fun select(p:Point){
        destination=p
        map.destination=p
        navigating=false
        root.keepScreenOn=false
        address=""
        prefs.edit().putString("destLat",p.lat.toString()).putString("destLon",p.lon.toString())
            .putBoolean("navigating",false).apply()
        recalculate()
        speak("Destination marked. Tap Start when ready.")
    }

    private fun menu(){
        val actions=linkedMapOf<String,()->Unit>(
            "Online street map · MapLibre" to {onlineMap()},
            "Preload area around map center" to {preload()},
            "Manage offline region" to {offlineRegion()},
            "Set destination by coordinates" to {input("Destination","Latitude, longitude",""){s->val v=s.split(',');require(v.size==2);select(Point(v[0].trim().toDouble(),v[1].trim().toDouble()))}},
            "Search map / landmarks" to {searchMap()},
            "Switch alternative route" to {switchRoute()},
            "Clear destination" to {clearDestination()},
            "Error Distance / Search Radius" to {errorDistanceSettings()},
            "Look up landmark address" to {lookup()},
            "Localization settings" to {localizationSettings()},
            "Last visual result" to {visualDetails()},
            "Debug Console" to {debugConsole()},
            "Sensor Calibration" to {sensorCalibration()},
            "Backend address" to {configureBackend()},
            (if(prefs.contains("pendingRevoke"))"Retry link revocation" else if(share==null)"Start live sharing" else "Manage live sharing") to {sharing()},
            (if(lowPower)"Low power · on" else "Low power · off") to {lowPower=!lowPower;prefs.edit().putBoolean("lowPower",lowPower).apply();listen();camera?.frameIntervalMs=if(lowPower)350 else 150;speak(if(lowPower)"Low power enabled" else "Standard performance")},
            "Enable step tracking" to {if(sensors.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)==null)speak("Step detector unavailable")
                else if(Build.VERSION.SDK_INT>=29 && !has(Manifest.permission.ACTIVITY_RECOGNITION))requestPermissions(arrayOf(Manifest.permission.ACTIVITY_RECOGNITION),11)
                else speak("Step tracking available · assumed stride 0.7 m")},
            "Permissions" to {permissions()},
            "Check backend connection" to {checkBackend()},
            "Offline recognition availability" to {offlineRecognitionStatus()},
            "Device location settings" to {startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))},
            "Restart relative tracking" to {trackingGeneration++;relative=null;speak("Relative tracking restarted. Point at a textured view.")},
            "Compass guidance" to {speak("Move phone in a figure eight away from metal")})
        AlertDialog.Builder(this).setTitle("Navigation menu").setItems(actions.keys.toTypedArray()){_,i->actions.values.elementAt(i)()}.show()
    }
    private fun debugConsole(){
        val text=TextView(this).apply{
            text=DebugLog.allText()
            textSize=11f
            typeface=Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(14),dp(10),dp(14),dp(10))
        }
        val scroll=ScrollView(this).apply{addView(text)}
        AlertDialog.Builder(this).setTitle("HVPS Debug Console")
            .setView(scroll)
            .setPositiveButton("Copy"){_,_->
                val cm=getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("HVPS Debug Logs",DebugLog.allText()))
                speak("Debug logs copied")
            }
            .setNeutralButton("Export"){_,_->
                val intent=Intent(Intent.ACTION_SEND).apply{
                    type="text/plain"
                    putExtra(Intent.EXTRA_SUBJECT,"HVPS Debug Logs")
                    putExtra(Intent.EXTRA_TEXT,DebugLog.allText())
                }
                startActivity(Intent.createChooser(intent,"Export Debug Logs"))
            }
            .setNegativeButton("Clear"){_,_->DebugLog.clear();speak("Debug logs cleared")}
            .show()
    }
    private fun sensorCalibration(){
        val gpsInfo=freshGps()?.let{"GPS ${it.provider} ±${it.accuracy.roundToInt()}m (${(now()-it.elapsedRealtimeNanos/1000000)/1000}s ago)"}?:"GPS: no fresh fix"
        val gyroBias=prefs.getString("gyroBias","0.0, 0.0, 0.0")
        val magStatus=if(heading!=null && now()-headingAt<3000)"Heading ${heading!!.roundToInt()}° (active)" else "Compass: move phone in figure-8"
        val camInfo=if(relative!=null)"Visual tracking: ${relative!!.quality} (${relative!!.features} pts)" else "Visual tracking: idle"
        val msg=StringBuilder()
            .appendLine("• $gpsInfo")
            .appendLine("• $magStatus")
            .appendLine("• Gyro bias offset: [$gyroBias] rad/s")
            .appendLine("• $camInfo")
            .appendLine("\nNote: Android hardware sensors are calibrated at OS level; app-level bias & fresh-fix checks are persisted.")
            .toString()
        AlertDialog.Builder(this).setTitle("Sensor Calibration")
            .setMessage(msg)
            .setPositiveButton("Calibrate All"){_,_->
                val g=sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
                if(g!=null){
                    val l=object:SensorEventListener{
                        override fun onSensorChanged(e:SensorEvent){
                            sensors.unregisterListener(this)
                            val b="${"%.4f".format(e.values[0])}, ${"%.4f".format(e.values[1])}, ${"%.4f".format(e.values[2])}"
                            prefs.edit().putString("gyroBias",b).apply()
                            DebugLog.add("CALIB","Gyro bias sampled: $b")
                            speak("Calibration updated")
                        }
                        override fun onAccuracyChanged(s:Sensor?,a:Int){}
                    }
                    sensors.registerListener(l,g,SensorManager.SENSOR_DELAY_NORMAL)
                } else {
                    speak("Gyroscope unavailable; GPS/compass checked")
                }
            }
            .setNeutralButton("Reset"){_,_->
                prefs.edit().remove("gyroBias").apply()
                DebugLog.add("CALIB","Calibration reset")
                speak("Calibration reset")
            }
            .setNegativeButton("Close",null)
            .show()
    }
    private fun errorDistanceSettings(){
        val labels=arrayOf("Automatic (adaptive GPS)","50 metres","100 metres","250 metres","500 metres","1 kilometre","2 kilometres","Custom distance")
        val values=doubleArrayOf(100.0,50.0,100.0,250.0,500.0,1000.0,2000.0,-1.0)
        AlertDialog.Builder(this).setTitle("Error Distance / Search Radius")
            .setItems(labels){_,i->
                if(values[i]<0){
                    input("Custom Search Radius","Metres (10 - 5000)",searchRadiusM.toInt().toString()){s->
                        val m=s.trim().toDouble().coerceIn(10.0,5000.0)
                        searchRadiusM=m;adaptiveRadius=false
                        prefs.edit().putFloat("searchRadiusM",m.toFloat()).putBoolean("adaptiveRadius",false).apply()
                        speak("Search radius set to ${m.toInt()} m")
                    }
                }else{
                    adaptiveRadius=(i==0)
                    searchRadiusM=values[i]
                    prefs.edit().putFloat("searchRadiusM",searchRadiusM.toFloat()).putBoolean("adaptiveRadius",adaptiveRadius).apply()
                    speak("Search radius: ${labels[i]}")
                }
            }.show()
    }
    private fun switchRoute(){
        if(altRoutes.size<2){speak("No alternative routes available");return}
        altRouteIndex=(altRouteIndex+1)%altRoutes.size
        route=altRoutes[altRouteIndex]
        next=fix?.let{Guidance.advance(it,route,0,accuracy)}?:0
        map.route=route;map.invalidate();render()
        speak("Route ${altRouteIndex+1} of ${altRoutes.size}")
    }
    private fun searchMap(){
        input("Search Map","Landmark, address, or place",""){query->
            val q=query.trim()
            if(q.isEmpty())return@input
            dataWorker.execute{
                val results=ArrayList<Pair<String,Point>>()
                runCatching{
                    val url="https://nominatim.openstreetmap.org/search?format=json&limit=5&q="+java.net.URLEncoder.encode(q,"UTF-8")
                    val conn=java.net.URL(url).openConnection() as java.net.HttpURLConnection
                    conn.setRequestProperty("User-Agent","HVPS-Pilot/0.1 (bd.hvps.app; Android)")
                    conn.connectTimeout=5000;conn.readTimeout=5000
                    val arr=org.json.JSONArray(conn.inputStream.bufferedReader().readText())
                    conn.disconnect()
                    for(i in 0 until arr.length()){
                        val o=arr.getJSONObject(i)
                        results.add(o.getString("display_name").take(60) to Point(o.getDouble("lat"),o.getDouble("lon")))
                    }
                }
                runOnUiThread{
                    if(results.isEmpty()){speak("No places found for $q");return@runOnUiThread}
                    AlertDialog.Builder(this).setTitle("Select destination")
                        .setItems(results.map{it.first}.toTypedArray()){_,idx->
                            val chosen=results[idx]
                            map.center=chosen.second
                            select(chosen.second)
                        }.show()
                }
            }
        }
    }
    private fun configureBackend(){
        input("Backend address","HTTPS origin or private LAN http://host:port",prefs.getString("api","").orEmpty()){value->
            require(share==null && !creating && !scanning){"Stop sharing and finish the scan before changing server"}
            PilotApi(value)
            prefs.edit().putString("api",value.trim().trimEnd('/')).apply()
            speak("Backend saved")
        }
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
        val bytes=regions.bytes()
        val b=regions.bounds
        val description=if(b==null)"No saved street area. Open the full map and choose Save." else
            "${bytes/1024} KB stored. Streets and the walking graph work inside the outlined area."
        AlertDialog.Builder(this).setTitle("Offline streets").setMessage(description)
            .setNegativeButton("Close",null)
            .setNeutralButton("Show area"){_,_->if(b!=null){map.center=b.center;full=true;showLayout()}}
            .setPositiveButton("Remove"){_,_->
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
        if(loading){
            AlertDialog.Builder(this).setTitle("Saving offline streets")
                .setMessage("${downloadBytes/1024} KB downloaded. Keep HVPS open until saving finishes.")
                .setPositiveButton("Continue",null)
                .setNegativeButton("Cancel download"){_,_->
                    downloadWasCancelled=true;downloadCancellation?.cancel();speak("Cancelling download")
                }.show()
            return
        }
        val center=map.center
        var selected=runCatching{RegionBounds.around(center,300.0)}.getOrElse{speak("Select a walking area between 84 degrees south and north");return}
        map.downloadBounds=selected
        map.invalidate()
        val dialog=AlertDialog.Builder(this).setTitle("Save streets around map center")
            .setSingleChoiceItems(arrayOf("300 m radius","600 m radius","1 km radius"),0){_,index->
                selected=RegionBounds.around(center,doubleArrayOf(300.0,600.0,1000.0)[index])
                map.downloadBounds=selected;map.invalidate()
            }
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Save"){_,_->startDownload(selected)}
            .create()
        dialog.setOnDismissListener{if(!loading){map.downloadBounds=null;map.invalidate()}}
        dialog.show()
    }

    private fun startDownload(bounds:RegionBounds){
        if(loading)return
        val cancellation=ScanCancellation()
        downloadCancellation=cancellation
        downloadWasCancelled=false
        downloadBytes=0
        loading=true
        render()
        dataWorker.execute{
            val result=runCatching{regions.download(bounds,cancellation){bytes->
                runOnUiThread{if(!isDestroyed && downloadCancellation===cancellation){downloadBytes=bytes;render()}}
            }}
            runOnUiThread{
                if(!isDestroyed && downloadCancellation===cancellation){
                    loading=false;downloadCancellation=null;map.downloadBounds=null
                    result.onSuccess{
                        map.graph=it;map.regionBounds=regions.bounds
                        prefs.edit().putString("regionLat",bounds.center.lat.toString())
                            .putString("regionLon",bounds.center.lon.toString()).apply()
                        recalculate();speak("Offline streets ready / "+regions.bytes()/1024+" KB")
                    }.onFailure{
                        speak(if(downloadWasCancelled)"Download cancelled. Previous area retained."
                            else "Download failed. Previous area retained.")
                    }
                    render()
                }
            }
        }
    }

    private fun offlineRecognitionStatus(){
        val api=api()?:return
        val b=regions.bounds?:RegionBounds.around(map.center,300.0)
        speak("Checking offline recognition support")
        job({api.request("/v1/offline-package?west=${b.west}&south=${b.south}&east=${b.east}&north=${b.north}")}){result->
            val response=result.getOrThrow()
            val metadataOnly=response.optString("status")=="metadata_only" || !response.optBoolean("supported",false)
            AlertDialog.Builder(this).setTitle("Offline recognition")
                .setMessage(if(metadataOnly)
                    "The server provides landmark metadata only. Image recognition needs a connection. Saved streets, walking routes and device heading remain available offline."
                    else "Reference package reported by server. Geographic offline recognition requires a compatible on-device matcher.")
                .setPositiveButton("Close",null).show()
        }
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
            if(result.isFixture)append("TEST FIXTURE / recognition is synthetic\n")
            append(result.decision.name).append("\n").append(result.summary)
            append("\nAlgorithms executed: ").append(if(result.algorithmsExecuted.isEmpty())"Not reported by server" else result.algorithmsExecuted.joinToString(", "))
            result.landmarkId?.let{append("\nLandmark: ").append(result.label?:it).append(" (").append(it).append(")")}
            result.latencyMs?.let{append("\nServer processing: ").append(it.roundToInt()).append(" ms")}
            if(result.unavailableModels.isNotEmpty())append("\nModels reported unavailable by service: ").append(result.unavailableModels.joinToString(", "))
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
        recognitionNeedsRetry=false
        if(feedback)speak("Scan cancelled") else render()
    }

    private fun scan(){
        if(scanning)return
        if(prefs.getString("api","").isNullOrBlank()){configureBackend();return}
        val api=runCatching{api()}.getOrElse{speak(it.message?:"Invalid backend address");null}?:return
        if(camera==null){speak("Open the camera before scanning");return}
        val generation=++scanGeneration
        val cancellation=ScanCancellation()
        scanCancellation=cancellation
        scanStarted=now()
        scanning=true
        visualStatus="Capturing image"
        recognitionNeedsRetry=false
        render()
        val captured=camera?.capture{image->
            if(generation==scanGeneration && active){
                val gps=if(gpsAssisted)freshGps() else null
                val point=gps?.takeIf{it.latitude.isFinite() && it.longitude.isFinite()}?.let{Point(it.latitude,it.longitude)}
                val gpsAccuracy=gps?.takeIf{it.hasAccuracy() && it.accuracy.isFinite() && it.accuracy>=0f}?.accuracy?.toDouble()
                val assisted=gpsAssisted && point!=null
                val capturedAt=now()
                visualStatus="Uploading image"
                render()
                scanFuture=scanWorker.submit{
                    val response=runCatching{
                        cancellation.check()
                        val compressed=CameraPreview.compress(image)
                        api.localize(compressed,point,gpsAccuracy,assisted,cancellation,searchRadiusM,adaptiveRadius)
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
                                    recognitionNeedsRetry=result.decision!=VisualDecision.MATCHED
                                    visualStatus=result.summary
                                    map.landmark=if(result.isFixture)null else result.vicinity
                                    map.landmarkUncertainty=result.uncertaintyM
                                    map.invalidate()
                                    if(result.isFixture)visualStatus="TEST RESPONSE / "+result.decision.name
                                    if(result.decision==VisualDecision.MATCHED && !result.isFixture){
                                        visualStatus="Recognized "+result.landmarkId+" · vicinity ±"+result.uncertaintyM?.roundToInt()+" m"
                                        // Keep the GPS estimate. A landmark coordinate cannot establish camera position.
                                        if(fix==null)result.vicinity?.let{map.center=it}
                                        address="Near "+(result.label?:result.landmarkId)+" (visual reference)"
                                    }
                                    speak(if(result.isFixture)"TEST RESPONSE / "+result.decision.name else result.summary)
                                    if(now()-capturedAt>30000)visualStatus+=" · old capture"
                                }.onFailure{recognitionNeedsRetry=true;visualStatus="Invalid recognition response";speak(visualStatus)}
                            }.onFailure{e->
                                DebugLog.error("SCAN","Localization failed",e)
                                recognitionNeedsRetry=true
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
            recognitionNeedsRetry=true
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
    private fun revokeSharing(api:PilotApi,session:JSONObject){
        setShare(null)
        val pending=JSONObject(session.toString()).put("_base",api.base)
        prefs.edit().putString("pendingRevoke",pending.toString()).apply()
        job({
            try{
                api.request("/v1/shares/"+android.net.Uri.encode(session.getString("id")),"DELETE",token=session.getString("writeToken"))
            }catch(e:ServiceException){if(e.statusCode!=404)throw e;JSONObject()}
        }){result->
            result.onSuccess{
                prefs.edit().remove("pendingRevoke").apply()
                speak("Sharing stopped and viewer link revoked")
            }.onFailure{speak("Phone sharing stopped. Remote revocation pending.")}
        }
    }

    private fun sharing(){
        var pending=prefs.getString("pendingRevoke",null)?.let{runCatching{JSONObject(it)}.getOrNull()}
        if(pending!=null && sessionExpiry(pending)?.let{it<=System.currentTimeMillis()}==true){
            prefs.edit().remove("pendingRevoke").apply();pending=null
        }
        if(share==null && pending!=null){
            val revoke=pending
            AlertDialog.Builder(this).setTitle("Link revocation pending")
                .setMessage("This phone has stopped sending positions. Reconnect to the previous server to revoke its viewer link. The server also expires the link automatically.")
                .setNegativeButton("Close",null)
                .setPositiveButton("Retry"){_,_->runCatching{revokeSharing(PilotApi(revoke.getString("_base")),revoke)}.onFailure{speak("Previous server address unavailable")}}
                .show()
            return
        }
        val api=api()?:return
        val session=share
        if(session!=null){
            AlertDialog.Builder(this).setTitle("Live location")
                .setMessage("Session expires "+session.optString("expiresAt"))
                .setPositiveButton("Send link"){_,_->
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT,session.getString("viewerUrl")),"Share viewer link"))
                }
                .setNegativeButton("Stop sharing"){_,_->revokeSharing(api,session)}
                .setNeutralButton("Close",null).show()
            return
        }
        if(creating)return
        AlertDialog.Builder(this).setTitle("Share live location?")
            .setMessage("While HVPS is open, send position and accuracy to the configured server. Anyone with the viewer link can follow until expiry or revocation.")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Start"){_,_->
                creating=true
                job({api.request("/v1/shares","POST","{}".toByteArray())}){result->
                    creating=false
                    val response=result.getOrThrow()
                    require(response.getString("writeToken").isNotBlank() && response.getString("id").isNotBlank())
                    val url=java.net.URI(api.base+"/").resolve(response.getString("viewerUrl"))
                    val origin=java.net.URI(api.base)
                    require(url.scheme==origin.scheme && url.authority==origin.authority){"Unexpected viewer origin"}
                    require(sessionExpiry(response)?.let{it>System.currentTimeMillis()}==true){"Invalid sharing expiry"}
                    response.put("viewerUrl",url.toString())
                    setShare(response)
                    speak("Sharing active. Use Menu to send the viewer link.")
                }
            }.show()
    }

    private fun sessionExpiry(session:JSONObject):Long?{
        val parser=SimpleDateFormat("yyyy-MM-dd\u0027T\u0027HH:mm:ss",Locale.US).apply{timeZone=TimeZone.getTimeZone("UTC");isLenient=false}
        return runCatching{parser.parse(session.optString("expiresAt").take(19))?.time}.getOrNull()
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
        job({check(active && share===session){"Sharing paused or stopped"};api.request("/v1/shares/"+android.net.Uri.encode(session.getString("id"))+"/position","PUT",body,token=session.getString("writeToken"))}){r->sending=false;if(share===session)r.exceptionOrNull()?.let{speak("Share update failed · check server")}}
    }
    private fun onlineMap(){OnlineMap.open(this,map.center,fix,destination,route){p->map.center=p;select(p)}}
}
