package bd.hvps.app

import android.content.Context
import android.graphics.*
import android.view.View

/** Resolution-independent heading marker with an outlined shape for daylight contrast. */
class DirectionView(context:Context):View(context) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape=Path()
    var warning=false
        set(value){field=value;invalidate()}
    override fun onDraw(canvas:Canvas){
        val unit=minOf(width,height)/100f
        canvas.save()
        canvas.translate(width/2f,height/2f)
        canvas.scale(unit,unit)
        paint.color=0x66101b25
        paint.style=Paint.Style.FILL
        canvas.drawCircle(0f,0f,42f,paint)
        shape.rewind()
        shape.moveTo(0f,-34f)
        shape.lineTo(24f,22f)
        shape.lineTo(0f,11f)
        shape.lineTo(-24f,22f)
        shape.close()
        paint.color=0xff07131b.toInt()
        paint.strokeWidth=7f
        paint.strokeJoin=Paint.Join.ROUND
        paint.style=Paint.Style.STROKE
        canvas.drawPath(shape,paint)
        paint.style=Paint.Style.FILL
        paint.color=if(warning)0xffffc174.toInt() else 0xff64f4dd.toInt()
        canvas.drawPath(shape,paint)
        canvas.restore()
    }
}