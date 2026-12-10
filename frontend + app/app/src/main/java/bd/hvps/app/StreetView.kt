package bd.hvps.app

import android.content.Context
import android.graphics.*
import android.view.*
import kotlin.math.*

class StreetView(context:Context):View(context){
    var center=Point(23.7305,90.4223)
    var scale=0.72 // meters per density-independent pixel
    private val tiles=StreetTiles(context){invalidate()}
    fun close()=tiles.close()
    var full=false
    var regionBounds:RegionBounds?=null
    var graph:WalkingMap?=null
    var fix:Point?=null
    var destination:Point?=null
    var landmark:Point?=null
    var landmarkUncertainty:Double?=null
    var route:List<Point> = emptyList()
    var onPick:(Point)->Unit={}
    var onExpand:()->Unit={}
    var onMove:(Float,Float,Boolean)->Unit={_,_,_->}
    private val d=resources.displayMetrics.density
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val road=Path()
    private fun x(q:Point)=width/2f+((q.lon-center.lon)*111195*cos(Math.toRadians(center.lat))/scale*d).toFloat()
    private fun y(q:Point)=height/2f-((q.lat-center.lat)*111195/scale*d).toFloat()
    private fun point(px:Float,py:Float)=Point((center.lat-(py-height/2)*scale/d/111195).coerceIn(-84.0,84.0),
        (center.lon+(px-width/2)*scale/d/111195/cos(Math.toRadians(center.lat))).coerceIn(-179.99,179.99))
    private fun line(canvas:Canvas, pts:Sequence<Point>,color:Int,stroke:Float){
        road.rewind();var first=true
        for(q in pts){if(first)road.moveTo(x(q),y(q)) else road.lineTo(x(q),y(q));first=false}
        p.color=color;p.style=Paint.Style.STROKE;p.strokeWidth=stroke*d;canvas.drawPath(road,p);p.style=Paint.Style.FILL
    }
    override fun onDraw(c:Canvas){
        c.drawColor(0xff14222c.toInt())
        val g=graph
        val near=regionBounds?.contains(center)==true
        var visible=if(near)false else tiles.draw(c,center,scale/d,width,height)
        g?.ways?.forEach { w ->
            val points=w.nodes.asSequence().mapNotNull{g.points[it]}
            if(points.any{x(it) in -8f..(width+8f) && y(it) in -8f..(height+8f)}){
                visible=true;line(c,points,if(w.walk) 0xff82939b.toInt() else 0xff45545e.toInt(),if(full) 3f else 1.5f)
                val label=g.points[w.nodes[w.nodes.size/2]]
                if(full && scale<1 && w.name.isNotBlank() && label!=null){
                    p.textSize=10*d;p.color=Color.WHITE;c.drawText(w.name,x(label),y(label)-4*d,p)
                }
            }
        }
        if(!visible){p.color=0xffb9cad2.toInt();p.textSize=11*d;c.drawText("Map unavailable here",10*d,height*0.32f,p)}
        line(c,route.asSequence(),0xff55eee2.toInt(),4f)
        fun dot(q:Point?,color:Int){if(q==null)return;p.color=Color.BLACK;c.drawCircle(x(q),y(q),8*d,p);p.color=color;c.drawCircle(x(q),y(q),5*d,p)}
        landmark?.let{q->
            landmarkUncertainty?.let{uncertainty->
                p.color=0x3342e0ce;p.style=Paint.Style.FILL
                c.drawCircle(x(q),y(q),(uncertainty/scale*d).toFloat().coerceAtMost(width.toFloat()*2),p)
            }
            p.color=0xffbb9cff.toInt();p.style=Paint.Style.STROKE;p.strokeWidth=2*d
            c.drawRect(x(q)-7*d,y(q)-7*d,x(q)+7*d,y(q)+7*d,p);p.style=Paint.Style.FILL
        }
        dot(fix,0xff55eee2.toInt());dot(destination,0xffffbe69.toInt())
        if(full){p.color=Color.WHITE;p.strokeWidth=d;c.drawLine(width/2f-6*d,height/2f,width/2f+6*d,height/2f,p);c.drawLine(width/2f,height/2f-6*d,width/2f,height/2f+6*d,p)}
        p.color=0xde14222c.toInt();c.drawRect(0f,height-21*d,157*d,height.toFloat(),p);p.color=Color.WHITE;p.textSize=10*d;c.drawText("© OpenStreetMap contributors",7*d,height-7*d,p)
    }
    private val gestures=GestureDetector(context,object:GestureDetector.SimpleOnGestureListener(){
        override fun onDown(e:MotionEvent)=true
        override fun onLongPress(e:MotionEvent){if(full)onPick(point(e.x,e.y))}
        override fun onScroll(e1:MotionEvent?,e2:MotionEvent,dx:Float,dy:Float):Boolean{
            if(full && !pinch.isInProgress){center=point(width/2f+dx,height/2f+dy);invalidate()};return true}
        override fun onDoubleTap(e:MotionEvent):Boolean{if(full)zoom(0.5);return true}
    })
    private val pinch=ScaleGestureDetector(context,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
        override fun onScale(s:ScaleGestureDetector):Boolean{zoom(1.0/s.scaleFactor);return true}
    })
    fun zoom(factor:Double){scale=(scale*factor).coerceIn(0.15,35.0);invalidate()}
    private var downX=0f;private var downY=0f;private var moved=false
    override fun onTouchEvent(e:MotionEvent):Boolean{
        if(full){pinch.onTouchEvent(e);gestures.onTouchEvent(e);return true}
        val dx=e.rawX-downX;val dy=e.rawY-downY
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{downX=e.rawX;downY=e.rawY;moved=false}
            MotionEvent.ACTION_MOVE->{if(abs(dx)+abs(dy)>8*d)moved=true;if(moved)onMove(dx,dy,false)}
            MotionEvent.ACTION_UP->{if(moved)onMove(dx,dy,true) else performClick()}
            MotionEvent.ACTION_CANCEL->if(moved)onMove(dx,dy,true)
        };return true
    }
    override fun performClick():Boolean{super.performClick();onExpand();return true}
}
