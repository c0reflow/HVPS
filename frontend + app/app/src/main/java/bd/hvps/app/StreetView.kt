package bd.hvps.app

import android.content.Context
import android.graphics.*
import android.view.*
import kotlin.math.*

class StreetView(context:Context):View(context){
    var center=Point(23.7305,90.4223)
    var scale=0.72
    var full=false
    var regionBounds:RegionBounds?=null
    var downloadBounds:RegionBounds?=null
    var graph:WalkingMap?=null
    var fix:Point?=null
    var accuracyMeters:Double?=null
    var heading:Double?=null
    var destination:Point?=null
    var landmark:Point?=null
    var landmarkUncertainty:Double?=null
    var route:List<Point> = emptyList()
    var onPick:(Point)->Unit={}
    var onExpand:()->Unit={}
    var onMove:(Float,Float,Boolean)->Unit={_,_,_->}
    private val d=resources.displayMetrics.density
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val path=Path()
    private val tiles=StreetTiles(context){staticDirty=true;invalidate()}
    private var staticCache:Bitmap?=null
    private var staticDirty=true
    private var cachedCenter:Point?=null
    private var cachedScale=0.0
    private var cachedFull=false
    private var cachedW=0
    private var cachedH=0
    private var cachedGraph:WalkingMap?=null
    private var cachedBounds:RegionBounds?=null
    private var cachedVisible=false
    fun close(){tiles.close();staticCache?.recycle();staticCache=null}
    private fun x(p:Point)=width/2f+((p.lon-center.lon)*111195*cos(Math.toRadians(center.lat))/scale*d).toFloat()
    private fun y(p:Point)=height/2f-((p.lat-center.lat)*111195/scale*d).toFloat()
    private fun point(px:Float,py:Float)=Point(
        (center.lat-(py-height/2)*scale/d/111195).coerceIn(-84.0,84.0),
        (center.lon+(px-width/2)*scale/d/111195/cos(Math.toRadians(center.lat))).coerceIn(-179.99,179.99)
    )
    private fun line(c:Canvas,points:Sequence<Point?>,color:Int,stroke:Float){
        path.rewind()
        var first=true
        for(p in points){
            if(p==null){first=true;continue}
            if(first)path.moveTo(x(p),y(p)) else path.lineTo(x(p),y(p))
            first=false
        }
        paint.color=color;paint.style=Paint.Style.STROKE;paint.strokeWidth=stroke*d
        paint.strokeJoin=Paint.Join.ROUND
        c.drawPath(path,paint)
        paint.style=Paint.Style.FILL
    }
    private fun bounds(c:Canvas,b:RegionBounds,color:Int){
        val left=x(Point(b.south,b.west))
        val right=x(Point(b.north,b.east))
        val top=y(Point(b.north,b.west))
        val bottom=y(Point(b.south,b.east))
        paint.color=color;paint.style=Paint.Style.STROKE;paint.strokeWidth=2*d
        paint.pathEffect=DashPathEffect(floatArrayOf(5*d,4*d),0f)
        c.drawRect(left,top,right,bottom,paint)
        paint.pathEffect=null;paint.style=Paint.Style.FILL
    }
    override fun onDraw(c:Canvas){
        if(width<=0 || height<=0)return
        val g=graph
        val rb=regionBounds
        val needsRebuild=staticDirty || staticCache==null || cachedW!=width || cachedH!=height ||
            cachedCenter!=center || cachedScale!=scale || cachedFull!=full ||
            cachedGraph!==g || cachedBounds!=rb
        if(needsRebuild){
            if(staticCache==null || cachedW!=width || cachedH!=height){
                staticCache?.recycle()
                staticCache=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
            }
            val sc=Canvas(staticCache!!)
            sc.drawColor(0xff13232e.toInt())
            val saved=rb?.contains(center)==true
            var visible=if(saved)false else tiles.draw(sc,center,scale/d,width,height)
            g?.ways?.forEach{way->
                val points=way.nodes.mapNotNull{g.points[it]}
                if(points.isNotEmpty()){
                    val minX=points.minOf{ x(it) };val maxX=points.maxOf{ x(it) }
                    val minY=points.minOf{ y(it) };val maxY=points.maxOf{ y(it) }
                    if(maxX>=0 && minX<=width && maxY>=0 && minY<=height){
                        visible=true
                        line(sc,way.nodes.asSequence().map{g.points[it]},if(way.walk)0xff8097a2.toInt() else 0xff435563.toInt(),if(full)3f else 1.6f)
                        if(full && scale<1 && way.name.isNotBlank()){
                            val middle=points[points.size/2]
                            paint.textSize=11*d;paint.color=0xffe4edf0.toInt()
                            paint.setShadowLayer(3*d,0f,0f,0xff13232e.toInt())
                            sc.drawText(way.name,x(middle)+3*d,y(middle)-5*d,paint)
                            paint.clearShadowLayer()
                        }
                    }
                }
            }
            if(!visible){
                paint.color=0xffb5c9d2.toInt();paint.textSize=12*d
                sc.drawText("Streets unavailable here",12*d,height*0.35f,paint)
                if(full){paint.textSize=11*d;sc.drawText("Save a small area while online",12*d,height*0.35f+19*d,paint)}
            }
            rb?.let{bounds(sc,it,0x9964f4dd.toInt())}
            cachedCenter=center;cachedScale=scale;cachedFull=full
            cachedW=width;cachedH=height;cachedGraph=g;cachedBounds=rb
            cachedVisible=visible;staticDirty=false
        }
        c.drawBitmap(staticCache!!,0f,0f,null)
        downloadBounds?.let{bounds(c,it,0xffffc174.toInt())}
        line(c,route.asSequence(),0xff14202a.toInt(),7f)
        line(c,route.asSequence(),0xff64f4dd.toInt(),4f)

        landmark?.let{p->
            landmarkUncertainty?.let{uncertainty->
                paint.color=0x3342e0ce
                c.drawCircle(x(p),y(p),(uncertainty/scale*d).toFloat().coerceAtMost(width.toFloat()*2),paint)
            }
            paint.color=0xffc5a7ff.toInt();paint.style=Paint.Style.STROKE;paint.strokeWidth=2*d
            c.drawRect(x(p)-7*d,y(p)-7*d,x(p)+7*d,y(p)+7*d,paint)
            paint.style=Paint.Style.FILL
        }
        destination?.let{p->
            paint.color=0xff07131b.toInt();c.drawCircle(x(p),y(p),9*d,paint)
            paint.color=0xffffc174.toInt();c.drawCircle(x(p),y(p),6*d,paint)
            paint.color=0xff07131b.toInt();c.drawCircle(x(p),y(p),2*d,paint)
        }
        fix?.let{p->
            accuracyMeters?.takeIf{it.isFinite() && it>=0}?.let{accuracy->
                paint.color=0x2264f4dd
                c.drawCircle(x(p),y(p),(accuracy/scale*d).toFloat().coerceAtMost(width.toFloat()*2),paint)
            }
            paint.color=0xff07131b.toInt();c.drawCircle(x(p),y(p),8*d,paint)
            paint.color=0xff64f4dd.toInt();c.drawCircle(x(p),y(p),5*d,paint)
            heading?.let{angle->
                c.save();c.rotate(angle.toFloat(),x(p),y(p))
                path.rewind();path.moveTo(x(p),y(p)-16*d);path.lineTo(x(p)-4*d,y(p)-10*d)
                path.lineTo(x(p)+4*d,y(p)-10*d);path.close();c.drawPath(path,paint);c.restore()
            }
        }
        if(full){
            paint.color=0x99ffffff.toInt();paint.strokeWidth=d
            c.drawLine(width/2f-6*d,height/2f,width/2f+6*d,height/2f,paint)
            c.drawLine(width/2f,height/2f-6*d,width/2f,height/2f+6*d,paint)
        }
        paint.color=0xde13232e.toInt();c.drawRect(0f,height-22*d,width.toFloat(),height.toFloat(),paint)
        paint.color=Color.WHITE;paint.textSize=10*d;c.drawText("(c) OpenStreetMap contributors",7*d,height-7*d,paint)
        paint.textSize=11*d;paint.typeface=Typeface.DEFAULT_BOLD
        c.drawText("N",width-18*d,20*d,paint);paint.typeface=Typeface.DEFAULT

        val length=if(scale>5)500 else if(scale>1)100 else 25
        val pixels=(length/scale*d).toFloat()
        if(full && pixels<width*0.5){
            paint.strokeWidth=2*d
            c.drawLine(12*d,height-33*d,12*d+pixels,height-33*d,paint)
            paint.textSize=10*d;c.drawText("$length m",12*d,height-39*d,paint)
        }
    }

