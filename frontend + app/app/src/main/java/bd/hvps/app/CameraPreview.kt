@file:Suppress("DEPRECATION")
package bd.hvps.app

import android.content.Context
import android.hardware.Camera
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.abs

class CameraPreview(context:Context, private val error:(String)->Unit):SurfaceView(context),SurfaceHolder.Callback {
    private var camera:Camera?=null
    private var busy=false
    init{holder.addCallback(this)}
    override fun surfaceCreated(h:SurfaceHolder){
        try{
            val info=Camera.CameraInfo()
            val id=(0 until Camera.getNumberOfCameras()).firstOrNull{
                Camera.getCameraInfo(it,info);info.facing==Camera.CameraInfo.CAMERA_FACING_BACK
            } ?: throw IllegalStateException("Rear camera unavailable")
            val cam=Camera.open(id);camera=cam
            cam.setDisplayOrientation(info.orientation)
            val p=cam.parameters
            val size=p.supportedPictureSizes.filter{it.width<=1600}.maxByOrNull{it.width} ?: p.supportedPictureSizes.minBy{it.width}
            p.setPictureSize(size.width,size.height);p.jpegQuality=72;p.setRotation(info.orientation)
            val preview=p.supportedPreviewSizes.filter{it.width<=1280}.minByOrNull{abs(it.width.toDouble()/it.height-height.toDouble()/width.coerceAtLeast(1))}
            if(preview!=null)p.setPreviewSize(preview.width,preview.height)
            if(p.supportedFocusModes?.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)==true)p.focusMode=Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
            cam.parameters=p;cam.setPreviewDisplay(h);cam.startPreview()
        }catch(e:Exception){release();error("Camera unavailable · use map")}
    }
    fun capture(done:(ByteArray)->Unit){
        val cam=camera ?: return error("Camera unavailable")
        if(busy)return
        busy=true
        try{cam.takePicture(null,null){bytes,device->
            busy=false
            if(camera!==device)return@takePicture
            try{device.startPreview()}catch(_:RuntimeException){}
            if(bytes==null || bytes.size>2_000_000)error("Capture too large or unavailable") else done(bytes)
        }}catch(e:RuntimeException){busy=false;error("Capture failed")}
    }
    fun release(){val cam=camera;camera=null;busy=false;try{cam?.release()}catch(_:RuntimeException){}}
    override fun surfaceDestroyed(h:SurfaceHolder)=release()
    override fun surfaceChanged(h:SurfaceHolder,f:Int,w:Int,height:Int){}
}
