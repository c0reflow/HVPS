package bd.hvps.app

import android.app.Activity
import android.app.AlertDialog
import android.webkit.*
import android.widget.*
import org.json.JSONArray

/** Online renderer is isolated from native services: no JS bridge, file or content access. */
object OnlineMap {
    fun open(a:Activity,center:Point,fix:Point?,dest:Point?,route:List<Point>,select:(Point)->Unit){
        val web=WebView(a)
        web.settings.apply{javaScriptEnabled=true;allowFileAccess=false;allowContentAccess=false
            userAgentString+=" HVPS-Pilot/0.1";mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW}
        web.webViewClient=object:WebViewClient(){
            override fun shouldOverrideUrlLoading(view:WebView,r:WebResourceRequest):Boolean=true
        }
        val layout=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL}
        val controls=LinearLayout(a)
        fun control(text:String,action:()->Unit){controls.addView(Button(a).apply{this.text=text;isAllCaps=false;setOnClickListener{action()}})}
        val dialog=AlertDialog.Builder(a).setView(layout).create()
        control("Close"){dialog.dismiss()}
        control("Tilt"){web.evaluateJavascript("window.toggleTilt && toggleTilt()",null)}
        control("Mark center"){web.evaluateJavascript("window.mapReady ? [m.getCenter().lat,m.getCenter().lng] : null"){value->
            runCatching{val arr=JSONArray(value);Point(arr.getDouble(0),arr.getDouble(1))}.onSuccess{select(it);dialog.dismiss()}.onFailure{Toast.makeText(a,"Online map unavailable",Toast.LENGTH_SHORT).show()}
        }}
        layout.addView(controls);layout.addView(web,LinearLayout.LayoutParams(-1,0,1f))
        dialog.setOnDismissListener{web.stopLoading();layout.removeView(web);web.destroy()}
        fun pair(p:Point?)=if(p==null)"null" else "["+p.lon+","+p.lat+"]"
        val html=a.assets.open("streets.html").bufferedReader().use{it.readText()}
            .replace("__CENTER__",pair(center)).replace("__FIX__",pair(fix)).replace("__DEST__",pair(dest))
            .replace("__ROUTE__",route.joinToString(prefix="[",postfix="]"){pair(it)})
        dialog.show();dialog.window?.setLayout(-1,-1)
        web.loadDataWithBaseURL("https://hvps.invalid/",html,"text/html","utf-8",null)
    }
}