    private val gestures=GestureDetector(context,object:GestureDetector.SimpleOnGestureListener(){
        override fun onDown(e:MotionEvent)=true
        override fun onLongPress(e:MotionEvent){
            if(full){performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);onPick(point(e.x,e.y))}
        }
        override fun onScroll(e1:MotionEvent?,e2:MotionEvent,dx:Float,dy:Float):Boolean{
            if(full && !pinch.isInProgress){center=point(width/2f+dx,height/2f+dy);invalidate()}
            return true
        }
        override fun onDoubleTap(e:MotionEvent):Boolean{if(full)zoom(0.5);return true}
    })
    private val pinch=ScaleGestureDetector(context,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
        override fun onScale(s:ScaleGestureDetector):Boolean{zoom(1.0/s.scaleFactor);return true}
    })
    fun zoom(factor:Double){scale=(scale*factor).coerceIn(0.15,35.0);invalidate()}
    private var downX=0f
    private var downY=0f
    private var moved=false
    override fun onTouchEvent(e:MotionEvent):Boolean{
        if(full){pinch.onTouchEvent(e);gestures.onTouchEvent(e);return true}
        val dx=e.rawX-downX
        val dy=e.rawY-downY
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{downX=e.rawX;downY=e.rawY;moved=false}
            MotionEvent.ACTION_MOVE->{if(abs(dx)+abs(dy)>8*d)moved=true;if(moved)onMove(dx,dy,false)}
            MotionEvent.ACTION_UP->{if(moved)onMove(dx,dy,true) else performClick()}
            MotionEvent.ACTION_CANCEL->if(moved)onMove(dx,dy,true)
        }
        return true
    }
    override fun performClick():Boolean{super.performClick();onExpand();return true}
}